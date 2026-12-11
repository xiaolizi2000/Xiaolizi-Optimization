package com.xiaolizi.companion;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;

import java.io.File;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 本地歌曲没有同名 .lrc 时，只按歌名去网上找歌词。
 *
 * <p>下载的歌词和联网封面统一放在 {@code xiaolizi/music/data}，
 * 文件名是「歌名-哈希.lrc」，下次启动直接读缓存，不再联网。</p>
 */
public final class MusicLyrics {

    private static final org.slf4j.Logger LOG = com.mojang.logging.LogUtils.getLogger();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "xl-music-lyrics");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private static final Map<String, State> STATES = new ConcurrentHashMap<>();

    private static final class State {
        volatile boolean loading;
        volatile boolean failed;
    }

    private MusicLyrics() {
    }

    /** 曲库重扫后调用：有缓存的立刻贴回去，没歌词的排后台按歌名找。 */
    public static void prefetch(List<MusicPlayer.Track> tracks) {
        if (tracks == null || tracks.isEmpty()) return;
        for (MusicPlayer.Track track : tracks) {
            if (track == null || !track.lyrics().isEmpty()) continue;
            String title = songTitle(track.title());
            if (title.isEmpty()) continue;
            State state = STATES.computeIfAbsent(title.toLowerCase(Locale.ROOT), k -> new State());
            if (state.loading || state.failed) continue;
            File cache = cachedFile(track);
            if (cache.isFile() && trustedCache(cache, title)) {
                List<MusicPlayer.Lyric> cached = read(cache);
                if (!cached.isEmpty()) {
                    apply(track, cached, "缓存");
                    continue;
                }
            }
            state.loading = true;
            POOL.submit(() -> download(state, track, title));
        }
    }

    private static void download(State state, MusicPlayer.Track track, String title) {
        List<MusicPlayer.Lyric> lines = List.of();
        String source = "";
        try {
            lines = fromLrcLib(title);
            if (!lines.isEmpty()) source = "LRCLIB";
            if (lines.isEmpty()) {
                lines = fromNetease(title);
                if (!lines.isEmpty()) source = "网易云";
            }
            if (lines.isEmpty() && track.seconds() > 1 && !title.isEmpty()) {
                source = "";
            }
        } catch (Throwable t) {
            LOG.warn("[xl-music] 在线歌词失败：{}", title, t);
        }
        state.loading = false;
        if (lines.isEmpty()) {
            state.failed = true;
            LOG.info("[xl-music] 没找到歌词：{}", title);
            return;
        }
        save(track, lines);
        apply(track, lines, source);
    }

    /** LRC 文本落盘；写的是标准时间轴，下次加载直接用。 */
    private static void save(MusicPlayer.Track track, List<MusicPlayer.Lyric> lines) {
        try {
            File out = cachedFile(track);
            Files.createDirectories(out.getParentFile().toPath());
            StringBuilder sb = new StringBuilder();
            sb.append("[ti:").append(songTitle(track.title())).append("]\n");
            if (track.artist() != null && !track.artist().isBlank()) {
                sb.append("[ar:").append(track.artist().trim()).append("]\n");
            }
            for (MusicPlayer.Lyric line : lines) {
                int sec = (int) Math.floor(line.time());
                int mm = sec / 60;
                double ss = line.time() - mm * 60.0;
                sb.append(String.format(Locale.ROOT, "[%02d:%05.2f]%s\n", mm, ss, line.text()));
            }
            Files.writeString(out.toPath(), sb.toString(), StandardCharsets.UTF_8);
            // 只有标题逐词一致的下载才写这个标记；老缓存没有标记，统一视为不可信
            Files.writeString(markerFile(out).toPath(), normTitle(songTitle(track.title())) + "\n",
                    StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
        }
    }

    private static List<MusicPlayer.Lyric> read(File file) {
        try {
            return parse(Files.readString(file.toPath(), StandardCharsets.UTF_8));
        } catch (Throwable ignored) {
            return List.of();
        }
    }

    private static void apply(MusicPlayer.Track track, List<MusicPlayer.Lyric> lines, String source) {
        if (lines == null || lines.isEmpty()) return;
        Minecraft.getInstance().execute(() -> {
            try {
                List<MusicPlayer.Lyric> dest = track.lyrics();
                if (dest.isEmpty()) {
                    dest.addAll(lines);
                    LOG.info("[xl-music] 已补歌词 {} 行（{}）：{}", lines.size(), source, track.title());
                }
            } catch (Throwable ignored) {
            }
        });
    }

    // ------------------------------------------------------------ 联网

    /** 标题必须逐词一致；只忽略大小写和多余空白，标点和文字都不放宽。 */
    private static boolean sameTitle(String wanted, String found) {
        String a = normTitle(wanted);
        String b = normTitle(found);
        return !a.isEmpty() && a.equals(b);
    }

    private static String normTitle(String text) {
        if (text == null) return "";
        return text.replace('\u3000', ' ').trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    /** 只传歌名，不拼歌手；LRCLIB 的同步歌词质量最好。 */
    private static List<MusicPlayer.Lyric> fromLrcLib(String title) {
        try {
            String q = URLEncoder.encode(title, StandardCharsets.UTF_8);
            JsonElement root = getJson("https://lrclib.net/api/search?track_name=" + q);
            if (root == null || !root.isJsonArray()) return List.of();
            JsonArray arr = root.getAsJsonArray();
            List<MusicPlayer.Lyric> plainFallback = List.of();
            for (JsonElement item : arr) {
                if (!item.isJsonObject()) continue;
                JsonObject song = item.getAsJsonObject();
                // 只认标题完全一致的条目：多一个词、少一个词都不加载
                if (!sameTitle(title, str(song, "trackName"))) continue;
                String synced = str(song, "syncedLyrics");
                if (!synced.isBlank()) {
                    List<MusicPlayer.Lyric> lines = parse(synced);
                    if (!lines.isEmpty()) return lines;
                }
                if (plainFallback.isEmpty()) {
                    String plain = str(song, "plainLyrics");
                    if (!plain.isBlank()) plainFallback = parse(plain);
                }
            }
            return plainFallback;
        } catch (Throwable ignored) {
            return List.of();
        }
    }

    private static List<MusicPlayer.Lyric> fromNetease(String title) {
        try {
            String q = URLEncoder.encode(title, StandardCharsets.UTF_8);
            JsonObject root = getJsonObject("https://music.163.com/api/search/get?s=" + q
                    + "&type=1&limit=3&offset=0");
            JsonObject result = root == null ? null : obj(root, "result");
            JsonArray songs = result == null ? null : arr(result, "songs");
            if (songs == null) return List.of();
            for (JsonElement item : songs) {
                if (!item.isJsonObject()) continue;
                JsonObject song = item.getAsJsonObject();
                if (!sameTitle(title, str(song, "name"))) continue;
                long id = song.has("id") ? song.get("id").getAsLong() : 0;
                if (id <= 0) continue;
                JsonObject lyric = getJsonObject("https://music.163.com/api/song/lyric?id=" + id
                        + "&lv=1&kv=1&tv=-1");
                if (lyric == null) continue;
                JsonObject main = obj(lyric, "lrc");
                String text = main == null ? "" : str(main, "lyric");
                if (text.isBlank()) {
                    JsonObject k = obj(lyric, "klyric");
                    text = k == null ? "" : str(k, "lyric");
                }
                if (!text.isBlank()) {
                    List<MusicPlayer.Lyric> lines = parse(text);
                    if (!lines.isEmpty()) return lines;
                }
            }
        } catch (Throwable ignored) {
            return List.of();
        }
        return List.of();
    }

    private static JsonElement getJson(String url) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(8))
                .header("User-Agent", "Mozilla/5.0 XiaoliziCompanion/1.4.1")
                .header("Accept", "application/json")
                .GET();
        if (url.startsWith("https://music.163.com/")) {
            b.header("Referer", "https://music.163.com/");
        }
        HttpResponse<String> res = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (res.statusCode() / 100 != 2 || res.body() == null || res.body().isBlank()) return null;
        return JsonParser.parseString(res.body());
    }

    private static JsonObject getJsonObject(String url) throws Exception {
        JsonElement root = getJson(url);
        return root != null && root.isJsonObject() ? root.getAsJsonObject() : null;
    }

    private static JsonObject obj(JsonObject root, String key) {
        JsonElement e = root.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }

    private static JsonArray arr(JsonObject root, String key) {
        JsonElement e = root.get(key);
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : null;
    }

    private static String str(JsonObject root, String key) {
        JsonElement e = root.get(key);
        return e == null || e.isJsonNull() ? "" : e.getAsString();
    }

    // ------------------------------------------------------------ LRC 解析

    /**
     * 解析 LRC；没有时间轴的纯文本歌词也接收，按 3.6 秒一行铺开，
     * 至少能在播放时滚起来，不是一坨不动的字。
     */
    static List<MusicPlayer.Lyric> parse(String text) {
        List<MusicPlayer.Lyric> timed = new ArrayList<>();
        List<String> plain = new ArrayList<>();
        if (text == null) return timed;
        for (String raw : text.split("\\r?\\n")) {
            String s = raw.trim();
            if (s.isEmpty()) continue;
            if (s.startsWith("[") && s.indexOf(']') > 1) {
                int close = s.indexOf(']');
                String stamp = s.substring(1, close);
                int colon = stamp.indexOf(':');
                if (colon > 0) {
                    try {
                        int mm = Integer.parseInt(stamp.substring(0, colon).trim());
                        double ss = Double.parseDouble(stamp.substring(colon + 1).trim());
                        String line = s.substring(close + 1).trim();
                        if (!line.isEmpty()) timed.add(new MusicPlayer.Lyric(mm * 60 + ss, line));
                        continue;
                    } catch (Throwable ignored) {
                    }
                }
            }
            if (s.startsWith("[") && s.endsWith("]")) continue;
            plain.add(s);
        }
        if (!timed.isEmpty()) {
            timed.sort(java.util.Comparator.comparingDouble(MusicPlayer.Lyric::time));
            return dedupe(timed);
        }
        if (plain.isEmpty()) return List.of();
        List<MusicPlayer.Lyric> out = new ArrayList<>();
        for (int i = 0; i < plain.size(); i++) {
            out.add(new MusicPlayer.Lyric(1.2 + i * 3.6, plain.get(i)));
        }
        return dedupe(out);
    }

    /** 同一时间同一句只留一次；纯文本转时间轴时也顺手去重空行。 */
    private static List<MusicPlayer.Lyric> dedupe(List<MusicPlayer.Lyric> lines) {
        Set<String> seen = new LinkedHashSet<>();
        List<MusicPlayer.Lyric> out = new ArrayList<>();
        for (MusicPlayer.Lyric line : lines) {
            String key = String.format(Locale.ROOT, "%.2f|%s", line.time(), line.text());
            if (seen.add(key)) out.add(line);
        }
        return out;
    }

    // ------------------------------------------------------------ 缓存

    public static File cachedFile(MusicPlayer.Track track) {
        File dir = MusicCovers.dataFolder();
        String title = songTitle(track.title());
        if (title.isEmpty()) title = "music";
        int hash = title.hashCode();
        return new File(dir, title + "-" + Integer.toHexString(hash) + ".lrc");
    }

    private static File markerFile(File lrc) {
        return new File(lrc.getParentFile(), lrc.getName() + ".exact");
    }

    /** 只信任新版本写的精确匹配标记；旧版广搜留下的缓存一律重下。 */
    private static boolean trustedCache(File lrc, String title) {
        try {
            File marker = markerFile(lrc);
            if (!marker.isFile()) return false;
            String saved = Files.readString(marker.toPath(), StandardCharsets.UTF_8).trim();
            return normTitle(saved).equals(normTitle(title));
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * 只取歌名：先按顶层「 - 」拆歌手前缀，再按顶层「-」拆后缀，
     * 括号里的连字符不算；最后去掉 (Live)/(Clean)/(纯音乐) 这类尾巴。
     */
    static String songTitle(String raw) {
        if (raw == null) return "";
        String name = raw.replaceAll("(?i)\\.(mp3|lrc|wav|flac|m4a|ogg)$", "").trim();
        int spaced = topLevel(name, " - ");
        if (spaced > 0 && spaced + 3 < name.length()) {
            name = name.substring(spaced + 3);
        } else {
            int dash = topLevel(name, "-");
            if (dash > 0 && dash + 1 < name.length()) {
                name = name.substring(0, dash);
            }
        }
        // 连续剥掉尾部括号说明，带括号的正片名不受影响
        while (true) {
            String next = name.replaceAll("\\s*[\\(（\\[][^\\)）\\]]*[\\)）\\]]\\s*$", "").trim();
            if (next.equals(name)) break;
            name = next;
        }
        name = name.replaceAll("\\s*[\\(（\\[][^\\)）\\]]*$", "").trim();
        return clean(name);
    }

    /** 在括号外找分隔符；找不到返回 -1。 */
    private static int topLevel(String text, String needle) {
        int depth = 0;
        for (int i = 0; i <= text.length() - needle.length(); i++) {
            char c = text.charAt(i);
            if (c == '(' || c == '（' || c == '[') {
                depth++;
                continue;
            }
            if (c == ')' || c == '）' || c == ']') {
                if (depth > 0) depth--;
                continue;
            }
            if (depth == 0 && text.startsWith(needle, i)) return i;
        }
        return -1;
    }

    private static String clean(String text) {
        if (text == null) return "";
        String s = text.replaceAll("[\\\\/:*?\"<>|\\r\\n\\t]", "_").trim();
        if (s.length() > 42) s = s.substring(0, 42);
        return s;
    }
}
