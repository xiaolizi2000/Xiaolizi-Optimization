package com.xiaolizi.companion;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 在线音乐：搜歌 + 拿直链 + 拿歌词，来源是网易云的公开接口。
 *
 * <p>只用"搜索 → 试听直链"这条路：<b>不需要登录、不需要会员</b>，能放的是网易云对外开放试听的那些歌；
 * 版权受限的会 404/返回网页，这里统一判成"该曲目无公开试听"，界面上标灰不给点。
 * 没有做缓存，也不保存任何账号信息。</p>
 *
 * <p>所有方法都会阻塞（网络 IO），必须在后台线程调用；拿到的东西再 {@code mc.execute} 回游戏线程。</p>
 */
public final class OnlineMusic {

    /** 音乐站对 UA 挑得比较细，用桌面浏览器串最稳。 */
    public static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    private static final String REFERER = "https://music.163.com/";

    /** 一条搜索结果。{@code seconds} 由接口的毫秒换算，进度条和快进都靠它。 */
    public record Song(long id, String name, String artist, String album, double seconds, boolean vip) {

        public String clock() {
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
     * <p>很多冷门歌在网易云只收录了“歌名”或“歌名 + 现场版”这种条目，
     * 直接搜“歌手 - 歌名（Live）”会一条都没有。这里把括号、feat.、
     * 分隔符两边拆开，优先长的那段（通常是歌名），最多给 4 个候选词。</p>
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

    public static List<Song> search(String keyword, int limit) throws IOException {
        String kw = keyword == null ? "" : keyword.trim();
        if (kw.isEmpty()) return List.of();
        String url = "https://music.163.com/api/search/get?s=" + URLEncoder.encode(kw, StandardCharsets.UTF_8)
                + "&type=1&limit=" + Math.max(1, Math.min(50, limit)) + "&offset=0";
        JsonObject root = json(get(url));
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
            out.add(new Song(id, nz(name), who.toString(), albumName, secs, fee == 1));
        }
        return out;
    }

    // ------------------------------------------------------------ 直链

    /**
     * 把歌曲 id 换成能直接喂给播放器的 mp3 地址。
     *
     * <p>走的是"外链试听"接口：先 302 到 CDN，跟过去以后检查是不是真的音频。
     * 不是音频（版权受限、需要付费）就抛 {@link IOException}。</p>
     */
    public static String resolve(long id) throws IOException {
        String outer = "https://music.163.com/song/media/outer/url?id=" + id + ".mp3";
        HttpURLConnection c = follow(outer);
        try {
            String type = nz(c.getContentType()).toLowerCase();
            long len = c.getContentLengthLong();
            if (!type.startsWith("audio") || (len >= 0 && len < 200_000)) {
                throw new IOException("该曲目无公开试听");
            }
            return c.getURL().toString();
        } finally {
            c.disconnect();
        }
    }

    /** 搜索词 / 粘贴的文本里如果要的是某个歌单曲目，抠出 id；抠不到返回 -1。 */
    public static long songIdOf(String text) {
        if (text == null) return -1;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("[?&#]id=(\\d{3,})").matcher(text);
        if (m.find()) {
            try {
                return Long.parseLong(m.group(1));
            } catch (Throwable ignored) {
            }
        }
        return -1;
    }

    /** 搜索结果 → 可播放的曲目（顺手把歌词也取回来）。 */
    public static MusicPlayer.Track toTrack(Song s) throws IOException {
        String url = resolve(s.id());
        List<MusicPlayer.Lyric> lyrics = lyrics(s.id());
        return new MusicPlayer.Track(null, url, s.name(), s.artist(), lyrics, s.seconds(), s.id());
    }

    /** 直接播一条网络地址（粘贴 mp3 直链 / 电台流）。时长未知，进度条会停 0。 */
    public static MusicPlayer.Track trackFromUrl(String url, String title) throws IOException {
        String u = url == null ? "" : url.trim();
        if (!u.startsWith("http://") && !u.startsWith("https://")) throw new IOException("请输入有效的网络地址");
        HttpURLConnection c = follow(u);
        try {
            String type = nz(c.getContentType()).toLowerCase();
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

    // ------------------------------------------------------------ 歌词

    /** 取 LRC 歌词（含翻译的话按原词走，翻译不混进来免得一行两语）。 */
    public static List<MusicPlayer.Lyric> lyrics(long id) {
        List<MusicPlayer.Lyric> out = new ArrayList<>();
        try {
            String body = get("https://music.163.com/api/song/lyric?id=" + id + "&lv=1&kv=1&tv=-1");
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

    private static HttpURLConnection open(String url, String referer) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(9000);
        c.setReadTimeout(12000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Referer", referer);
        c.setRequestProperty("Cookie", "appver=8.9.70; os=pc");
        return c;
    }

    /**
     * 自己跟重定向：音乐站先 302 到 CDN，而 CDN 是 http 的，
     * {@link HttpURLConnection} 默认不肯从 https 掉到 http，所以只能手动跟。
     * 返回值是最终那一跳、状态 200 的连接，调用方自己检查类型再关。
     */
    private static HttpURLConnection follow(String start) throws IOException {
        String cur = start;
        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection c = open(cur, REFERER);
            c.setInstanceFollowRedirects(false);
            int code = c.getResponseCode();
            if (code == 200) return c;
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null || loc.isEmpty()) throw new IOException("重定向缺少目标地址");
                cur = new java.net.URL(new java.net.URL(cur), loc).toString();
                continue;
            }
            c.disconnect();
            throw new IOException("HTTP " + code);
        }
        throw new IOException("重定向次数过多");
    }

    private static String get(String url) throws IOException {
        HttpURLConnection c = open(url, REFERER);
        try (InputStream in = c.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } finally {
            c.disconnect();
        }
    }

    private static JsonObject json(String body) {
        JsonElement e = JsonParser.parseString(body);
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
