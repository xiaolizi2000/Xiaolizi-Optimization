package com.xiaolizi.companion;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 在线音乐：歌曲客 + 网易云双源搜索，取到能直接播的音频再交给播放器。
 *
 * <p>歌曲客（gequke.com）收录了大量中文歌，页面本身提供试听；这里先抓它的搜索页，
 * 点歌时再进歌曲页拿 {@code play_id}，带上同一会话的 Cookie 调 {@code /api/music}
 * 换出酷我 CDN 直链。它的部分曲目会返回 AAC，而本机播放器只有 JLayer，所以遇到
 * 非 MP3 会按同名歌手再找一个 MP3 版本；仍不行就按“歌名 + 歌手”换到网易云，
 * 这条换源顺序与 MuoniumPlayer 的“官方取不到流就去别的平台找同一首”一致。</p>
 *
 * <p>所有方法都会阻塞（网络 IO），必须在后台线程调用；拿到的东西再 {@code mc.execute} 回游戏线程。</p>
 */
public final class OnlineMusic {

    /** 音乐站对 UA 挑得比较细，用桌面浏览器串最稳。 */
    public static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    private static final String NETEASE_REFERER = "https://music.163.com/";
    private static final String GEQUKE_REFERER = "https://www.gequke.com/";
    private static final String GEQUKE_API = "https://www.gequke.com/api/music";

    /** 搜索结果来自哪一家；界面上的小标签直接读它。 */
    public enum Source {
        GEQUKE("歌曲客"),
        NETEASE("网易云");

        private final String label;

