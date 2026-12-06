package com.xiaolizi.companion;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 在游戏里直接把陶瓦（Terracotta）下载下来，带进度。
 *
 * <p>以前那一版只是替玩家打开 GitHub 发布页，国内网络下页面都打不开，更别说下包。
 * 这里改成自己下载：先问 GitHub API 最新发布里哪个是 Windows 包，
 * 然后按「直连 → 几个常用加速前缀」的顺序试，谁先真的吐出数据就用谁；
 * 途中把已下载字节数、总大小、速度都抛给界面，界面上画进度条。</p>
 */
public final class TerracottaDownload {

    private static final String API = "https://api.github.com/repos/burningtnt/Terracotta/releases/latest";
    /**
     * 空串 = 直连；其余是 GitHub 资源加速前缀。
     *
     * <p>顺序按国内实测排的：release 文件走的是 objects.githubusercontent.com，
     * 直连基本拿不到数据，gh-proxy 一般能跑到 1MB/s 以上；前面的先试、谁先吐字节就用谁。</p>
     */
    private static final String[] PREFIXES = {
            "", "https://gh-proxy.com/", "https://ghfast.top/", "https://ghproxy.net/", "https://hub.gitmirror.com/"
    };
    private static final String UA = "Xiaolizi-Companion/1.4.1";

    private static volatile boolean running;
    private static volatile long done;
    private static volatile long total = -1;
    private static volatile double speed;
    private static volatile String note = "准备中…";
    private static volatile String via = "";

    private TerracottaDownload() {
    }

    public static boolean running() {
        return running;
    }

    public static long done() {
        return done;
    }

    public static long total() {
        return total;
    }

    public static double speed() {
        return speed;
    }

    public static String note() {
        return note;
    }

    public static String via() {
        return via;
    }

    /** 0..1，总大小未知时返回 -1。 */
    public static float progress() {
        long t = total;
        if (t <= 0) return -1f;
        return Math.max(0f, Math.min(1f, (float) ((double) done / (double) t)));
    }

    public static String sizeText() {
        long t = total;
        if (t > 0) return mb(done) + " / " + mb(t);
        return mb(done);
    }

    public static String speedText() {
        double s = speed;
        if (s < 1024) return "";
        return String.format(java.util.Locale.ROOT, "%.1f MB/s", s / 1048576.0);
    }

