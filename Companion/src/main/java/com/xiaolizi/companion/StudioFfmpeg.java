package com.xiaolizi.companion;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * 游戏内剪辑室的 ffmpeg 桥。
 *
 * <p>用户在导出面板里选一个文件夹，程序会在里面找 ffmpeg.exe，
 * 找不到就递归找。之后用它做三件 JCodec 做不到的事：
 * 把 WAV 混进 MP4 的 AAC 音轨、把 WebM/AV1 等转成可剪辑的 H.264 代理、
 * 从视频里抽出原始音轨。</p>
 */
public final class StudioFfmpeg {

    private static final Object LOCK = new Object();
    private static final Map<String, Boolean> AUDIO_CACHE = new ConcurrentHashMap<>();
    private static volatile File exe;
    private static volatile String version = "";
    private static volatile String error = "";

    private StudioFfmpeg() {
    }

    public static void load() {
        try {
            Path cfg = configFile();
            if (Files.isRegularFile(cfg)) {
                String s = Files.readString(cfg, StandardCharsets.UTF_8).trim();
                if (!s.isEmpty()) locate(Path.of(s), false);
            }
        } catch (Throwable t) {
            error = shortMsg(t);
        }
        if (exe == null) autoLocate();
    }

    public static File exe() {
        File f = exe;
        if (f != null && f.isFile()) return f;
        return null;
    }

    public static boolean ready() {
        return exe() != null;
    }

    public static String version() {
        return version;
    }

    public static String error() {
        return error;
    }

    public static String statusText() {
        if (ready()) return "FFmpeg " + (version.isBlank() ? "已连接" : version);
        return "FFmpeg 未连接";
    }

    public static String folderText() {
        File f = exe();
        return f == null ? "未选择 ffmpeg 文件夹" : f.getParentFile().getAbsolutePath();
    }

    /** 选一个目录（或直接选 ffmpeg.exe），找到可执行文件后写入配置。 */
    public static boolean setDir(File selected) {
        boolean ok = locate(selected == null ? null : selected.toPath(), true);
        if (ok) saveConfig();
        return ok;
    }

    /** 用户没选过时，自动找游戏目录和 PATH 里的 ffmpeg。 */
    public static void autoLocate() {
        List<Path> guesses = new ArrayList<>();
        try {
            guesses.add(StudioProject.root().resolve("ffmpeg"));
            guesses.add(StudioProject.root().resolve("ffmpeg").resolve("bin"));
            guesses.add(StudioProject.root().getParent().getParent().resolve("ffmpeg"));
        } catch (Throwable ignored) {
        }
        String pathEnv = System.getenv("PATH");
        if (pathEnv != null) {
            for (String s : pathEnv.split(File.pathSeparator)) {
                if (!s.isBlank()) guesses.add(Path.of(s));
            }
        }
        for (Path p : guesses) {
            if (locate(p, false, false)) return;
        }
    }

    private static boolean locate(Path p, boolean save) {
        return locate(p, save, true);
    }

