package com.xiaolizi.companion;

import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.Decoder;
import javazoom.jl.decoder.Header;
import javazoom.jl.decoder.SampleBuffer;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 本地音乐播放器：读 {@code <游戏目录>/xiaolizi/music} 里的 mp3（自带同名 .lrc 就同步歌词）。
 *
 * <p>JLayer 解 mp3 成 PCM，再喂给 JavaSound 的 SourceDataLine——不依赖系统解码器，
 * 离线也能放。解码在后台线程，暂停就是不往声卡写，界面线程永远不碰音频。</p>
 */
public final class MusicPlayer {

    private static final org.slf4j.Logger LOG = com.mojang.logging.LogUtils.getLogger();

    /** 一行歌词。 */
    public record Lyric(double time, String text) {
    }

    /**
     * 一首歌：要么是本地文件（file 非空），要么是一条网络流（url 非空）。
     *
     * <p>在线曲目没有文件长度可以估时长，所以多带一个 {@code seconds}（接口给的毫秒换算来的），
     * 进度条、快进、记忆点都靠它；本地曲目照旧按文件大小算。</p>
     */
    public record Track(File file, String url, String title, String artist, List<Lyric> lyrics, double seconds,
                        long sid, String referer) {

        /** 本地文件的老写法。 */
        public Track(File file, String title, String artist, List<Lyric> lyrics) {
            this(file, null, title, artist, lyrics, 0, 0, null);
        }

        /** 在线曲目只给网址、不知道平台 id 时用这条。 */
        public Track(File file, String url, String title, String artist, List<Lyric> lyrics, double seconds) {
            this(file, url, title, artist, lyrics, seconds, 0, null);
        }

        /** 老调用：不带来源 Referer，播放时默认按网易云处理。 */
        public Track(File file, String url, String title, String artist, List<Lyric> lyrics, double seconds, long sid) {
            this(file, url, title, artist, lyrics, seconds, sid, null);
        }

        public boolean online() {
            return url != null && !url.isEmpty();
        }

        /** 报错、彩蛋匹配用的"文件名"：本地就是文件名，在线的给个占位。 */
        public String fileName() {
            if (file != null) return file.getName();
            return "online.mp3";
        }
    }

    private static final List<Track> TRACKS = new ArrayList<>();
    private static int index = -1;

    private static volatile boolean stop;
    private static volatile boolean paused;
    private static volatile boolean playing;
    private static volatile long playedFrames;
    private static volatile long totalFrames;
    private static volatile int freq = 44100;
    private static volatile int channels = 2;
    private static volatile String state = "未播放";

    /** 长按快进：解码线程看到这个目标帧数就一直丢帧，丢到位再继续出声（不重开文件、不卡壳）。 */
    private static volatile long seekToFrame = -1;
    /** 快进/快退时播放条上临时显示的一行提示。 */
    private static volatile String hint = "";
    private static volatile long hintUntil;

    private static double smoothPos;
    private static long smoothStamp;
    private static int smoothTrack = -1;
    /** 一首放完了：置位后由界面线程接下一首（后台线程不能自己 join 自己）。 */
    private static volatile boolean advancePending;
    private static SourceDataLine line;
    /** 声卡输出线自己已经播掉的帧数，加上这个偏移才是曲目里的位置（跳帧时补）。 */
    private static volatile long lineOffset;
    private static Thread worker;
    /** 记记忆点的节拍（20 tick = 1 秒，100 tick 写一次）。 */
    private static int resumeTicks;

    /** 渐隐系数：0 = 全静音、1 = 正常音量；只用来做"让位给原版 Alpha（credits）"的淡出。 */
    private static volatile float fadeMul = 1f;
    private static volatile float fadeTarget = 1f;
    private static volatile float fadeSeconds = 1.2f;
    private static volatile boolean pauseWhenSilent;
    private static volatile boolean userPausePending;
    private static volatile String pauseState = "暂停";
    private static final float TOGGLE_FADE_SECONDS = 0.6f;
    private static long fadeStamp = System.currentTimeMillis();

    /** 下一次真开声时淡入几秒（进游戏 / 进世界调），过期就不认了。 */
    private static volatile float fadeInPending;
    private static volatile long fadeInDeadline;

    private MusicPlayer() {
    }

    // ------------------------------------------------------------ 曲库

