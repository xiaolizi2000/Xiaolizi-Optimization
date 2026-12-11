package com.xiaolizi.companion;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.loading.FMLPaths;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 轻量录像：ffmpeg 抓 Minecraft 窗口，同时按 20Hz 记录玩家位置、视角和维度。
 *
 * <p>不写世界存档、不注入渲染管线，所以不会和 Sodium、光影或其他模组抢帧。
 * 每次录制是一个目录：video.mp4 + path.jsonl + meta.json + ffmpeg.log。</p>
 */
public final class ReplayRecorder {

    public static final int FPS = 30;
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");
    private static final DateTimeFormatter READABLE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static volatile boolean recording;
    private static volatile Process process;
    private static volatile BufferedWriter pathWriter;
    private static volatile Path folder;
    private static volatile Path videoFile;
    private static volatile Path pathFile;
    private static volatile long startedMs;
    private static volatile long startNanos;
    private static volatile int samples;
    private static volatile String dimension = "";
    private static volatile String windowTitle = "Minecraft";
    private static volatile String startedText = "";
    private static volatile int videoW;
    private static volatile int videoH;
    private static volatile String lastError = "";
    private static volatile double distance;

    private ReplayRecorder() {
    }

    public static Path root() {
        return FMLPaths.GAMEDIR.get().resolve("config").resolve("xiaolizi-replay").resolve("recordings");
    }

    public static boolean recording() {
        return recording;
    }

    public static String error() {
        return lastError;
    }

    public static String folderName() {
        Path f = folder;
        return f == null ? "" : f.getFileName().toString();
    }

    public static String statusText() {
        if (!recording) return lastError.isBlank() ? "未在录制" : lastError;
        return "录制中 " + durationText(elapsedMs());
    }

    public static long elapsedMs() {
        if (!recording) return 0;
        return Math.max(0, (System.nanoTime() - startNanos) / 1_000_000L);
    }

    public static int sampleCount() {
        return samples;
    }

    public static String sizeHint() {
        Path v = videoFile;
        try {
            if (v != null && Files.isRegularFile(v)) {
                long b = Files.size(v);
                if (b < 1_048_576) return String.format(Locale.ROOT, "%.0f KB", b / 1024.0);
                return String.format(Locale.ROOT, "%.1f MB", b / 1_048_576.0);
            }
        } catch (Throwable ignored) {
        }
        return "写入中";
    }

    public static String formatDuration(long ms) {
        if (ms < 60_000L) return String.format(Locale.ROOT, "%.1f 秒", ms / 1000.0);
        long sec = ms / 1000L;
        return String.format(Locale.ROOT, "%d:%02d", sec / 60, sec % 60);
    }

    public static String durationText(long ms) {
        long sec = Math.max(0, ms / 1000L);
        return String.format(Locale.ROOT, "%02d:%02d", sec / 60, sec % 60);
    }