        Source(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** 一条搜索结果。歌曲客的 id 是站点数字 id，网易云的 id 也是数字，统一按字符串带来源走。 */
    public record Song(String id, Source source, String name, String artist, String album, double seconds, boolean vip) {

        public String clock() {
            if (seconds <= 0.5) return "-:--";
            int s = (int) Math.round(seconds);
            return String.format("%d:%02d", s / 60, s % 60);
        }
    }

    private OnlineMusic() {
    }

    // ------------------------------------------------------------ 搜索

    /**
     * 原词搜不到时，按歌名关键词再试几次。
     *
     * <p>很多冷门歌只收录了“歌名”或“歌名 + 现场版”这种条目，直接搜“歌手 - 歌名（Live）”
     * 会一条都没有。这里把括号、feat.、分隔符两边拆开，优先长的那段（通常是歌名），最多 4 个候选词。</p>
     */
    public static List<String> keywordVariants(String keyword) {
        String raw = keyword == null ? "" : keyword.trim();
        List<String> out = new ArrayList<>();
        if (raw.isEmpty()) return out;

        String clean = raw
                .replaceAll("[（(\\[【「『].*?[）)\\]】」』]", " ")
                .replaceAll("(?i)\\s*(feat\\.?|ft\\.?)\\s+.*$", " ")
                .replaceAll("\\s+", " ")
                .trim();
        addVariant(out, clean, raw);

        String[] parts = clean.split("\\s*[-–—|_/]\\s*");
        if (parts.length >= 2) {
            // 歌名通常比歌手长；先长后短，避免把“周杰伦”当歌名搜一堆。
            java.util.Arrays.sort(parts, java.util.Comparator.comparingInt(String::length).reversed());
            for (String p : parts) addVariant(out, p.trim(), raw);
        }

        String plain = clean
                .replaceAll("[\\p{Punct}，。！？、·…“”‘’《》]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        addVariant(out, plain, raw);

        if (plain.contains(" ")) {
            for (String token : plain.split("\\s+")) {
                if (token.length() >= 2) addVariant(out, token, raw);
                if (out.size() >= 4) break;
            }
        }
        return out.size() > 4 ? new ArrayList<>(out.subList(0, 4)) : out;
    }

    private static void addVariant(List<String> out, String candidate, String raw) {
        if (candidate == null) return;
        String c = candidate.trim();
        if (c.length() < 2 || c.equalsIgnoreCase(raw) || out.contains(c)) return;
        out.add(c);
    }

    /**
     * 双源搜索：歌曲客在前，网易云补在后。
     *
     * <p>歌曲客的曲库对中文歌命中率高得多，所以它的结果永远排前面；网易云只补
     * 歌曲客没有的条目，并按“歌名 + 歌手”去重，避免一页里出现两首一模一样的歌。</p>
     */
    public static List<Song> search(String keyword, int limit) throws IOException {
        String kw = keyword == null ? "" : keyword.trim();
        if (kw.isEmpty()) return List.of();
        int cap = Math.max(1, Math.min(40, limit));
        List<Song> out = new ArrayList<>();
        Map<String, Boolean> seen = new LinkedHashMap<>();

        IOException neteaseError = null;
        try {
            for (Song s : searchNetease(kw, cap)) {
                String key = matchKey(s.name(), s.artist());
                if (seen.putIfAbsent(key, Boolean.TRUE) == null) out.add(s);
            }
        } catch (IOException e) {
            neteaseError = e;
        }

        if (out.size() < cap) {
            try {
                for (Song s : searchGequke(kw, cap - out.size())) {
                    String key = matchKey(s.name(), s.artist());
                    if (seen.putIfAbsent(key, Boolean.TRUE) == null) out.add(s);
                    if (out.size() >= cap) break;
                }
            } catch (IOException ignored) {
                // 歌曲客只是补充源，挂了不影响网易云已经拿到的结果。
            }
        }

        if (out.isEmpty() && neteaseError != null) throw neteaseError;
        return out.size() > cap ? new ArrayList<>(out.subList(0, cap)) : out;
    }

    /** 歌曲客搜索页：先抓第一页，不够再抓第二页，每页最多 15 条。 */
    private static List<Song> searchGequke(String keyword, int limit) throws IOException {
        List<Song> out = new ArrayList<>();
        Map<String, Boolean> seen = new LinkedHashMap<>();
        String kw = keyword == null ? "" : keyword.trim();
        if (kw.isEmpty()) return out;
        int pages = Math.max(1, (Math.min(30, limit) + 14) / 15);
        for (int page = 1; page <= Math.min(2, pages); page++) {
            String url = "https://www.gequke.com/search?s=" + URLEncoder.encode(kw, StandardCharsets.UTF_8)
                    + (page > 1 ? "&page=" + page : "");
            String html = getHtml(url, GEQUKE_REFERER);
            for (Song s : parseGequkeSearch(html)) {
                String key = matchKey(s.name(), s.artist());
                if (seen.putIfAbsent(key, Boolean.TRUE) == null) out.add(s);
                if (out.size() >= limit) return out;
            }
        }
        return out;
    }

    /**
     * 搜索页是一张普通表格：{@code /song/数字} 是曲目，紧跟着的灰字 td 是歌手。
     * 用“链接 → 行尾”的窗口取歌手，不依赖整行 HTML 的固定缩进。
     */
    private static List<Song> parseGequkeSearch(String html) {
        List<Song> out = new ArrayList<>();
        if (html == null || html.isEmpty()) return out;
        Matcher m = Pattern.compile("<a href=\"/song/(\\d+)\"[^>]*>(.*?)</a>(.*?)(?:</tr>|$)",
                Pattern.DOTALL).matcher(html);
        while (m.find()) {
            String id = m.group(1);
            String name = cleanHtml(m.group(2));
            if (id == null || id.isEmpty() || name.isEmpty()) continue;
            String tail = m.group(3) == null ? "" : m.group(3);
            Matcher td = Pattern.compile("<td[^>]*>(.*?)</td>", Pattern.DOTALL).matcher(tail);
            String artist = "";
            while (td.find()) {
                String value = cleanHtml(td.group(1));
                if (!value.isEmpty() && !value.matches("\\d+")) artist = value;
            }
            out.add(new Song(id, Source.GEQUKE, name, artist, "", 0, false));
        }
        return out;
    }

    private static List<Song> searchNetease(String keyword, int limit) throws IOException {
        String kw = keyword == null ? "" : keyword.trim();
        if (kw.isEmpty()) return List.of();
        String url = "https://music.163.com/api/search/get?s=" + URLEncoder.encode(kw, StandardCharsets.UTF_8)
                + "&type=1&limit=" + Math.max(1, Math.min(50, limit)) + "&offset=0";
        JsonObject root = json(get(url, NETEASE_REFERER, true));
        List<Song> out = new ArrayList<>();
        JsonObject result = obj(root, "result");
        JsonArray songs = result == null ? null : arr(result, "songs");
        if (songs == null) return out;
        for (JsonElement e : songs) {
            if (!e.isJsonObject()) continue;
            JsonObject s = e.getAsJsonObject();
            long id = (long) num(s, "id", 0);
            if (id <= 0) continue;
            String name = str(s, "name");
            JsonArray artists = arr(s, "artists");
            StringBuilder who = new StringBuilder();
            if (artists != null) {
                for (JsonElement a : artists) {
                    if (!a.isJsonObject()) continue;
                    String n = str(a.getAsJsonObject(), "name");
                    if (n == null || n.isEmpty()) continue;
                    if (who.length() > 0) who.append(" / ");
                    who.append(n);
                }
            }
            JsonObject album = obj(s, "album");
            String albumName = album == null ? "" : nz(str(album, "name"));
            double secs = num(s, "duration", 0) / 1000.0;
            int fee = (int) num(s, "fee", 0);
            out.add(new Song(String.valueOf(id), Source.NETEASE, nz(name), who.toString(),
                    albumName, secs, fee == 1));
        }
        return out;
    }

    // ------------------------------------------------------------ 直链

    /**
     * 把网易云 id 换成能直接喂给播放器的 mp3 地址。
     *
     * <p>先走公开外链试听；如果用户粘贴了 MUSIC_U，再试一次登录态播放接口，
     * 这样会员曲目也能拿到自己的可播地址。两条路都拿不到才抛异常。</p>
     */
    public static String resolve(long id) throws IOException {
        String outer = "https://music.163.com/song/media/outer/url?id=" + id + ".mp3";
        IOException first = null;
        try {
            return probeAudio(outer);
        } catch (IOException e) {
            first = e;
        }
        if (!CompanionConfig.neteaseCookie().isEmpty()) {
            try {
                String body = get("https://music.163.com/api/song/enhance/player/url?ids=[" + id + "]&br=320000",
                        NETEASE_REFERER, true);
                JsonObject root = json(body);
                JsonArray data = arr(root, "data");
                if (data != null && !data.isEmpty() && data.get(0).isJsonObject()) {
                    String url = str(data.get(0).getAsJsonObject(), "url");
                    if (!nz(url).trim().isEmpty()) return probeAudio(url.trim());
                }
            } catch (IOException ignored) {
                // 登录态接口失败就保留公开试听的错误，交给上层换源
            }
        }
        throw first == null ? new IOException("该曲目无公开试听") : first;
    }

    private static String probeAudio(String start) throws IOException {
        HttpURLConnection c = follow(start, NETEASE_REFERER, true);
        try {
            String type = nz(c.getContentType()).toLowerCase(Locale.ROOT);
            long len = c.getContentLengthLong();
            if (!type.startsWith("audio") || (len >= 0 && len < 200_000)) {
                throw new IOException("该曲目无公开试听");
            }
            return c.getURL().toString();
        } finally {
            c.disconnect();
        }
    }

    // ------------------------------------------------------------ 账号

    /**
     * 从用户粘贴的内容里取出能用的 Cookie。
     * 支持整段 Cookie、`Cookie: ...`、只有 MUSIC_U 的值三种写法。
     */
    public static String normalizeCookie(String raw) {
        String s = nz(raw).replace('\r', ';').replace('\n', ';').trim();
        if (s.regionMatches(true, 0, "Cookie:", 0, 7)) s = s.substring(7).trim();
        Matcher music = Pattern.compile("MUSIC_U=([^;\\s]+)").matcher(s);
        String musicU = music.find() ? music.group(1).trim() : "";
        if (musicU.isEmpty()) {
            if (s.isEmpty() || s.indexOf('=') >= 0) return "";
            musicU = s;
        }
        String csrf = "";
        Matcher cm = Pattern.compile("__csrf=([^;\\s]+)").matcher(s);
        if (cm.find()) csrf = cm.group(1).trim();
        return "MUSIC_U=" + musicU + (csrf.isEmpty() ? "" : "; __csrf=" + csrf);
    }

    /** 当前 Cookie 对应的网易云昵称；未登录 / 失效返回空串。 */
    public static String accountName() throws IOException {
        if (CompanionConfig.neteaseCookie().isEmpty()) return "";
        String body = get("https://music.163.com/api/nuser/account/get", NETEASE_REFERER, true);
        JsonObject root = json(body);
        JsonObject profile = obj(root, "profile");
        if (profile == null) profile = obj(root, "account");
        return nz(str(profile, "nickname")).trim();
    }

    private static String neteaseCookieHeader() {
        String saved = CompanionConfig.neteaseCookie();
        String base = "appver=8.9.70; os=pc";
        return saved == null || saved.isEmpty() ? base : base + "; " + saved;
    }


    /** 搜索词 / 粘贴的文本里如果要的是某个网易云歌单曲目，抠出 id；抠不到返回 -1。 */
    public static long songIdOf(String text) {
        if (text == null) return -1;
        Matcher m = Pattern.compile("[?&#]id=(\\d{3,})").matcher(text);
        if (m.find()) {
            try {
                return Long.parseLong(m.group(1));
            } catch (Throwable ignored) {
            }
        }
        return -1;
    }

    /** 搜索结果 → 可播放的曲目；先按自己的源取，失败再按“歌名 + 歌手”换另一家。 */
    public static MusicPlayer.Track toTrack(Song s) throws IOException {
        if (s == null) throw new IOException("没有选中歌曲");
        IOException first;
        if (s.source() == Source.GEQUKE) {
            try {
                return gequkeTrack(s);
            } catch (IOException e) {
                first = e;
            }
            try {
                MusicPlayer.Track fallback = neteaseTrackByMeta(s.name(), s.artist());
                if (fallback != null) return fallback;
            } catch (IOException ignored) {
            }
        } else {
            try {
                return neteaseTrack(s);
            } catch (IOException e) {
                first = e;
            }
            try {
                MusicPlayer.Track fallback = gequkeTrackByMeta(s.name(), s.artist());
                if (fallback != null) return fallback;
            } catch (IOException ignored) {
            }
        }
        throw new IOException("歌曲客与网易云都没有可播放音源（" + first.getMessage() + "）");
    }

    private static MusicPlayer.Track neteaseTrack(Song s) throws IOException {
        long id = parseId(s.id());
        String url = resolve(id);
        List<MusicPlayer.Lyric> lyrics = lyrics(id);
        return new MusicPlayer.Track(null, url, s.name(), s.artist(), lyrics, s.seconds(), id, NETEASE_REFERER);
    }

    /**
     * 歌曲客取流全流程：页面必须用浏览器文档 Accept 拉，服务端才会下发会话 Cookie；
     * 随后同一个 Cookie 调 {@code /api/music}，否则一律 403「访问异常」。
     */
    private static MusicPlayer.Track gequkeTrack(Song s) throws IOException {
        return resolveGequke(s.id(), s.name(), s.artist(), s.seconds());
    }

    private static MusicPlayer.Track gequkeTrackByMeta(String name, String artist) throws IOException {
        List<Song> candidates;
        try {
            // 歌曲客的搜索对“歌名 + 歌手”反而容易 0 条，只搜歌名，再用同名 + 歌手过滤。
            candidates = searchGequke(nz(name), 30);
        } catch (IOException e) {
            return null;
        }
        int attempts = 0;
        for (Song c : candidates) {
            if (!sameTitle(c.name(), name)) continue;
            if (!artistCompatible(c.artist(), artist)) continue;
            attempts++;
            try {
                return resolveGequke(c.id(), c.name(), c.artist(), c.seconds());
            } catch (IOException ignored) {
                if (attempts >= 3) break;
            }
        }
        return null;
    }

    private static MusicPlayer.Track resolveGequke(String id, String fallbackName, String fallbackArtist,
                                                   double fallbackSeconds) throws IOException {
        String songUrl = "https://www.gequke.com/song/" + URLEncoder.encode(nz(id), StandardCharsets.UTF_8);
        Page page = getGequkePage(songUrl);
        if (page.playId.isEmpty()) throw new IOException("歌曲客未给出播放标识");

        String body = "id=" + URLEncoder.encode(page.playId, StandardCharsets.UTF_8) + "&type=0";
        JsonObject root = json(post(GEQUKE_API, body, page.cookieHeader, songUrl));
        int code = (int) num(root, "code", 0);
        if (code != 200) throw new IOException("歌曲客 " + nz(str(root, "msg")));
        JsonObject data = obj(root, "data");
        String url = data == null ? "" : nz(str(data, "url"));
        if (url.isEmpty()) throw new IOException("歌曲客没有返回音频");

        String finalUrl = url;
        boolean aac = false;
        HttpURLConnection c = follow(finalUrl, GEQUKE_REFERER, false);
        try {
            String type = nz(c.getContentType()).toLowerCase(Locale.ROOT);
            long len = c.getContentLengthLong();
            String path = nz(c.getURL().getPath()).toLowerCase(Locale.ROOT);
            boolean mp3 = path.endsWith(".mp3") || type.contains("mpeg") || type.contains("audio/mp3");
            aac = path.endsWith(".aac") || type.contains("aac");
            if (!mp3 && !aac) throw new IOException("歌曲客返回了无法识别的音频格式");
            if (len >= 0 && len < 60_000) throw new IOException("音频文件过小");
            finalUrl = c.getURL().toString();
        } finally {
            c.disconnect();
        }

        String title = page.title.isEmpty() ? nz(fallbackName) : page.title;
        String artist = page.artist.isEmpty() ? nz(fallbackArtist) : page.artist;
        double seconds = page.seconds > 0 ? page.seconds : Math.max(0, fallbackSeconds);

        if (aac) {
            // 酷我给部分曲目只发 AAC（JLayer 解不了）；借剪辑室已连接的 FFmpeg 转成 192k MP3 缓存。
            File local = transcodeToMp3(finalUrl, id, title);
            return new MusicPlayer.Track(local, null, title, artist, page.lyrics, seconds, 0, null);
        }
        return new MusicPlayer.Track(null, finalUrl, title, artist, page.lyrics, seconds, 0, GEQUKE_REFERER);
    }

    /** AAC → MP3，落在剪辑室缓存目录，第二次点同一首直接读文件。 */
    private static File transcodeToMp3(String url, String id, String title) throws IOException {
        StudioFfmpeg.load();
        File ffmpeg = StudioFfmpeg.exe();
        if (ffmpeg == null) {
            throw new IOException("AAC 曲目需要 FFmpeg：请先在剪辑室连接 ffmpeg 文件夹");
        }
        Path dir = StudioProject.cacheDir().resolve("online-music");
        Files.createDirectories(dir);
        String safe = nz(id).replaceAll("[^0-9A-Za-z_-]", "");
        if (safe.isEmpty()) safe = Integer.toHexString(nz(title).hashCode());
        File out = dir.resolve("gequke-" + safe + ".mp3").toFile();
        if (out.isFile() && out.length() > 60_000L) return out;

        File log = dir.resolve("gequke-" + safe + ".log").toFile();
        ProcessBuilder pb = new ProcessBuilder(
                ffmpeg.getAbsolutePath(),
                "-y", "-v", "error",
                "-headers", "Referer: https://www.gequke.com/\r\n",
                "-i", url,
                "-vn", "-c:a", "libmp3lame", "-b:a", "192k",
                "-f", "mp3", out.getAbsolutePath());
        pb.redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.to(log));
        Process p = pb.start();
        boolean done;
        try {
            done = p.waitFor(90, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            done = false;
        }
        if (!done) {
            p.destroyForcibly();
            try {
                p.waitFor(5, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        if (!done || p.exitValue() != 0 || !out.isFile() || out.length() < 60_000L) {
            try {
                Files.deleteIfExists(out.toPath());
            } catch (Throwable ignored) {
            }
            String tail = "";
            try {
                String text = Files.readString(log.toPath(), StandardCharsets.UTF_8);
                tail = text.length() > 260 ? text.substring(text.length() - 260) : text;
            } catch (Throwable ignored) {
            }
            throw new IOException("FFmpeg 转 MP3 失败" + (tail.isEmpty() ? "" : "：" + tail.trim()));
        }
        return out;
    }

    private static MusicPlayer.Track neteaseTrackByMeta(String name, String artist) throws IOException {
        List<Song> candidates = searchNetease((nz(name) + " " + nz(artist)).trim(), 12);
        int attempts = 0;
        for (Song c : candidates) {
            if (!sameTitle(c.name(), name)) continue;
            if (!artistCompatible(c.artist(), artist)) continue;
            attempts++;
            try {
                return neteaseTrack(c);
            } catch (IOException ignored) {
                if (attempts >= 3) break;
            }
        }
        return null;
    }

    /** 直接播一条网络地址（粘贴 mp3 直链 / 电台流）。时长未知，进度条会停 0。 */
    public static MusicPlayer.Track trackFromUrl(String url, String title) throws IOException {
        String u = url == null ? "" : url.trim();
        if (!u.startsWith("http://") && !u.startsWith("https://")) throw new IOException("请输入有效的网络地址");
        HttpURLConnection c = follow(u, NETEASE_REFERER, true);
        try {
            String type = nz(c.getContentType()).toLowerCase(Locale.ROOT);
            if (!type.isEmpty() && !type.startsWith("audio") && !type.startsWith("application/octet-stream")) {
                throw new IOException("该地址不是音频资源");
            }
            String name = nz(title);
            if (name.isEmpty()) {
                String path = c.getURL().getPath();
                name = path.substring(path.lastIndexOf('/') + 1);
                if (name.isEmpty()) name = "网络电台";
            }
            return new MusicPlayer.Track(null, c.getURL().toString(), name, "", new ArrayList<>(), 0);
        } finally {
            c.disconnect();
        }
    }

    // ------------------------------------------------------------ 歌曲客页面

    private static final class Page {
        String playId = "";
        String title = "";
        String artist = "";
        String cookieHeader = "";
        double seconds = 0;
        List<MusicPlayer.Lyric> lyrics = new ArrayList<>();
    }

    private static Page getGequkePage(String url) throws IOException {
        HttpURLConnection c = open(url, GEQUKE_REFERER, false);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
        c.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
        int code = c.getResponseCode();
        if (code != 200) {
            c.disconnect();
            throw new IOException("歌曲客页面 HTTP " + code);
        }
        String cookie = cookieHeaderOf(c);
        String html;
        try (InputStream in = c.getInputStream()) {
            html = readAll(in);
        } finally {
            c.disconnect();
        }

        Page p = new Page();
        p.cookieHeader = cookie;
        p.playId = first(html, "window\\.play_id\\s*=\\s*'([^']+)'");
        p.title = cleanHtml(first(html, "window\\.mp3_title\\s*=\\s*'([^']*)'"));
        p.artist = cleanHtml(first(html, "window\\.mp3_author\\s*=\\s*'([^']*)'"));
        p.lyrics = lyricsFromPage(html);
        for (MusicPlayer.Lyric line : p.lyrics) p.seconds = Math.max(p.seconds, line.time());
        if (p.seconds > 0) p.seconds += 6.0;
        return p;
    }

    /** 页面隐藏的 content-lrc2 就是完整 LRC，只是用 <br /> 分行、HTML 实体转义。 */
    private static List<MusicPlayer.Lyric> lyricsFromPage(String html) {
        List<MusicPlayer.Lyric> out = new ArrayList<>();
        Matcher m = Pattern.compile("<div[^>]*id=\"content-lrc2\"[^>]*>(.*?)</div>",
                Pattern.DOTALL).matcher(html);
        if (!m.find()) return out;
        String raw = m.group(1)
                .replaceAll("(?i)<br\\s*/?>", "\n")
                .replaceAll("<[^>]+>", "");
        parseLrc(unescapeHtml(raw), out);
        return out;
    }

    // ------------------------------------------------------------ 歌词

    /** 取网易云 LRC 歌词（含翻译的话按原词走，翻译不混进来免得一行两语）。 */
    public static List<MusicPlayer.Lyric> lyrics(long id) {
        List<MusicPlayer.Lyric> out = new ArrayList<>();
        try {
            String body = get("https://music.163.com/api/song/lyric?id=" + id + "&lv=1&kv=1&tv=-1",
                    NETEASE_REFERER, true);
            JsonObject root = json(body);
            JsonObject lrc = obj(root, "lrc");
            String text = lrc == null ? null : str(lrc, "lyric");
            if (text == null || text.isEmpty()) return out;
            parseLrc(text, out);
        } catch (Throwable ignored) {
            return out;
        }
        return out;
    }

    /** [mm:ss.xx] 一行；别的标签（[ti:] [ar:] [by:]）跳过。 */
    private static void parseLrc(String text, List<MusicPlayer.Lyric> out) {
        for (String raw : text.split("\n")) {
            String s = raw.trim();
            if (s.length() < 8 || s.charAt(0) != '[') continue;
            int close = s.indexOf(']');
            if (close <= 1) continue;
            String stamp = s.substring(1, close);
            int colon = stamp.indexOf(':');
            if (colon <= 0) continue;
            try {
                int mm = Integer.parseInt(stamp.substring(0, colon).trim());
                double ss = Double.parseDouble(stamp.substring(colon + 1).trim());
                String line = s.substring(close + 1).trim();
                if (!line.isEmpty()) out.add(new MusicPlayer.Lyric(mm * 60 + ss, line));
            } catch (Throwable ignored) {
            }
        }
        out.sort(java.util.Comparator.comparingDouble(MusicPlayer.Lyric::time));
    }

    // ------------------------------------------------------------ 小工具

    private static HttpURLConnection open(String url, String referer, boolean neteaseCookie) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(9000);
        c.setReadTimeout(15000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
        if (referer != null && !referer.isEmpty()) c.setRequestProperty("Referer", referer);
        if (neteaseCookie) c.setRequestProperty("Cookie", neteaseCookieHeader());
        return c;
    }

    /**
     * 自己跟重定向：音乐站先 302 到 CDN，而 CDN 是 http 的，
     * {@link HttpURLConnection} 默认不肯从 https 掉到 http，所以只能手动跟。
     * 返回值是最终那一跳、状态 200 的连接，调用方自己检查类型再关。
     */
    private static HttpURLConnection follow(String start, String referer, boolean neteaseCookie) throws IOException {
        String cur = start;
        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection c = open(cur, referer, neteaseCookie);
            c.setInstanceFollowRedirects(false);
            int code = c.getResponseCode();
            if (code == 200) return c;
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null || loc.isEmpty()) throw new IOException("重定向缺少目标地址");
                cur = new URL(new URL(cur), loc).toString();
                continue;
            }
            c.disconnect();
            throw new IOException("HTTP " + code);
        }
        throw new IOException("重定向次数过多");
    }

    private static String getHtml(String url, String referer) throws IOException {
        HttpURLConnection c = open(url, referer, false);
        c.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
        int code = c.getResponseCode();
        if (code != 200) {
            c.disconnect();
            throw new IOException("HTTP " + code);
        }
        try (InputStream in = c.getInputStream()) {
            return readAll(in);
        } finally {
            c.disconnect();
        }
    }

    private static String get(String url, String referer, boolean neteaseCookie) throws IOException {
        HttpURLConnection c = open(url, referer, neteaseCookie);
        try (InputStream in = c.getInputStream()) {
            return readAll(in);
        } finally {
            c.disconnect();
        }
    }

    private static String post(String url, String body, String cookie, String referer) throws IOException {
        HttpURLConnection c = open(url, referer, false);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
        c.setRequestProperty("Accept", "application/json, text/javascript, */*; q=0.01");
        c.setRequestProperty("X-Requested-With", "http");
        c.setRequestProperty("X-Custom-Header", "Key");
        c.setRequestProperty("Origin", "https://www.gequke.com");
        if (cookie != null && !cookie.isEmpty()) c.setRequestProperty("Cookie", cookie);
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        c.setFixedLengthStreamingMode(bytes.length);
        try (OutputStream out = c.getOutputStream()) {
            out.write(bytes);
        }
        int code = c.getResponseCode();
        InputStream in = code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream();
        String text = "";
        if (in != null) {
            try (InputStream stream = in) {
                text = readAll(stream);
            }
        }
        c.disconnect();
        if (code < 200 || code >= 300) throw new IOException("歌曲客接口 HTTP " + code);
        return text;
    }

    private static String cookieHeaderOf(HttpURLConnection c) {
        Map<String, String> cookies = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> e : c.getHeaderFields().entrySet()) {
            if (e.getKey() == null || !"Set-Cookie".equalsIgnoreCase(e.getKey())) continue;
            for (String raw : e.getValue()) {
                if (raw == null) continue;
                int semi = raw.indexOf(';');
                String pair = semi >= 0 ? raw.substring(0, semi) : raw;
                int eq = pair.indexOf('=');
                if (eq <= 0) continue;
                cookies.put(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
            }
        }
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : cookies.entrySet()) {
            if (b.length() > 0) b.append("; ");
            b.append(e.getKey()).append('=').append(e.getValue());
        }
        return b.toString();
    }

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) >= 0) {
            if (out.size() + n > 4 * 1024 * 1024) throw new IOException("响应过大");
            out.write(buf, 0, n);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String first(String text, String regex) {
        if (text == null) return "";
        Matcher m = Pattern.compile(regex, Pattern.DOTALL).matcher(text);
        return m.find() ? nz(m.group(1)).trim() : "";
    }

    private static String cleanHtml(String s) {
        if (s == null) return "";
        return unescapeHtml(s.replaceAll("<[^>]+>", " "))
                .replace('\u00a0', ' ')
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static String unescapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&nbsp;", " ")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&quot;", "\"")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&amp;", "&");
    }