    private static boolean locate(Path p, boolean save, boolean deep) {
        if (p == null) return false;
        File found = null;
        try {
            if (Files.isRegularFile(p) && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".exe")) {
                found = p.toFile();
            } else if (Files.isDirectory(p)) {
                Path direct = p.resolve("ffmpeg.exe");
                Path bin = p.resolve("bin").resolve("ffmpeg.exe");
                if (Files.isRegularFile(direct)) found = direct.toFile();
                else if (Files.isRegularFile(bin)) found = bin.toFile();
                else if (deep) found = findRecursive(p, 4);
            }
        } catch (Throwable t) {
            error = shortMsg(t);
        }
        if (found == null) {
            if (save) error = "这个文件夹里没有 ffmpeg.exe";
            return false;
        }
        String ver = probeVersion(found);
        if (ver == null) {
            if (save) error = "ffmpeg.exe 无法运行";
            return false;
        }
        synchronized (LOCK) {
            exe = found;
            version = ver;
            error = "";
        }
        AUDIO_CACHE.clear();
        return true;
    }

    private static File findRecursive(Path dir, int depth) {
        if (depth <= 0) return null;
        List<Path> entries = new ArrayList<>();
        try (var stream = Files.newDirectoryStream(dir)) {
            stream.forEach(entries::add);
        } catch (Throwable ignored) {
            return null;
        }
        for (Path p : entries) {
            String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
            if (Files.isRegularFile(p) && (n.equals("ffmpeg.exe") || n.startsWith("ffmpeg-win-"))) {
                return p.toFile();
            }
        }
        for (Path p : entries) {
            if (Files.isDirectory(p) && !Files.isSymbolicLink(p)) {
                File f = findRecursive(p, depth - 1);
                if (f != null) return f;
            }
        }
        return null;
    }

    private static String probeVersion(File f) {
        try {
            Result r = run(List.of(f.getAbsolutePath(), "-hide_banner", "-version"), 12);
            if (r.code != 0) return null;
            String first = r.text.lines().findFirst().orElse("");
            if (!first.toLowerCase(Locale.ROOT).contains("ffmpeg version")) return null;
            String[] parts = first.split("\\s+");
            for (int i = 0; i < parts.length; i++) {
                if (parts[i].equals("version") && i + 1 < parts.length) {
                    String v = parts[i + 1];
                    int dash = v.indexOf('-');
                    return dash > 0 ? v.substring(0, dash) : v;
                }
            }
            return "已连接";
        } catch (Throwable t) {
            error = shortMsg(t);
            return null;
        }
    }

    private static Path configFile() {
        return StudioProject.root().resolve("ffmpeg.path");
    }

    private static void saveConfig() {
        try {
            Files.createDirectories(StudioProject.root());
            File f = exe();
            Path p = f == null ? null : f.getParentFile().toPath();
            if (p != null) Files.writeString(configFile(), p.toAbsolutePath().toString(), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            error = shortMsg(t);
        }
    }

    // ---------------------------------------------------------------- 具体任务

    /** 任意格式 → H.264/AAC MP4，用于剪辑和导出。 */
    public static File makeProxy(Path src, Path dst, int maxWidth, boolean keepAudio) throws Exception {
        requireReady();
        List<String> a = base();
        a.add("-y");
        a.add("-i");
        a.add(src.toAbsolutePath().toString());
        a.add("-map");
        a.add("0:v:0");
        if (keepAudio) {
            a.add("-map");
            a.add("0:a:0?");
        }
        String w = "min(" + Math.max(320, maxWidth) + ",iw)";
        a.add("-vf");
        a.add("scale=w='" + w + "':h=-2:flags=lanczos");
        a.add("-c:v");
        a.add("libx264");
        a.add("-preset");
        a.add("veryfast");
        a.add("-crf");
        a.add("20");
        a.add("-pix_fmt");
        a.add("yuv420p");
        if (keepAudio) {
            a.add("-c:a");
            a.add("aac");
            a.add("-b:a");
            a.add("160k");
        } else {
            a.add("-an");
        }
        a.add("-movflags");
        a.add("+faststart");
        a.add(dst.toAbsolutePath().toString());
        Result r = run(a, 30 * 60);
        if (r.code != 0 || !Files.isRegularFile(dst)) throw new IllegalException("转码失败：" + tail(r.text));
        return dst.toFile();
    }

    /** 从视频的某个时间段抽 44.1kHz 双声道 PCM WAV。 */
    public static File extractAudio(Path src, double startSec, double durationSec, Path dst) throws Exception {
        return extractAudio(src, startSec, durationSec, dst, 1.0);
    }

    /** 抽音轨，并按播放速度做 atempo；durationSec 是源时间轴上的长度。 */
    public static File extractAudio(Path src, double startSec, double durationSec, Path dst, double speed) throws Exception {
        requireReady();
        List<String> a = base();
        a.add("-y");
        a.add("-i");
        a.add(src.toAbsolutePath().toString());
        if (startSec > 0.001) {
            a.add("-ss");
            a.add(fmt(startSec));
        }
        if (durationSec > 0.001) {
            a.add("-t");
            a.add(fmt(durationSec));
        }
        a.add("-vn");
        List<String> tempos = atempo(speed);
        if (!tempos.isEmpty()) {
            a.add("-af");
            a.add(String.join(",", tempos));
        }
        a.add("-ac");
        a.add("2");
        a.add("-ar");
        a.add("44100");
        a.add("-c:a");
        a.add("pcm_s16le");
        a.add(dst.toAbsolutePath().toString());
        Result r = run(a, 10 * 60);
        if (r.code != 0 || !Files.isRegularFile(dst)) throw new IllegalException("抽取音轨失败：" + tail(r.text));
        return dst.toFile();
    }

    private static List<String> atempo(double speed) {
        List<String> out = new ArrayList<>();
        double s = speed;
        if (!(s > 0.001) || Math.abs(s - 1.0) < 0.01) return out;
        while (s < 0.5) {
            out.add("atempo=0.5");
            s *= 2;
        }
        while (s > 2.0) {
            out.add("atempo=2.0");
            s /= 2;
        }
        if (Math.abs(s - 1.0) >= 0.01) out.add("atempo=" + fmt(s));
        return out;
    }

    /** 任意音频 → 44.1kHz 双声道 WAV，避开 Java Sound 不支持 MP3/OGG 的情况。 */
    public static File toWav(Path src, Path dst) throws Exception {
        requireReady();
        List<String> a = base();
        a.add("-y");
        a.add("-i");
        a.add(src.toAbsolutePath().toString());
        a.add("-vn");
        a.add("-ac");
        a.add("2");
        a.add("-ar");
        a.add("44100");
        a.add("-c:a");
        a.add("pcm_s16le");
        a.add(dst.toAbsolutePath().toString());
        Result r = run(a, 10 * 60);
        if (r.code != 0 || !Files.isRegularFile(dst)) throw new IllegalException("音频转换失败：" + tail(r.text));
        return dst.toFile();
    }

    /** 把 WAV 合进 MP4；视频流直接复制，不重新编码。 */
    public static void mux(File video, File wav, File out) throws Exception {
        requireReady();
        List<String> a = base();
        a.add("-y");
        a.add("-i");
        a.add(video.getAbsolutePath());
        a.add("-i");
        a.add(wav.getAbsolutePath());
        a.add("-map");
        a.add("0:v:0");
        a.add("-map");
        a.add("1:a:0");
        a.add("-c:v");
        a.add("copy");
        a.add("-c:a");
        a.add("aac");
        a.add("-b:a");
        a.add("192k");
        a.add("-shortest");
        a.add("-movflags");
        a.add("+faststart");
        a.add(out.getAbsolutePath());
        Result r = run(a, 30 * 60);
        if (r.code != 0 || !Files.isRegularFile(out.toPath())) throw new IllegalException("音轨合成失败：" + tail(r.text));
    }

    /** 视频里到底有没有音轨。ffmpeg 只做 stream copy 到 null，不解码，很快。 */
    public static boolean hasAudioStream(Path file) {
        if (!ready()) return false;
        try {
            String key;
            try {
                key = file.toAbsolutePath() + ":" + Files.size(file) + ":" + Files.getLastModifiedTime(file).toMillis();
            } catch (Throwable t) {
                key = file.toAbsolutePath().toString();
            }
            Boolean hit = AUDIO_CACHE.get(key);
            if (hit != null) return hit;
            List<String> a = base();
            a.add("-loglevel");
            a.add("error");
            a.add("-i");
            a.add(file.toAbsolutePath().toString());
            a.add("-map");
            a.add("0:a:0");
            a.add("-c");
            a.add("copy");
            a.add("-f");
            a.add("null");
            a.add("-");
            Result r = run(a, 90);
            boolean has = r.code == 0;
            AUDIO_CACHE.put(key, has);
            return has;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 读取视频时长/尺寸，给代理导入兜底。 */
    public static double[] probe(Path file) {
        double[] out = new double[]{0, 0, 0};
        if (!ready()) return out;
        try {
            List<String> a = base();
            a.add("-i");
            a.add(file.toAbsolutePath().toString());
            Result r = run(a, 60);
            String text = r.text;
            java.util.regex.Matcher d = java.util.regex.Pattern
                    .compile("Duration: (\\d+):(\\d+):(\\d+(?:\\.\\d+)?)").matcher(text);
            if (d.find()) {
                out[0] = Integer.parseInt(d.group(1)) * 3600.0
                        + Integer.parseInt(d.group(2)) * 60.0
                        + Double.parseDouble(d.group(3));
            }
            java.util.regex.Matcher v = java.util.regex.Pattern
                    .compile("Video:[^\\n]*? (\\d{2,5})x(\\d{2,5})[ ,]").matcher(text);
            if (v.find()) {
                out[1] = Integer.parseInt(v.group(1));
                out[2] = Integer.parseInt(v.group(2));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    // ---------------------------------------------------------------- 进程

    private static List<String> base() {
        List<String> a = new ArrayList<>();
        a.add(exe().getAbsolutePath());
        a.add("-hide_banner");
        a.add("-nostdin");
        a.add("-loglevel");
        a.add("warning");
        return a;
    }

    private static void requireReady() throws Exception {
        if (!ready()) throw new IllegalException("还没选择 ffmpeg 文件夹");
    }

    private static Result run(List<String> cmd, int timeoutSec) throws Exception {
        Path log = Files.createTempFile("xl-ffmpeg-", ".log");
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            pb.redirectOutput(log.toFile());
            Process p = pb.start();
            boolean done = p.waitFor(timeoutSec, TimeUnit.SECONDS);
            if (!done) {
                p.destroyForcibly();
                p.waitFor(5, TimeUnit.SECONDS);
                return new Result(-1, "ffmpeg 超时");
            }
            String text = "";
            try {
                text = Files.readString(log, StandardCharsets.UTF_8);
            } catch (Throwable ignored) {
            }
            return new Result(p.exitValue(), text);
        } finally {
            try {
                Files.deleteIfExists(log);
            } catch (Throwable ignored) {
            }
        }
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.3f", v);
    }

    private static String tail(String s) {
        if (s == null) return "";
        String t = s.trim();
        if (t.length() > 500) t = t.substring(t.length() - 500);
        return t.isEmpty() ? "未知错误" : t;
    }

    private static String shortMsg(Throwable t) {
        String m = t.getMessage();
        return m == null || m.isBlank() ? t.getClass().getSimpleName() : m;
    }

    private record Result(int code, String text) {
    }

    /** 带中文消息的异常，便于直接显示在导出提示里。 */
    public static final class IllegalException extends Exception {
        public IllegalException(String message) {
            super(message);
        }
    }
}