    /** 开始录制；成功返回 true。失败原因放在 error()。 */
    public static synchronized boolean start(Minecraft mc) {
        if (recording) return true;
        lastError = "";
        if (mc == null || mc.player == null || mc.level == null) {
            lastError = "先进入世界再录制";
            return false;
        }
        StudioFfmpeg.load();
        File ffmpeg = StudioFfmpeg.exe();
        if (ffmpeg == null) {
            lastError = "FFmpeg 未连接，先到剪辑室导出面板指定 ffmpeg 目录";
            return false;
        }
        try {
            Path dir = root().resolve(LocalDateTime.now().format(STAMP));
            Files.createDirectories(dir);
            Path video = dir.resolve("video.mp4");
            Path path = dir.resolve("path.jsonl");
            String title = windowTitle(mc);
            int vx = Math.max(0, mc.getWindow().getX());
            int vy = Math.max(0, mc.getWindow().getY());
            int vw = Math.max(2, mc.getWindow().getWidth());
            int vh = Math.max(2, mc.getWindow().getHeight());
            vw &= ~1;
            vh &= ~1;
            ProcessBuilder pb = new ProcessBuilder(
                    ffmpeg.getAbsolutePath(),
                    "-hide_banner", "-loglevel", "warning",
                    "-f", "gdigrab", "-framerate", String.valueOf(FPS), "-draw_mouse", "0",
                    "-offset_x", String.valueOf(vx), "-offset_y", String.valueOf(vy),
                    "-video_size", vw + "x" + vh,
                    "-i", "desktop",
                    "-c:v", "libx264", "-preset", "ultrafast", "-crf", "23",
                    "-pix_fmt", "yuv420p", "-movflags", "+faststart",
                    "-y", video.toString());
            pb.redirectErrorStream(true);
            pb.redirectOutput(dir.resolve("ffmpeg.log").toFile());
            Process p = pb.start();
            Thread.sleep(350);
            if (!p.isAlive()) {
                lastError = "窗口抓取没有启动：" + tailLog(dir.resolve("ffmpeg.log"));
                return false;
            }
            BufferedWriter w = Files.newBufferedWriter(path, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
            process = p;
            folder = dir;
            videoFile = video;
            pathFile = path;
            pathWriter = w;
            startedMs = System.currentTimeMillis();
            startNanos = System.nanoTime();
            startedText = LocalDateTime.now().format(READABLE);
            videoW = vw;
            videoH = vh;
            samples = 0;
            distance = 0;
            dimension = mc.level.dimension().identifier().toString();
            windowTitle = title;
            recording = true;
            writeMeta(0);
            if (mc.player != null) {
                mc.player.sendSystemMessage(Component.literal("§a● 开始录像 §7" + dir.getFileName()));
            }
            return true;
        } catch (Throwable t) {
            lastError = "录像启动失败：" + shortMsg(t);
            cleanupProcess();
            return false;
        }
    }

    /** 停止录制；视频由 ffmpeg 自己收尾，避免留下损坏的 MP4。 */
    public static synchronized void stop(Minecraft mc) {
        if (!recording) return;
        recording = false;
        long endMs = System.currentTimeMillis();
        long dur = Math.max(1, endMs - startedMs);
        try {
            if (pathWriter != null) {
                pathWriter.flush();
                pathWriter.close();
            }
        } catch (Throwable ignored) {
        }
        pathWriter = null;
        writeMeta(dur);
        Process p = process;
        process = null;
        if (p != null) {
            try {
                p.getOutputStream().write("q\n".getBytes(StandardCharsets.US_ASCII));
                p.getOutputStream().flush();
            } catch (Throwable ignored) {
            }
            Thread waiter = new Thread(() -> {
                try {
                    if (!p.waitFor(4, java.util.concurrent.TimeUnit.SECONDS)) p.destroy();
                    if (!p.waitFor(1, java.util.concurrent.TimeUnit.SECONDS)) p.destroyForcibly();
                } catch (Throwable ignored) {
                }
            }, "xiaolizi-replay-close");
            waiter.setDaemon(true);
            waiter.start();
        }
        if (mc != null && mc.player != null) {
            mc.player.sendSystemMessage(Component.literal(
                    "§a■ 录像已保存 §7" + (folder == null ? "" : folder.getFileName())));
        }
    }

    /** 客户端每 tick 调一次：20Hz 写路径点，不碰渲染线程以外的东西。 */
    public static void tick(Minecraft mc) {
        if (!recording) return;
        if (mc == null || mc.player == null || mc.level == null) {
            stop(mc);
            return;
        }
        BufferedWriter w = pathWriter;
        if (w == null) return;
        try {
            long t = Math.max(0, (System.nanoTime() - startNanos) / 1_000_000L);
            double x = mc.player.getX();
            double y = mc.player.getY();
            double z = mc.player.getZ();
            float yaw = mc.player.getYRot();
            float pitch = mc.player.getXRot();
            String dim = mc.level.dimension().identifier().toString();
            if (samples > 0) {
                Point last = lastPoint;
                if (last != null) distance += Math.sqrt(sq(x - last.x) + sq(y - last.y) + sq(z - last.z));
            }
            String line = String.format(Locale.ROOT,
                    "{\"t\":%d,\"x\":%.3f,\"y\":%.3f,\"z\":%.3f,\"yaw\":%.2f,\"pitch\":%.2f,\"dim\":\"%s\"}",
                    t, x, y, z, yaw, pitch, jsonEscape(dim));
            w.write(line);
            w.newLine();
            samples++;
            lastPoint = new Point(t, x, y, z, yaw, pitch, dim);
            dimension = dim;
            if (samples % 20 == 0) w.flush();
        } catch (Throwable t) {
            lastError = "路径写入中断：" + shortMsg(t);
            stop(mc);
        }
    }

    private static volatile Point lastPoint;

    private static void writeMeta(long durationMs) {
        Path dir = folder;
        if (dir == null) return;
        try {
            JsonObject o = new JsonObject();
            o.addProperty("name", String.valueOf(dir.getFileName()));
            o.addProperty("started", startedMs);
            o.addProperty("ended", System.currentTimeMillis());
            o.addProperty("startedText", startedText.isBlank()
                    ? LocalDateTime.now().format(READABLE) : startedText);
            o.addProperty("durationMs", durationMs);
            o.addProperty("points", samples);
            o.addProperty("dimension", dimension);
            o.addProperty("width", videoW);
            o.addProperty("height", videoH);
            o.addProperty("fps", FPS);
            o.addProperty("distance", Math.round(distance * 10) / 10.0);
            o.addProperty("video", "video.mp4");
            o.addProperty("path", "path.jsonl");
            Files.writeString(dir.resolve("meta.json"),
                    new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(o),
                    StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
        }
    }

    public static String windowTitle(Minecraft mc) {
        try {
            String t = org.lwjgl.sdl.SDLVideo.SDL_GetWindowTitle(mc.getWindow().handle());
            if (t != null && !t.isBlank()) return t;
        } catch (Throwable ignored) {
        }
        return "Minecraft";
    }

    /** 游戏内左上角的小红点：录制中 + 已录时长。 */
    public static void renderHud(net.minecraft.client.gui.GuiGraphicsExtractor g, Minecraft mc) {
        if (!recording) return;
        String text = "● 录制 " + durationText(elapsedMs());
        int tw = mc.font.width(text);
        int pad = 8;
        int w = tw + pad * 2 + 10;
        int x = 8;
        int y = 8;
        Paint.roundRect(g, x, y, w, 19, 6, 0xE60B1113);
        Paint.stroke(g, x, y, w, 19, 6, 0x66E45757);
        g.text(mc.font, text, x + pad + 8, y + 6, 0xFFF2F6F4, false);
        Paint.roundRect(g, x + pad, y + 7, 5, 5, 3, 0xFFE45757);
    }

    public static void openFolder(Recording rec) {        if (rec != null) FileUtil.openInSystem(rec.folder.toFile());
    }

    public static void openVideo(Recording rec) {
        File f = rec == null ? null : rec.video();
        if (f != null && f.isFile()) FileUtil.openInSystem(f);
    }

    public static boolean delete(Recording rec) {
        if (rec == null) return false;
        if (recording && folder != null && folder.equals(rec.folder)) stop(Minecraft.getInstance());
        try {
            List<Path> paths;
            try (var stream = Files.walk(rec.folder)) {
                paths = stream.sorted(Comparator.reverseOrder()).toList();
            }
            for (Path p : paths) Files.deleteIfExists(p);
            return true;
        } catch (Throwable t) {
            lastError = "删除失败：" + shortMsg(t);
            return false;
        }
    }

    /** 扫描所有录制目录，按开始时间倒序。 */
    public static List<Recording> list() {
        List<Recording> out = new ArrayList<>();
        Path dir = root();
        if (!Files.isDirectory(dir)) return out;
        try (var stream = Files.list(dir)) {
            for (Path p : stream.filter(Files::isDirectory).toList()) {
                Recording r = Recording.read(p);
                if (r != null) out.add(r);
            }
        } catch (Throwable ignored) {
        }
        out.sort(Comparator.comparingLong((Recording r) -> r.started).reversed());
        return out;
    }

    /** 单独读一个目录，给当前录制中的目录用。 */
    public static Recording current() {
        Path f = folder;
        return f == null ? null : Recording.read(f);
    }

    private static void cleanupProcess() {
        Process p = process;
        process = null;
        if (p != null) {
            try { p.destroyForcibly(); } catch (Throwable ignored) {
            }
        }
        BufferedWriter w = pathWriter;
        pathWriter = null;
        if (w != null) {
            try { w.close(); } catch (Throwable ignored) {
            }
        }
    }

    private static double sq(double v) {
        return v * v;
    }

    private static String jsonEscape(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String tailLog(Path log) {
        try {
            List<String> lines = Files.readAllLines(log, StandardCharsets.UTF_8);
            if (!lines.isEmpty()) return lines.get(lines.size() - 1);
        } catch (Throwable ignored) {
        }
        return "未知错误";
    }

    private static String shortMsg(Throwable t) {
        String m = t.getMessage();
        return m == null || m.isBlank() ? t.getClass().getSimpleName() : m;
    }

    /** 录制目录与元数据。 */
    public static final class Recording {
        public final Path folder;
        public final String name;
        public final long started;
        public final long durationMs;
        public final int points;
        public final long bytes;
        public final String dimension;
        public final double distance;

        private Recording(Path folder, String name, long started, long durationMs, int points,
                         long bytes, String dimension, double distance) {
            this.folder = folder;
            this.name = name;
            this.started = started;
            this.durationMs = durationMs;
            this.points = points;
            this.bytes = bytes;
            this.dimension = dimension;
            this.distance = distance;
        }

        public File video() {
            File f = folder.resolve("video.mp4").toFile();
            return f.isFile() ? f : null;
        }

        public boolean hasVideo() {
            return video() != null;
        }

        public String sizeText() {
            if (bytes < 1024) return bytes + " B";
            if (bytes < 1_048_576) return String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0);
            return String.format(Locale.ROOT, "%.1f MB", bytes / 1_048_576.0);
        }

        public String dimText() {
            if (dimension == null || dimension.isBlank()) return "未知维度";
            int colon = dimension.indexOf(':');
            return colon >= 0 ? dimension.substring(colon + 1) : dimension;
        }

        public String startedText() {
            try {
                return LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(started),
                        java.time.ZoneId.systemDefault()).format(READABLE);
            } catch (Throwable ignored) {
                return name;
            }
        }

        public List<Point> points() {
            Path p = folder.resolve("path.jsonl");
            List<Point> out = new ArrayList<>();
            if (!Files.isRegularFile(p)) return out;
            try {
                for (String line : Files.readAllLines(p, StandardCharsets.UTF_8)) {
                    if (line.isBlank()) continue;
                    try {
                        JsonObject o = JsonParser.parseString(line).getAsJsonObject();
                        out.add(new Point(
                                o.get("t").getAsLong(),
                                o.get("x").getAsDouble(),
                                o.get("y").getAsDouble(),
                                o.get("z").getAsDouble(),
                                o.has("yaw") ? o.get("yaw").getAsFloat() : 0f,
                                o.has("pitch") ? o.get("pitch").getAsFloat() : 0f,
                                o.has("dim") ? o.get("dim").getAsString() : dimension));
                    } catch (Throwable ignored) {
                    }
                }
            } catch (Throwable ignored) {
            }
            return out;
        }

        private static Recording read(Path dir) {
            try {
                long started = Files.getLastModifiedTime(dir).toMillis();
                long dur = 0;
                int pts = 0;
                String dim = "";
                double dist = 0;
                JsonObject meta = null;
                Path m = dir.resolve("meta.json");
                if (Files.isRegularFile(m)) {
                    try {
                        meta = JsonParser.parseString(Files.readString(m, StandardCharsets.UTF_8)).getAsJsonObject();
                    } catch (Throwable ignored) {
                    }
                }
                if (meta != null) {
                    if (meta.has("started")) started = meta.get("started").getAsLong();
                    if (meta.has("durationMs")) dur = meta.get("durationMs").getAsLong();
                    if (meta.has("points")) pts = meta.get("points").getAsInt();
                    if (meta.has("dimension")) dim = meta.get("dimension").getAsString();
                    if (meta.has("distance")) dist = meta.get("distance").getAsDouble();
                }
                long bytes = 0;
                File video = dir.resolve("video.mp4").toFile();
                if (video.isFile()) bytes += video.length();
                if (meta == null) {
                    long newest = started;
                    try (var s = Files.list(dir)) {
                        for (Path p : s.toList()) newest = Math.max(newest, Files.getLastModifiedTime(p).toMillis());
                    }
                    dur = Math.max(0, newest - started);
                }
                return new Recording(dir, dir.getFileName().toString(), started, dur, pts, bytes, dim, dist);
            } catch (Throwable ignored) {
                return null;
            }
        }
    }

    /** 一个路径采样点。t 是相对开始录制的毫秒。 */
    public static final class Point {
        public final long t;
        public final double x;
        public final double y;
        public final double z;
        public final float yaw;
        public final float pitch;
        public final String dim;

        public Point(long t, double x, double y, double z, float yaw, float pitch, String dim) {
            this.t = t;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.pitch = pitch;
            this.dim = dim;
        }
    }
}