    private static String mb(long bytes) {
        return String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1048576.0);
    }

    /**
     * 开始下载。成功时把下好的压缩包交给 {@code onDone}（主线程回调）。
     *
     * @param target 下载目录（一般是 游戏目录/Terracotta）
     */
    public static void start(File target, Consumer<File> onDone, Consumer<String> status) {
        if (running) return;
        running = true;
        done = 0;
        total = -1;
        speed = 0;
        via = "";
        note = "正在查最新版本…";
        Thread th = new Thread(() -> {
            try {
                String url = resolveAsset();
                if (url == null) {
                    note = "未获取到最新安装包";
                    running = false;
                    status.accept("无法获取最新安装包（网络受限）。可稍后重试，或手动下载 Windows 包放入下载文件夹后再次点击。");
                    return;
                }
                if (!target.isDirectory() && !target.mkdirs()) {
                    throw new java.io.IOException("无法创建目录 " + target);
                }
                String name = url.substring(url.lastIndexOf('/') + 1);
                if (name.isBlank()) name = "terracotta-latest.tar.gz";
                File out = new File(target, name);
                download(url, out);
                speed = 0;
                running = false;
                note = "下载完成";
                onDone.accept(out);
            } catch (Throwable ex) {
                running = false;
                speed = 0;
                String msg = ex.getMessage() == null ? ex.toString() : ex.getMessage();
                note = "下载失败：" + msg;
                status.accept("下载失败：" + msg + "（可重试，将自动切换线路）");
            }
        }, "xl-terracotta-dl");
        th.setDaemon(true);
        th.start();
    }

    // ------------------------------------------------------------ 解析最新发布

    private static String resolveAsset() {
        // 先用直连问 API，慢的话用镜像反代 API 也一样能用
        for (String api : new String[]{API, "https://ghfast.top/" + API, "https://gh-proxy.com/" + API}) {
            try {
                String json = fetchText(api, 8000);
                if (json == null) continue;
                String best = pickAsset(json);
                if (best != null) return best;
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /**
     * 从 release JSON 里挑 Windows 包。
     *
     * <p>陶瓦的官方产物是 {@code .tar.gz}（例如 terracotta-0.4.2-windows-x86_64-pkg.tar.gz），
     * 早先只认 zip/exe 的话会一个都选不出来，所以这里把 tar.gz 也算上，并优先 x86_64。</p>
     */
    private static String pickAsset(String json) {
        List<String> urls = new ArrayList<>();
        Matcher m = Pattern.compile("\"browser_download_url\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        while (m.find()) urls.add(m.group(1));
        if (urls.isEmpty()) return null;

        String winX64 = null;
        String winAny = null;
        for (String u : urls) {
            String low = u.toLowerCase();
            boolean pack = low.endsWith(".tar.gz") || low.endsWith(".tgz") || low.endsWith(".zip") || low.endsWith(".exe");
            if (!pack) continue;
            boolean win = low.contains("windows") || low.contains("-win") || low.contains("win64");
            if (!win) continue;
            if (winX64 == null && (low.contains("x86_64") || low.contains("amd64") || low.contains("x64"))) winX64 = u;
            if (winAny == null) winAny = u;
        }
        return winX64 != null ? winX64 : winAny;
    }

    private static String fetchText(String url, int timeout) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(timeout);
            c.setReadTimeout(timeout);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "application/vnd.github+json");
            c.setInstanceFollowRedirects(true);
            if (c.getResponseCode() != 200) return null;
            try (InputStream in = c.getInputStream()) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // ------------------------------------------------------------ 下载

    private static void download(String rawUrl, File out) throws Exception {
        Exception last = null;
        for (String prefix : PREFIXES) {
            String url = prefix + rawUrl;
            try {
                note = "正在连接…";
                done = 0;
                total = -1;
                speed = 0;
                via = prefix.isEmpty() ? "直连" : prefix.replace("https://", "").replace("/", "");
                if (fetchTo(url, out)) return;
            } catch (Exception ex) {
                last = ex;
            }
        }
        throw last != null ? last : new java.io.IOException("所有线路均不可用");
    }

    /** 真正拉数据；只要开始收到字节就一路写到底，返回 true 表示成功。 */
    private static boolean fetchTo(String url, File out) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        // 死线路要尽快放弃：连接 5 秒、首字节只等 4 秒，真开始下了再放宽读超时
        c.setConnectTimeout(5000);
        c.setReadTimeout(4000);
        c.setRequestProperty("User-Agent", UA);
        c.setInstanceFollowRedirects(true);
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new java.io.IOException("HTTP " + code);
            long len = -1;
            String cl = c.getHeaderField("Content-Length");
            if (cl != null) {
                try {
                    len = Long.parseLong(cl.trim());
                } catch (NumberFormatException ignored) {
                }
            }
            total = len;
            note = "正在下载…";
            long lastBytes = 0;
            long lastAt = System.currentTimeMillis();
            byte[] buf = new byte[64 * 1024];
            // 首字节已经在 getInputStream 时拿到了，现在的读取可以等久一点
            c.setReadTimeout(20000);
            long startedAt = System.currentTimeMillis();
            boolean speedChecked = false;
            try (InputStream in = new BufferedInputStream(c.getInputStream(), 64 * 1024);
                 FileOutputStream fo = new FileOutputStream(out)) {
                int n;
                while ((n = in.read(buf)) > 0) {
                    fo.write(buf, 0, n);
                    done += n;
                    long now = System.currentTimeMillis();
                    if (now - lastAt >= 500) {
                        speed = (done - lastBytes) * 1000.0 / (now - lastAt);
                        lastBytes = done;
                        lastAt = now;
                    }
                    // 只判一次：开头 4 秒如果慢于 300KB/s，说明这条线不行，换下一个
                    if (!speedChecked && now - startedAt > 4000) {
                        speedChecked = true;
                        double avg = done * 1000.0 / Math.max(1, now - startedAt);
                        if (avg < 300 * 1024 && (total <= 0 || done < total)) {
                            throw new java.io.IOException("该线路速率过低：" + (int) (avg / 1024) + " KB/s");
                        }
                    }
                }
                fo.flush();
            }
            // 有些线路会给出比实际大的长度，收完就把总长度对齐，进度条才不会卡在 97%
            total = done;
            speed = 0;
            return done > 1024;
        } finally {
            c.disconnect();
        }
    }
}
