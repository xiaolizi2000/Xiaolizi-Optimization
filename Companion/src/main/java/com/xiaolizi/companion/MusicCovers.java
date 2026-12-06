package com.xiaolizi.companion;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 本地歌曲封面：优先同名图片 / mp3 内嵌 APIC，其次已下载缓存，最后按歌名联网搜索。
 * 下载和读盘都在后台线程，贴图注册留在渲染线程。
 */
public final class MusicCovers {

    private static final org.slf4j.Logger LOG = com.mojang.logging.LogUtils.getLogger();
    private static final Map<String, CoverState> STATES = new ConcurrentHashMap<>();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "xl-music-cover");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(4))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private static final class CoverState {
        volatile Identifier texture;
        volatile byte[] ready;
        volatile boolean loading;
        volatile boolean failed;
    }

    private MusicCovers() {
    }

    /** 曲库加载完就后台把所有封面备好，别等画到唱片时再联网。 */
    public static void prefetch(java.util.List<MusicPlayer.Track> tracks) {
        if (tracks == null || tracks.isEmpty()) return;
        int queued = 0;
        for (MusicPlayer.Track track : tracks) {
            if (track == null) continue;
            String key = key(track);
            CoverState state = STATES.computeIfAbsent(key, k -> new CoverState());
            if (state.texture != null || state.ready != null || state.loading || state.failed) continue;
            state.loading = true;
            queued++;
            POOL.submit(() -> load(state, track));
        }
        if (queued > 0) LOG.info("[xl-music] 后台预取封面 {} 首", queued);
    }

    private static void load(CoverState state, MusicPlayer.Track track) {
        byte[] bytes = null;
        try {
            bytes = resolve(track);
        } catch (Throwable t) {
            LOG.warn("[xl-music] 封面加载失败：{}", track.title(), t);
        }
        state.ready = bytes;
        state.loading = false;
        if (bytes == null) state.failed = true;
    }

    /** 渲染线程调用；还没加载好时返回 null，并自动排队加载。 */
    public static Identifier get(MusicPlayer.Track track) {
        if (track == null) return null;
        String key = key(track);
        CoverState state = STATES.computeIfAbsent(key, k -> new CoverState());
        if (state.texture != null) return state.texture;
        if (state.ready != null) {
            byte[] bytes = state.ready;
            state.ready = null;
            Identifier id = register(key, bytes);
            state.texture = id;
            if (id == null) {
                state.failed = true;
                LOG.warn("[xl-music] 封面不可用：{}（{} 字节）", track.title(), bytes == null ? 0 : bytes.length);
            }
            return id;
        }
        if (!state.loading && !state.failed) {
            state.loading = true;
            POOL.submit(() -> load(state, track));
        }
        return null;
    }

    public static void clear() {
        try {
            for (CoverState state : STATES.values()) {
                if (state.texture != null) {
                    Minecraft.getInstance().getTextureManager().release(state.texture);
                }
            }
        } catch (Throwable ignored) {
        }
        STATES.clear();
    }

    private static String key(MusicPlayer.Track track) {
        if (track.file() != null) {
            try {
                return "f:" + track.file().getCanonicalPath().toLowerCase(Locale.ROOT);
            } catch (Throwable ignored) {
                return "f:" + track.file().getAbsolutePath().toLowerCase(Locale.ROOT);
            }
        }
        return "o:" + track.title() + "|" + track.artist();
    }

    private static Identifier register(String key, byte[] bytes) {
        if (bytes == null || bytes.length < 32) return null;
        try {
            NativeImage image = NativeImage.read(bytes);
            String hash = Integer.toHexString(key.hashCode());
            Identifier id = Identifier.fromNamespaceAndPath(XiaoliziCompanion.MODID, "covers/" + hash);
            DynamicTexture texture = new DynamicTexture(() -> "xl-cover-" + hash, image);
            Minecraft.getInstance().getTextureManager().register(id, texture);
            return id;
        } catch (Throwable t) {
            LOG.warn("[xl-music] 封面贴图注册失败", t);
            return null;
        }
    }

    private static byte[] resolve(MusicPlayer.Track track) throws Exception {
        if (track.file() != null) {
            byte[] local = sidecar(track.file());
            if (local != null) return toPng(local);
            if (track.file().getName().toLowerCase(Locale.ROOT).endsWith(".mp3")) {
                byte[] embedded = mp3Cover(track.file());
                if (embedded != null) {
                    embedded = toPng(embedded);
                    saveCache(track, embedded);
                    return embedded;
                }
            }
        }
        File cached = cachedFile(track);
        if (cached.isFile()) {
            byte[] original = Files.readAllBytes(cached.toPath());
            byte[] bytes = toPng(original);
            if (bytes != null) {
                if (!Arrays.equals(original, bytes)) saveCache(track, bytes);
                return bytes;
            }
        }
        byte[] downloaded = searchOnline(track);
        if (downloaded != null) {
            downloaded = toPng(downloaded);
            if (downloaded != null) {
                saveCache(track, downloaded);
                return downloaded;
            }
        }
        return null;
    }

    private static byte[] sidecar(File song) throws Exception {
        String name = song.getName();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        File dir = song.getParentFile();
        String[] names = {
                base + ".jpg", base + ".jpeg", base + ".png",
                "cover.jpg", "cover.jpeg", "cover.png",
                "folder.jpg", "folder.jpeg", "folder.png",
                "front.jpg", "front.png"
        };
        for (String n : names) {
            File f = new File(dir, n);
            if (f.isFile()) {
                byte[] bytes = Files.readAllBytes(f.toPath());
                if (isImage(bytes)) return bytes;
            }
        }
        return null;
    }

    private static File cachedFile(MusicPlayer.Track track) {
        File dir = dataFolder();
        String base = safe(track.title() + "-" + track.artist());
        String hash = Integer.toHexString(key(track).hashCode());
        String prefix = base.isEmpty() ? "cover" : base;
        for (String ext : new String[]{".png", ".jpg", ".jpeg"}) {
            File f = new File(dir, prefix + "-" + hash + ext);
            if (f.isFile()) return f;
        }
        return new File(dir, prefix + "-" + hash + ".png");
    }

    private static void saveCache(MusicPlayer.Track track, byte[] bytes) {
        try {
            File dir = dataFolder();
            Files.createDirectories(dir.toPath());
            File out = cachedFile(track);
            if (!out.getName().toLowerCase(Locale.ROOT).endsWith(".png")) {
                out = new File(dir, out.getName().replaceAll("(?i)\\.(jpg|jpeg|png)$", "") + ".png");
            }
            // 旧版本可能把 JPEG 存成了 .jpg；这里统一改存 PNG，避免 NativeImage 再报 Bad PNG Signature
            String stem = out.getName().replaceAll("(?i)\\.png$", "");
            for (String ext : new String[]{".jpg", ".jpeg"}) {
                Files.deleteIfExists(new File(dir, stem + ext).toPath());
            }
            Files.write(out.toPath(), bytes);
        } catch (Throwable ignored) {
        }
    }

    public static File dataFolder() {
        return new File(Minecraft.getInstance().gameDirectory, "xiaolizi/music/data");
    }

    private static String safe(String text) {
        if (text == null) return "";
        String s = text.replaceAll("[\\\\/:*?\"<>|\\r\\n\\t]", "_").trim();
        if (s.length() > 42) s = s.substring(0, 42);
        return s;
    }

    // ------------------------------------------------------------ 联网搜索

    private static byte[] searchOnline(MusicPlayer.Track track) {
        String title = track.title() == null ? "" : track.title().trim();
        String artist = track.artist() == null ? "" : track.artist().trim();
        if (title.isEmpty()) return null;
        String term = artist.isEmpty() ? title : title + " " + artist;
        byte[] bytes = fromItunes(term);
        if (bytes != null) return bytes;
        return fromNetease(term);
    }

    private static byte[] fromItunes(String term) {
        try {
            String q = URLEncoder.encode(term, StandardCharsets.UTF_8);
            JsonObject root = getJson("https://itunes.apple.com/search?media=music&entity=song&limit=1&term=" + q);
            JsonArray results = root.getAsJsonArray("results");
            if (results == null || results.isEmpty()) return null;
            String art = results.get(0).getAsJsonObject().get("artworkUrl100").getAsString();
            art = art.replace("/100x100bb.", "/600x600bb.");
            return download(art);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static byte[] fromNetease(String term) {
        try {
            String q = URLEncoder.encode(term, StandardCharsets.UTF_8);
            JsonObject root = getJson("https://music.163.com/api/search/get/web?s=" + q + "&type=1&limit=1");
            JsonObject result = root.getAsJsonObject("result");
            if (result == null) return null;
            JsonArray songs = result.getAsJsonArray("songs");
            if (songs == null || songs.isEmpty()) return null;
            String pic = songs.get(0).getAsJsonObject().getAsJsonObject("album").get("picUrl").getAsString();
            if (pic == null || pic.isBlank()) return null;
            return download(pic + "?param=600y600");
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static JsonObject getJson(String url) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(6))
                .header("User-Agent", "Mozilla/5.0 XiaoliziCompanion")
                .GET().build();
        HttpResponse<String> res = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (res.statusCode() / 100 != 2) return null;
        return JsonParser.parseString(res.body()).getAsJsonObject();
    }

    private static byte[] download(String url) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(8))
                    .header("User-Agent", "Mozilla/5.0 XiaoliziCompanion")
                    .GET().build();
            HttpResponse<byte[]> res = HTTP.send(req, HttpResponse.BodyHandlers.ofByteArray());
            return res.statusCode() / 100 == 2 && isImage(res.body()) ? res.body() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    // ------------------------------------------------------------ mp3 APIC

    private static byte[] mp3Cover(File file) throws Exception {
        byte[] all;
        try (InputStream in = Files.newInputStream(file.toPath())) {
            all = in.readNBytes(24 * 1024 * 1024);
        }
        if (all.length < 10 || all[0] != 'I' || all[1] != 'D' || all[2] != '3') return null;
        int version = all[3] & 0xFF;
        int tagSize = syncsafe(all, 6);
        int pos = 10;
        int end = Math.min(all.length, 10 + tagSize);
        while (pos + 10 <= end) {
            String id = new String(all, pos, 4, StandardCharsets.ISO_8859_1);
            if (!id.matches("[A-Z0-9]{4}")) break;
            int size = version == 4 ? syncsafe(all, pos + 4) : be32(all, pos + 4);
            int start = pos + 10;
            if (size <= 0 || start + size > all.length) break;
            if ("APIC".equals(id)) {
                byte[] pic = apic(all, start, size);
                if (pic != null) return pic;
            }
            pos = start + size;
        }
        return null;
    }

    private static byte[] apic(byte[] data, int start, int size) {
        int end = start + size;
        if (start >= end) return null;
        int enc = data[start] & 0xFF;
        int p = start + 1;
        while (p < end && data[p] != 0) p++; // MIME
        p++;
        if (p >= end) return null;
        p++; // picture type
        if (enc == 1 || enc == 2) {
            while (p + 1 < end && !(data[p] == 0 && data[p + 1] == 0)) p += 2;
            p += 2;
        } else {
            while (p < end && data[p] != 0) p++;
            p++;
        }
        if (p >= end) return null;
        byte[] pic = Arrays.copyOfRange(data, p, end);
        return isImage(pic) ? pic : null;
    }

    private static int syncsafe(byte[] b, int off) {
        return ((b[off] & 0x7F) << 21) | ((b[off + 1] & 0x7F) << 14)
                | ((b[off + 2] & 0x7F) << 7) | (b[off + 3] & 0x7F);
    }

    private static int be32(byte[] b, int off) {
        return ((b[off] & 0xFF) << 24) | ((b[off + 1] & 0xFF) << 16)
                | ((b[off + 2] & 0xFF) << 8) | (b[off + 3] & 0xFF);
    }

    /** NativeImage 只吃 PNG；顺便缩到 192，HUD 只画 20/28 像素，太大只会拖慢上传。 */
    private static byte[] toPng(byte[] bytes) {
        if (bytes == null || bytes.length < 16) return null;
        if (!isImage(bytes)) return null;
        int max = 192;
        if (png(bytes) && bytes.length > 24) {
            int w = be32(bytes, 16);
            int h = be32(bytes, 20);
            if (w > 0 && h > 0 && w <= max && h <= max) return bytes;
        }
        try {
            BufferedImage src = ImageIO.read(new ByteArrayInputStream(bytes));
            if (src == null) return null;
            int w = src.getWidth();
            int h = src.getHeight();
            if (w > max || h > max) {
                double scale = Math.min(max / (double) w, max / (double) h);
                w = Math.max(1, (int) Math.round(w * scale));
                h = Math.max(1, (int) Math.round(h * scale));
            }
            BufferedImage dst = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = dst.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(src, 0, 0, w, h, null);
            g.dispose();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(dst, "png", out);
            return out.toByteArray();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isImage(byte[] b) {
        return b != null && (png(b) || (b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8));
    }

    private static boolean png(byte[] b) {
        return b != null && b.length > 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
    }
}