    public static void reload() {
        TRACKS.clear();
        index = -1;
        MusicCovers.clear();
        migrateDefaultFolder();
        File dir = folder();
        try {
            java.nio.file.Files.createDirectories(dir.toPath());
        } catch (java.io.IOException e) {
            state = "无法创建音乐目录：" + e.getMessage();
            LOG.warn("[xl-music] 无法创建音乐目录 {}", dir.getAbsolutePath(), e);
            return;
        }
        if (!dir.isDirectory()) {
            state = "音乐路径不是文件夹";
            return;
        }
        List<File> files = new ArrayList<>();
        collect(dir, files, 0, deepScan());
        // 从旧默认目录升级过来时，新目录还是空的就继续读 .minecraft/music，曲子不丢；
        // 新目录一旦有歌就只认新目录，避免两份目录混在一起。
        if (files.isEmpty()) {
            File gameDir = net.minecraft.client.Minecraft.getInstance().gameDirectory;
            File defaultNew = new File(gameDir, "xiaolizi/music");
            File legacy = new File(gameDir, "music");
            if (defaultNew.getAbsoluteFile().equals(dir.getAbsoluteFile())
                    && legacy.isDirectory() && !legacy.getAbsoluteFile().equals(dir.getAbsoluteFile())) {
                collect(legacy, files, 0, deepScan());
            }
        }
        files.sort(Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        for (File f : files) {
            TRACKS.add(load(f));
        }
        MusicCovers.prefetch(TRACKS);
        // 本地没有同名 .lrc 时按歌名联网找，但只接受标题逐词一致的结果
        MusicLyrics.prefetch(TRACKS);
        state = TRACKS.isEmpty() ? "音乐目录中没有 mp3 文件" : "曲库 " + TRACKS.size() + " 首";
    }

    /** 要不要连子文件夹一起收：默认只收这一层，设置里可以打开。 */
    public static boolean deepScan() {
        try {
            return CompanionClientConfig.MUSIC_DEEP.get();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void collect(File dir, List<File> out, int depth, boolean deep) {
        if (depth > (deep ? 3 : 0)) return;
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.isDirectory()) {
                if (deep) collect(f, out, depth + 1, true);
            } else if (f.getName().toLowerCase().endsWith(".mp3")) {
                out.add(f);
            }
        }
    }

    /** 音乐目录：配置里写相对名就挂在游戏目录下，写绝对路径就照用。 */
    public static File folder() {
        String sub = "xiaolizi/music";
        try {
            String v = CompanionClientConfig.MUSIC_FOLDER.get();
            if (v != null && !v.isBlank()) sub = v.trim();
        } catch (Throwable ignored) {
        }
        if ("music".equalsIgnoreCase(sub) || "Music".equalsIgnoreCase(sub)) sub = "xiaolizi/music";
        File f = new File(sub);
        boolean abs = f.isAbsolute() || sub.matches("^[A-Za-z]:[\\\\/].*") || sub.startsWith("\\\\");
        return abs ? f : new File(net.minecraft.client.Minecraft.getInstance().gameDirectory, sub);
    }

    /** 旧默认值 music 一次性搬到 xiaolizi/music；玩家自己选的绝对路径不动。 */
    private static void migrateDefaultFolder() {
        try {
            String v = CompanionClientConfig.MUSIC_FOLDER.get();
            if ("music".equalsIgnoreCase(v) || "Music".equalsIgnoreCase(v)) {
                CompanionClientConfig.MUSIC_FOLDER.set("xiaolizi/music");
                CompanionClientConfig.SPEC.save();
                LOG.info("[xl-music] 默认音乐目录迁移到 {}", folder().getAbsolutePath());
            }
        } catch (Throwable ignored) {
        }
    }

    /** 换音乐目录：存绝对路径，然后立刻重扫曲库。 */
    public static boolean setFolder(File dir) {
        if (dir == null) return false;
        try {
            if (!dir.isDirectory()) return false;
            CompanionClientConfig.MUSIC_FOLDER.set(dir.getCanonicalPath());
            CompanionClientConfig.SPEC.save();
            reload();
            try {
                MusicSync.push();
            } catch (Throwable ignored) {
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Track load(File f) {
        String title = f.getName().replaceAll("(?i)\\.mp3$", "");
        String artist = "";
        List<Lyric> lyrics = new ArrayList<>();
        File lrc = new File(f.getParentFile(), title + ".lrc");
        if (lrc.isFile()) {
            try {
                List<String> lines = Files.readAllLines(lrc.toPath(), StandardCharsets.UTF_8);
                for (String raw : lines) {
                    String s = raw.trim();
                    if (s.isEmpty()) continue;
                    if (s.startsWith("[ti:")) {
                        title = cut(s, "[ti:");
                        continue;
                    }
                    if (s.startsWith("[ar:")) {
                        artist = cut(s, "[ar:");
                        continue;
                    }
                    // [mm:ss.xx] 或 [mm:ss.xxx]
                    int close = s.indexOf(']');
                    if (close <= 1 || !s.startsWith("[")) continue;
                    String stamp = s.substring(1, close);
                    int colon = stamp.indexOf(':');
                    if (colon <= 0) continue;
                    try {
                        int mm = Integer.parseInt(stamp.substring(0, colon).trim());
                        double ss = Double.parseDouble(stamp.substring(colon + 1).trim());
                        String text = s.substring(close + 1).trim();
                        if (!text.isEmpty()) lyrics.add(new Lyric(mm * 60 + ss, text));
                    } catch (Throwable ignored) {
                    }
                }
                lyrics.sort(Comparator.comparingDouble(Lyric::time));
            } catch (Throwable ignored) {
            }
        }
        return new Track(f, title, artist, lyrics);
    }

    private static String cut(String s, String prefix) {
        int end = s.indexOf(']', prefix.length());
        return end > prefix.length() ? s.substring(prefix.length(), end).trim() : "";
    }

    public static boolean enabled() {
        try {
            return CompanionClientConfig.MUSIC.get();
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static float volume() {
        try {
            return Math.max(0, Math.min(100, CompanionClientConfig.MUSIC_VOLUME.get())) / 100f;
        } catch (Throwable ignored) {
            return 0.7f;
        }
    }

    // ------------------------------------------------------------ 渐隐（让位给原版 Alpha）

    /**
     * 原版要放《Alpha（credits）》时调用：本地音乐先把音量降到 0（默认 1.2 秒），
     * 降到底自动暂停，把舞台让给原版；离开制作人员名单再调一次 {@code false} 把音量还回来。
     */
    public static void holdForCredits(boolean hold) {
        fadeStamp = System.currentTimeMillis();
        if (hold) {
            fadeTarget = 0f;
            fadeSeconds = 1.2f;
            pauseWhenSilent = true;
            userPausePending = false;
            pauseState = "暂停，让位给《Alpha（credits）》";
        } else {
            fadeTarget = 1f;
            pauseWhenSilent = false;
            if (fadeMul <= 0.001f) fadeMul = 1f;
        }
    }

    /**
     * 进游戏 / 进世界时调：下一次真正开声从 0 慢慢升到满音量（默认几秒）。
     * 进世界用默认的 10 秒有效期；进游戏（开启动画那几十秒）用 {@code ttlMs = 0} 不过期。
     */
    public static void requestFadeIn(float seconds) {
        requestFadeIn(seconds, 10000L);
    }

    public static void requestFadeIn(float seconds, long ttlMs) {
        if (seconds <= 0f) return;
        fadeInPending = seconds;
        fadeInDeadline = ttlMs > 0 ? System.currentTimeMillis() + ttlMs : 0L;
    }

    /**
     * 退出游戏时调：界面线程这时已经不 tick 了，只能自己在这里把音量真压到 0 再关线。
     * 会阻塞 millis 毫秒（退出过程本来就有一小段黑屏）。
     */
    public static void fadeOutAndStop(long millis) {
        try {
            long ms = Math.max(120L, millis);
            float from = fadeMul;
            long t0 = System.currentTimeMillis();
            while (true) {
                long el = System.currentTimeMillis() - t0;
                if (el >= ms) break;
                fadeMul = Math.max(0f, from * (1f - (float) el / (float) ms));
                try {
                    Thread.sleep(20);
                } catch (InterruptedException ignored) {
                    break;
                }
            }
            fadeMul = 0f;
            LOG.info("[xl-music] 退出游戏：音乐淡出 " + ms + "ms 后停止");
        } catch (Throwable ignored) {
        }
        shutdown();
    }

    /** 每 tick 推一次渐隐系数（只在客户端线程调）。 */    public static void tickFade() {
        long now = System.currentTimeMillis();
        float dt = Math.max(0f, (now - fadeStamp) / 1000f);
        fadeStamp = now;
        float cur = fadeMul;
        if (Math.abs(cur - fadeTarget) > 0.0005f) {
            float step = dt / Math.max(0.05f, fadeSeconds);
            cur += Math.signum(fadeTarget - cur) * step;
            cur = Math.max(0f, Math.min(1f, cur));
            fadeMul = cur;
        } else if (cur != fadeTarget) {
            fadeMul = fadeTarget;
            cur = fadeTarget;
        }
        if (pauseWhenSilent && cur <= 0.001f) {
            fadeMul = 0f;
            pauseWhenSilent = false;
            userPausePending = false;
            if (playing && !paused) {
                paused = true;
                state = pauseState;
            }
        }
    }

    // ------------------------------------------------------------ 控制

    public static void toggle() {
        if (TRACKS.isEmpty()) reload();
        if (TRACKS.isEmpty()) return;
        if (playing) {
            if (paused || userPausePending) {
                // 淡入：先把系数归零，再唤醒音频线程，让第一帧从静音开始爬升
                fadeMul = 0f;
                fadeTarget = 1f;
                fadeSeconds = TOGGLE_FADE_SECONDS;
                fadeStamp = System.currentTimeMillis();
                pauseWhenSilent = false;
                userPausePending = false;
                paused = false;
                state = "播放中";
            } else {
                // 淡出：音频线程继续出帧，音量降到 0 后再真正暂停
                fadeTarget = 0f;
                fadeSeconds = TOGGLE_FADE_SECONDS;
                fadeStamp = System.currentTimeMillis();
                pauseState = "暂停";
                pauseWhenSilent = true;
                userPausePending = true;
                state = "正在淡出…";
            }
            return;
        }
        start((index + 1) % TRACKS.size());
    }

    public static void next() {
        if (TRACKS.isEmpty()) reload();
        if (TRACKS.isEmpty()) return;
        start((index + 1) % TRACKS.size());
    }

    public static void previous() {
        if (TRACKS.isEmpty()) return;
        start((index <= 0 ? TRACKS.size() : index) - 1);
    }

    public static int count() {
        return TRACKS.size();
    }

    public static int index() {
        return index;
    }

    /** 直接跳到第 i 首（0 起，越界自动绕回），给小键盘点歌和列表点选用。 */
    public static void playAt(int i) {
        if (TRACKS.isEmpty()) reload();
        if (TRACKS.isEmpty()) return;
        start(Math.floorMod(i, TRACKS.size()));
    }

    /** 播放指定的那个 mp3 文件（文件管理器里点一行就用这个）。找不到就返回 false。 */
    public static boolean playFile(java.io.File f) {
        if (f == null) return false;
        reload();
        java.io.File want = f.getAbsoluteFile();
        for (int i = 0; i < TRACKS.size(); i++) {
            if (want.equals(TRACKS.get(i).file())) {
                start(i);
                return true;
            }
        }
        return false;
    }

    /**
     * 直接播一个 mp3，不管它在不在音乐目录里（系统选文件框选来的就是这么放的）。
     * 不在曲库里就临时塞一首进去，下次 reload 自然清掉。
     */
    public static boolean playExternal(java.io.File f) {
        if (f == null || !f.isFile()) return false;
        if (!f.getName().toLowerCase().endsWith(".mp3")) return false;
        reload();
        java.io.File want = f.getAbsoluteFile();
        for (int i = 0; i < TRACKS.size(); i++) {
            if (want.equals(TRACKS.get(i).file())) {
                start(i);
                return true;
            }
        }
        try {
            TRACKS.add(load(f));
            start(TRACKS.size() - 1);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 播一首在线曲目（在线音乐页点一行就用这个）。
     *
     * <p>不在曲库里就塞在列表末尾；每次进来先 reload，免得在线的越堆越长、把本地曲库挤乱。</p>
     */
    public static boolean playOnline(Track t) {
        // 网易云/歌曲客直链是 online；歌曲客 AAC 走 FFmpeg 转码后是本地缓存文件。
        if (t == null || (!t.online() && t.file() == null)) return false;
        reload();
        TRACKS.add(t);
        LOG.info("[xl-music] 在线排入 {} / {} / {} / 共 {} 首", t.title(), t.artist(),
                t.online() ? t.url() : String.valueOf(t.file()), TRACKS.size());
        start(TRACKS.size() - 1);
        return true;
    }

    public static String titleOf(int i) {
        if (i < 0 || i >= TRACKS.size()) return "";
        try {
            return TRACKS.get(i).title;
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static void start(int i) {
        startAt(i, 0);
    }

    /** 从第 i 首的第 seconds 秒开始（点歌词行直接跳过去）。 */
    public static void seek(double seconds) {
        if (TRACKS.isEmpty()) reload();
        if (TRACKS.isEmpty() || index < 0) return;
        startAt(index, Math.max(0, seconds));
    }

    /** 长按右键：不重开文件，丢掉中间那些帧，声音立刻往前跳。 */
    public static void fastForward(double seconds) {
        try {
            if (!playing || paused || totalFrames <= 0) return;
            long step = Math.round(seconds * Math.max(1, freq));
            seekToFrame = Math.min(totalFrames - 1, playedFrames + step);
            resetSmooth();
            showHint("快进", "⏩");
            LOG.info("[xl-music] 快进 " + String.format("%.1f", seconds) + " 秒 → " + clock(seekToFrame));
        } catch (Throwable ignored) {
        }
    }

    /** 帧数 → m:ss，日志和提示都用。 */
    private static String clock(long frames) {
        double sec = freq <= 0 ? 0 : (double) frames / freq;
        return String.format("%d:%02d", (int) (sec / 60), (int) (sec % 60));
    }

    /** 长按左键：倒回去只能重开这一首到更早的位置。 */
    public static void rewind(double seconds) {
        try {
            if (!playing || paused) return;
            double pos = Math.max(0, currentSeconds() - seconds);
            showHint("快退", "⏪");
            LOG.info("[xl-music] 快退 " + String.format("%.1f", seconds) + " 秒 → " + String.format("%d:%02d", (int) (pos / 60), (int) (pos % 60)));
            seek(pos);
        } catch (Throwable ignored) {
        }
    }

    /** 快进/快退时在播放条上闪一下，免得不知道键有没有生效。 */
    private static void showHint(String word, String mark) {
        try {
            double now = currentSeconds();
            int m = (int) (now / 60);
            int s = (int) (now % 60);
            hint = mark + " " + word + " " + String.format("%d:%02d", m, s);
            hintUntil = System.currentTimeMillis() + 1400;
        } catch (Throwable ignored) {
        }
    }

    private static void startAt(int i, double fromSeconds) {
        if (i < 0 || i >= TRACKS.size()) return;
        stop = true;
        paused = false;
        userPausePending = false;
        pauseWhenSilent = false;
        if (line != null) {
            try {
                line.stop();
                line.close();
            } catch (Throwable ignored) {
            }
            line = null;
        }
        if (worker != null) {
            try {
                worker.join(600);
            } catch (InterruptedException ignored) {
            }
        }
        stop = false;
        index = i;
        playedFrames = 0;
        totalFrames = 0;
        advancePending = false;
        playing = true;
        // 进游戏 / 进世界后的第一声从静音升上来；其它情况照旧满音量开声
        float pending = fadeInPending;
        if (pending > 0f && (fadeInDeadline <= 0L || System.currentTimeMillis() <= fadeInDeadline)
                && fadeTarget >= 0.999f) {
            fadeInPending = 0f;
            fadeStamp = System.currentTimeMillis();
            fadeSeconds = pending;
            fadeTarget = 1f;
            pauseWhenSilent = false;
            fadeMul = 0f;
            LOG.info("[xl-music] 淡入 " + String.format("%.1f", pending) + " 秒");
        } else if (fadeTarget >= 0.999f) {
            fadeMul = 1f;
        } else {
            fadeTarget = 1f;
            fadeMul = 1f;
        }
        resetSmooth();
        Track t = TRACKS.get(i);
        LOG.info("[xl-music] 开播 [{}] {} / {}", i, t.title(), t.online() ? "在线" : t.file());
        state = "播放中";
        try {
            EasterEggs.onTrack(t.title, t.fileName());
        } catch (Throwable ignored) {
        }
        worker = new Thread(() -> run(t, fromSeconds), "xl-music");
        worker.setDaemon(true);
        worker.start();
    }

    public static void shutdown() {
        saveResume();
        stop = true;
        playing = false;
        if (line != null) {
            try {
                line.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 一条待解码的字节流：本地文件或网络流，外加"大概多少字节"（在线可能拿不到）。 */
    private static final class Src implements java.io.Closeable {
        final InputStream in;
        final long bytes;

        Src(InputStream in, long bytes) {
            this.in = in;
            this.bytes = bytes;
        }

        @Override
        public void close() throws java.io.IOException {
            in.close();
        }
    }

    /**
     * 开流：本地直接读文件，在线走 HTTP。在线那一头是 302 到音乐站 CDN，
     * 跟随时要带上 Referer/UA，不然 CDN 可能直接 403。
     */
    private static Src open(Track t) throws java.io.IOException {
        if (t.online()) {
            java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(t.url()).openConnection();
            c.setConnectTimeout(12000);
            c.setReadTimeout(20000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", OnlineMusic.UA);
            c.setRequestProperty("Referer",
                    t.referer() == null || t.referer().isEmpty() ? "https://music.163.com/" : t.referer());
            int code = c.getResponseCode();
            if (code != 200) {
                c.disconnect();
                throw new java.io.IOException("HTTP " + code);
            }
            return new Src(new BufferedInputStream(c.getInputStream(), 1 << 16), c.getContentLengthLong());
        }
        return new Src(new BufferedInputStream(new FileInputStream(t.file)), t.file.length());
    }

    /**
     * 总帧数：在线曲目用接口给的秒数，本地用文件大小估；两样都没有就当未知（进度条停在 0）。
     * 这里的"帧"是 PCM 采样帧，跟 playedFrames 一个口径。
     */
    private static long estimateFrames(Track t, long bytes, int frameBytes, int freq) {
        if (t.seconds() > 0.5) return Math.max(1L, (long) (t.seconds() * Math.max(1, freq)));
        if (bytes > 0) return Math.max(1L, (bytes / Math.max(1, frameBytes)) * 1152L);
        return 1L;
    }

    /** 后台解码：JLayer → PCM → SourceDataLine。{@code from} 是从第几秒起（跳句用）。 */
    private static void run(Track track, double from) {
        long skip = -1;
        long skipTo = -1;   // 长按快进时的目标帧：到了这里才重新出声
        try (Src src = open(track)) {
            InputStream in = src.in;
            Bitstream bs = new Bitstream(in);
            Decoder dec = new Decoder();
            Header first = bs.readFrame();
            if (first == null) {
                LOG.warn("[xl-music] 无法解码该音频 {}", track.title);
                state = "无法解码该音频";
                playing = false;
                return;
            }
            int bitrate = first.bitrate();
            int frameBytes = Math.max(1, first.framesize);
            freq = first.frequency();
            totalFrames = estimateFrames(track, src.bytes, frameBytes, freq);
            bs.closeFrame();

            Header h = first;
            while (h != null) {
                SampleBuffer sb = (SampleBuffer) dec.decodeFrame(h, bs);
                if (sb == null) {
                    bs.closeFrame();
                    h = bs.readFrame();
                    continue;
                }
                if (line == null) {
                    channels = Math.max(1, dec.getOutputChannels());
                    freq = dec.getOutputFrequency();
                    totalFrames = estimateFrames(track, src.bytes, frameBytes, freq);
                    skip = from <= 0.05 ? 0 : (long) (from * freq);
                    AudioFormat fmt = new AudioFormat(freq, 16, channels, true, false);
                    line = AudioSystem.getSourceDataLine(fmt);
                    // 0.6 秒缓冲：网络曲目和机械硬盘读帧偶尔会断一下，太小就会一卡一卡
                    int bufferBytes = Math.max(1 << 16,
                            (int) Math.round(freq * channels * 2 * 0.6));
                    line.open(fmt, bufferBytes);
                    line.start();
                    // 声卡位置从 0 起算，这里记下它对应的曲目位置
                    lineOffset = playedFrames;
                }
                short[] pcm = sb.getBuffer();
                int len = sb.getBufferLength();
                // 长按快进：把声卡里缓着的旧声音倒掉，然后一路丢帧到目标位置
                long jump = seekToFrame;
                if (jump >= 0) {
                    seekToFrame = -1;
                    skipTo = Math.max(0, Math.min(totalFrames - 1, jump));
                    try {
                        if (line != null) line.flush();
                        // 冲掉的旧声音不算“已播出”，把偏移重新对齐到当前位置
                        if (line != null) lineOffset = playedFrames - line.getLongFramePosition();
                    } catch (Throwable ignored) {
                    }
                }
                if (skipTo > 0 && playedFrames + Math.max(1, len / channels) < skipTo) {
                    playedFrames += Math.max(1, len / channels);
                    lineOffset += Math.max(1, len / channels);
                    bs.closeFrame();
                    h = bs.readFrame();
                    continue;
                } else if (skipTo > 0) {
                    skipTo = -1;
                }
                // 跳句：整帧丢掉不写声卡，playedFrames 照常累加，进度条和歌词一起对齐
                if (skip > 0 && playedFrames + Math.max(1, len / channels) < skip) {
                    playedFrames += Math.max(1, len / channels);
                    lineOffset += Math.max(1, len / channels);
                    bs.closeFrame();
                    h = bs.readFrame();
                    continue;
                }
                byte[] bytes = new byte[len * 2];
                for (int i = 0; i < len; i++) {
                    int v = Math.round(pcm[i] * volume() * fadeMul);
                    bytes[2 * i] = (byte) v;
                    bytes[2 * i + 1] = (byte) (v >> 8);
                }
                while (paused && !stop) {
                    Thread.sleep(40);
                }
                if (stop) break;
                line.write(bytes, 0, bytes.length);
                playedFrames += len / channels;
                bs.closeFrame();
                h = bs.readFrame();
            }
            if (!stop) {
                playing = false;
                state = "播放完毕，" + track.title;
                advancePending = true;
            }
        } catch (Throwable ex) {
            LOG.warn("[xl-music] 播放失败 {}: {}", track.title, ex.toString(), ex);
            state = "播放失败：" + ex.getMessage();
            playing = false;
        } finally {
            try {
                if (line != null) line.drain();
            } catch (Throwable ignored) {
            }
        }
    }

    // ------------------------------------------------------------ 查询

    /** 播放模式：list / single / off。 */
    public static String loopMode() {
        try {
            String m = CompanionClientConfig.MUSIC_LOOP.get();
            if (m != null) {
                m = m.trim().toLowerCase();
                if ("single".equals(m) || "off".equals(m) || "list".equals(m)) return m;
            }
        } catch (Throwable ignored) {
        }
        return "list";
    }

    public static void setLoopMode(String mode) {
        try {
            CompanionClientConfig.MUSIC_LOOP.set(mode);
            CompanionClientConfig.SPEC.save();
        } catch (Throwable ignored) {
        }
    }

    public static String loopLabel() {
        return switch (loopMode()) {
            case "single" -> "单曲循环";
            case "off" -> "不循环";
            default -> "列表循环";
        };
    }

    /** 每帧调一次：上一首放完了就按播放模式接下一首。 */
    public static void tick() {
        // 每 5 秒把「放到第几首、第几秒」写进游戏外的记忆点，关掉游戏也不丢
        if (++resumeTicks >= 100) {
            resumeTicks = 0;
            if (playing()) saveResume();
        }
        if (!advancePending) return;
        advancePending = false;
        if (TRACKS.isEmpty()) return;
        switch (loopMode()) {
            case "single" -> startAt(Math.max(0, index), 0);
            case "off" -> {
            }
            default -> startAt((Math.max(0, index) + 1) % TRACKS.size(), 0);
        }
    }

    public static Track current() {
        return index >= 0 && index < TRACKS.size() ? TRACKS.get(index) : null;
    }

    // ------------------------------------------------------------ 记忆点（游戏外 json）

    /** 记忆点文件：放在用户目录下、和游戏目录无关，删整合包也还在。 */
    public static File resumeFile() {
        String home = System.getProperty("user.home", ".");
        File dir = new File(home, "XiaoliziCompanion");
        if (!dir.isDirectory()) dir.mkdirs();
        return new File(dir, "music-resume.json");
    }

    /** 把「放到第几首、第几秒」写进记忆点。 */
    public static void saveResume() {
        try {
            Track t = current();
            if (t == null) return;
            StringBuilder sb = new StringBuilder(256);
            sb.append("{\n");
            sb.append("  \"file\": \"").append(esc(t.file == null ? "" : t.file.getAbsolutePath())).append("\",\n");
            sb.append("  \"url\": \"").append(esc(t.url == null ? "" : t.url)).append("\",\n");
            sb.append("  \"sid\": ").append(t.sid).append(",\n");
            sb.append("  \"title\": \"").append(esc(t.title)).append("\",\n");
            sb.append("  \"index\": ").append(index).append(",\n");
            sb.append("  \"seconds\": ").append(String.format(java.util.Locale.ROOT, "%.1f", currentSeconds())).append(",\n");
            sb.append("  \"total\": ").append(String.format(java.util.Locale.ROOT, "%.1f", totalSeconds())).append(",\n");
            sb.append("  \"loop\": \"").append(loopMode()).append("\",\n");
            sb.append("  \"savedAt\": ").append(System.currentTimeMillis()).append("\n");
            sb.append("}\n");
            Files.writeString(resumeFile().toPath(), sb.toString(), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 照记忆点接着放：优先按上次那首的绝对路径找，路径对不上就按序号，
     * 序号也不行就从第一首开始；上次已经放到尾巴上的，从 0 重来。
     *
     * @return 真的开播了才返回 true
     */
    public static boolean resumeFromSave() {
        if (playing()) return false;
        if (TRACKS.isEmpty()) reload();
        if (TRACKS.isEmpty()) return false;
        String json = null;
        try {
            File f = resumeFile();
            if (f.isFile()) json = Files.readString(f.toPath(), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
        }
        String file = json == null ? null : str(json, "file");
        double secs = json == null ? 0 : num(json, "seconds");
        double total = json == null ? 0 : num(json, "total");
        int hint = json == null ? -1 : (int) num(json, "index");

        int pick = -1;
        if (file != null && !file.isEmpty()) {
            for (int i = 0; i < TRACKS.size(); i++) {
                if (TRACKS.get(i).file != null && TRACKS.get(i).file.getAbsolutePath().equalsIgnoreCase(file)) {
                    pick = i;
                    break;
                }
            }
        }
        // 上次放的是在线曲目：CDN 直链带时效，过期就 4xx，所以按平台 id 重新要一条新链接
        String url = json == null ? null : str(json, "url");
        long sid = json == null ? 0 : (long) num(json, "sid");
        String tt = json == null ? null : str(json, "title");
        String title = tt == null || tt.isEmpty() ? "在线音乐" : tt;
        if (pick < 0 && sid > 0) {
            try {
                TRACKS.add(new Track(null, OnlineMusic.resolve(sid), title, "", new ArrayList<>(),
                        Math.max(0, total), sid));
                pick = TRACKS.size() - 1;
            } catch (Throwable ignored) {
            }
        }
        if (pick < 0 && url != null && !url.isEmpty()) {
            TRACKS.add(new Track(null, url, title, "", new ArrayList<>(), Math.max(0, total)));
            pick = TRACKS.size() - 1;
        }
        if (pick < 0 && hint >= 0 && hint < TRACKS.size()) pick = hint;
        if (pick < 0) pick = Math.max(0, Math.min(TRACKS.size() - 1, index));
        if (total > 1 && secs > total - 3) secs = 0;
        startAt(pick, Math.max(0, secs));
        // 记忆点只用一次：读完就清掉，避免下一次启动又拿旧进度去对齐
        try {
            if (Files.deleteIfExists(resumeFile().toPath())) {
                LOG.info("[xl-music] 已读取记忆点并删除 music-resume.json");
            }
        } catch (Throwable t) {
            LOG.warn("[xl-music] 删除记忆点失败", t);
        }
        return true;
    }

    private static String esc(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    /** 从记忆点 json 里抠一个字符串字段（不引 gson，够用就行）。 */
    private static String str(String json, String key) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"" + key + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(json);
        if (!m.find()) return null;
        return m.group(1).replace("\\\\", "\\").replace("\\\"", "\"");
    }

    /** 从记忆点 json 里抠一个数字字段。 */
    private static double num(String json, String key) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"" + key + "\"\\s*:\\s*(-?[0-9]+(?:\\.[0-9]+)?)").matcher(json);
        if (!m.find()) return -1;
        try {
            return Double.parseDouble(m.group(1));
        } catch (Throwable ignored) {
            return -1;
        }
    }

    public static boolean playing() {
        return playing && !paused;
    }

    /** 用户刚按下暂停、但音频还在淡出的这 0.6 秒内，UI 要立刻显示成已暂停。 */
    public static boolean pausePending() {
        return userPausePending;
    }

    public static String stateText() {
        if (System.currentTimeMillis() < hintUntil) return hint;
        return state;
    }

    public static double progress() {
        if (!playing || totalFrames <= 0) return 0;
        return Math.max(0, Math.min(1, (double) audibleFrames() / totalFrames));
    }

    /**
     * 真正已经播出来的帧数。{@code playedFrames} 是“写进声卡”的帧数，声卡里还压着
     * 64KB 缓冲（44.1kHz 立体声差不多 0.37 秒），拿它算歌词就会整句提前。
     */
    private static long audibleFrames() {
        SourceDataLine l = line;
        if (l != null && l.isOpen()) {
            try {
                return lineOffset + l.getLongFramePosition();
            } catch (Throwable ignored) {
            }
        }
        return playedFrames;
    }

    public static double currentSeconds() {
        return freq <= 0 ? 0 : (double) audibleFrames() / freq;
    }

    /**
     * 给画面用的播放位置：声卡上报的位置是逐块跳的，直接拿来算歌词位移会一顿一顿。
     * 这里让时间自己按真实钟走，再慢慢向声卡位置收敛（差值太大就认作换歌或跳转，直接对齐）。
     */
    public static double smoothSeconds() {
        double raw = currentSeconds();
        long stamp = System.nanoTime();
        if (!playing || paused) {
            smoothTrack = index;
            smoothPos = raw;
            smoothStamp = stamp;
            return raw;
        }
        if (index != smoothTrack) {
            smoothTrack = index;
            smoothPos = raw;
            smoothStamp = stamp;
            return raw;
        }
        double dt = (stamp - smoothStamp) / 1e9;
        if (dt <= 0 || dt > 0.4) {
            smoothPos = raw;
            smoothStamp = stamp;
            return raw;
        }
        smoothStamp = stamp;
        double guess = smoothPos + dt;
        double diff = raw - guess;
        smoothPos = Math.abs(diff) > 0.32 ? raw : guess + diff * Math.min(1.0, dt * 14.0);
        return smoothPos;
    }

    /** 换歌 / 跳到别处时把平滑时钟掰回正轨。 */
    public static void resetSmooth() {
        smoothTrack = -1;
        smoothStamp = System.nanoTime();
        smoothPos = currentSeconds();
    }

    public static double totalSeconds() {
        return freq <= 0 ? 0 : (double) totalFrames / freq;
    }

    /** 当前该显示的那句歌词，没有就返回 null。 */
    public static Lyric lyricAt(double seconds) {
        Track t = current();
        if (t == null || t.lyrics().isEmpty()) return null;
        Lyric hit = null;
        for (Lyric l : t.lyrics()) {
            if (l.time() <= seconds) hit = l;
            else break;
        }
        return hit;
    }

    public static Lyric nextLyric(double seconds) {
        Track t = current();
        if (t == null) return null;
        for (Lyric l : t.lyrics()) {
            if (l.time() > seconds) return l;
        }
        return null;
    }

    public static String timeText(double seconds) {
        if (seconds < 0) seconds = 0;
        int total = (int) Math.round(seconds);
        return String.format("%d:%02d", total / 60, total % 60);
    }
}