    private static String matchKey(String name, String artist) {
        return normalize(name) + '\n' + normalize(artist);
    }

    private static String normalize(String s) {
        StringBuilder b = new StringBuilder();
        String v = nz(s).toLowerCase(Locale.ROOT);
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (Character.isLetterOrDigit(c)) b.append(c);
        }
        return b.toString();
    }

    private static boolean sameTitle(String a, String b) {
        String x = normalize(a);
        String y = normalize(b);
        if (x.isEmpty() || y.isEmpty()) return false;
        // 只收完全同名；“晴天 (Live)”归一化后会多出 live，不能当原曲换源。
        return x.equals(y);
    }

    private static boolean artistCompatible(String a, String b) {
        String x = normalize(a);
        String y = normalize(b);
        if (y.isEmpty()) return true;
        if (x.isEmpty()) return false;
        return x.contains(y) || y.contains(x);
    }

    private static long parseId(String id) throws IOException {
        try {
            return Long.parseLong(nz(id));
        } catch (Throwable e) {
            throw new IOException("无效的歌曲 id");
        }
    }

    private static JsonObject json(String body) {
        JsonElement e = JsonParser.parseString(body == null ? "" : body);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
    }

    private static JsonObject obj(JsonObject parent, String key) {
        if (parent == null) return null;
        JsonElement e = parent.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }

    private static JsonArray arr(JsonObject parent, String key) {
        if (parent == null) return null;
        JsonElement e = parent.get(key);
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : null;
    }

    private static String str(JsonObject parent, String key) {
        if (parent == null) return null;
        JsonElement e = parent.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
    }

    private static double num(JsonObject parent, String key, double dflt) {
        if (parent == null) return dflt;
        try {
            JsonElement e = parent.get(key);
            return e != null && e.isJsonPrimitive() ? e.getAsDouble() : dflt;
        } catch (Throwable ignored) {
            return dflt;
        }
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
