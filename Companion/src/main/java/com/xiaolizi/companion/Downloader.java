package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 游戏内下载器：HTTP Range 分段、多线程并发、失败重试、可选 SHA-256 校验。
 *
 * <p>下载在后台线程里跑，关掉界面也继续；完成后用一条聊天提示回报。
 * 服务器不支持 Range 时自动退回单线程，不会因为“多线程”把文件写坏。</p>
 */
public final class Downloader {

    public enum State {
        RUNNING, DONE, FAILED, CANCELLED
    }

    public static final String UA = "Xiaolizi-Companion/1.4.1";
    public static final int MIN_THREADS = 1;
    public static final int MAX_THREADS = 16;

    private static volatile Task current;
    private static volatile String pendingNotice;
    private static final List<String> HISTORY = new CopyOnWriteArrayList<>();

    private Downloader() {
    }

    public static Task current() {
        return current;
    }

    public static boolean running() {
        Task t = current;
        return t != null && t.state == State.RUNNING;
    }

    public static Path defaultDir() {
        Minecraft mc = Minecraft.getInstance();
        Path game = mc == null ? Path.of(".") : mc.gameDirectory.toPath();
        return game.resolve("xiaolizi-downloads");
    }

    public static List<String> history() {
        return HISTORY;
    }

    public static String takeNotice() {
        String n = pendingNotice;
        pendingNotice = null;
        return n;
    }

    public static void tick() {
        Task t = current;
        if (t != null) t.tick();
    }

    public static void cancel() {
        Task t = current;
        if (t != null) t.cancel();
    }

    /** 开始一个后台任务；已有任务在跑时抛出 IllegalStateException。 */
    public static synchronized Task start(String rawUrl, Path dir, String name, int threads, String sha256) {
        if (running()) throw new IllegalStateException("已有下载任务在运行");
        String url = rawUrl == null ? "" : rawUrl.trim();
        URI uri;
        try {
            uri = URI.create(url);
        } catch (Throwable e) {
            throw new IllegalArgumentException("链接格式不对");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new IllegalArgumentException("只支持 http / https 链接");
        }
        if (dir == null) throw new IllegalArgumentException("保存目录为空");
        int n = Math.max(MIN_THREADS, Math.min(MAX_THREADS, threads));
        Path target = dir.resolve(name == null || name.isBlank() ? "download.bin" : sanitize(name));
        Task task = new Task(url, target.toAbsolutePath().normalize(), n, sha256);
        current = task;
        Thread worker = new Thread(() -> run(task), "xl-download");
        worker.setDaemon(true);
        worker.start();
        return task;
    }

    // ---------------------------------------------------------------- 任务

    public static final class Task {
        public final String url;
        public final int threads;
        public final String sha256;

        public volatile Path target;
        public volatile State state = State.RUNNING;
        public volatile long total = -1;
        public final AtomicLong done = new AtomicLong();
        public volatile String note = "连接中…";
        public volatile String error = "";
        public volatile String shaNote = "";
        public volatile boolean shaOk = true;
        public volatile boolean cancelled;
        volatile boolean abort;
        public volatile int activeThreads;
        public final long startedAt = System.currentTimeMillis();
        public volatile long finishedAt;
        public volatile double speed;
        public volatile String contentType = "";

        private long lastSampleAt = startedAt;
        private long lastSampleDone;
        private final List<HttpURLConnection> connections = new CopyOnWriteArrayList<>();

        Task(String url, Path target, int threads, String sha256) {
            this.url = url;
            this.target = target;
            this.threads = threads;
            this.sha256 = sha256;
        }

        public float progress() {
            long t = total;
            if (t <= 0) return -1f;
            return Math.max(0f, Math.min(1f, (float) ((double) done.get() / (double) t)));
        }

        public String sizeText() {
            long t = total;
            return t <= 0 ? Downloader.size(done.get()) : Downloader.size(done.get()) + " / " + Downloader.size(t);
        }

        public String speedText() {
            return speed <= 0 ? "" : Downloader.size((long) speed) + "/s";
        }

        public String etaText() {
            if (total <= 0 || speed <= 0) return "";
            long left = total - done.get();
            long sec = Math.max(0, (long) (left / speed));
            if (sec >= 3600) return (sec / 3600) + "h " + ((sec % 3600) / 60) + "m";
            if (sec >= 60) return (sec / 60) + "m " + (sec % 60) + "s";
            return sec + "s";
        }

        synchronized void tick() {
            long now = System.currentTimeMillis();
            long d = done.get();
            if (now - lastSampleAt >= 400) {
                double inst = (d - lastSampleDone) * 1000.0 / Math.max(1, now - lastSampleAt);
                speed = speed <= 0 ? inst : speed * 0.65 + inst * 0.35;
                lastSampleAt = now;
                lastSampleDone = d;
            }
        }

        void cancel() {
            cancelled = true;
            abort = true;
            note = "正在取消…";
            for (HttpURLConnection c : connections) {
                try {
                    c.disconnect();
                } catch (Throwable ignored) {
                }
            }
        }

        void fail(String why) {
            abort = true;
            error = why == null ? "未知错误" : why;
            note = "失败：" + error;
            state = State.FAILED;
            finishedAt = System.currentTimeMillis();
            HISTORY.add(0, "失败 · " + fileName());
            trimHistory();
            pendingNotice = "下载失败：" + fileName() + " · " + error;
        }

        void succeed() {
            state = State.DONE;
            finishedAt = System.currentTimeMillis();
            note = shaNote.isEmpty() ? "下载完成" : shaNote;
            HISTORY.add(0, "完成 · " + fileName());
            trimHistory();
            pendingNotice = "下载完成：" + fileName();
        }

        private void trimHistory() {
            while (HISTORY.size() > 6) HISTORY.remove(HISTORY.size() - 1);
        }

        public String fileName() {
            Path p = target;
            return p == null || p.getFileName() == null ? "" : p.getFileName().toString();
        }

        public String folder() {
            Path p = target;
            return p == null || p.getParent() == null ? "" : p.getParent().toString();
        }
    }

    // ---------------------------------------------------------------- 执行

    private static void run(Task t) {
        Path part = null;
        try {
            t.note = "探测文件大小…";
            Meta meta = probe(t);
            if (t.cancelled) throw new IOException("已取消");
            t.total = meta.total;
            t.contentType = meta.contentType;
            if (meta.name != null && !meta.name.isBlank() && t.fileName().equals("download.bin")) {
                t.target = t.target.resolveSibling(sanitize(meta.name));
            }
            t.target = unique(t.target);
            Files.createDirectories(t.target.getParent());
            part = t.target.resolveSibling(t.target.getFileName() + ".part");

            long total = meta.total;
            int threads = t.threads;
            if (total > 0 && threads > 1) {
                threads = (int) Math.max(1, Math.min(threads, total / (512L * 1024L)));
            }
            boolean split = total > 0 && threads > 1 && meta.ranges;
            t.note = split ? threads + " 线程分段下载" : (total > 0 ? "单线程下载" : "单线程下载（大小未知）");

            if (split) {
                segmented(t, part, total, threads);
            } else {
                single(t, part);
            }

            if (t.cancelled) throw new IOException("已取消");
            long got = t.done.get();
            if (total > 0 && got < total) throw new IOException("连接提前结束，只收到 " + size(got) + " / " + size(total));

            boolean shaFail = false;
            String sha = t.sha256;
            if (sha != null && !sha.isBlank()) {
                t.note = "校验 SHA-256…";
                String expect = sha.trim().toLowerCase(Locale.ROOT).replace("sha256:", "").replace(" ", "");
                String actual = sha256(part);
                if (actual.equals(expect)) {
                    t.shaNote = "SHA-256 校验通过";
                    t.shaOk = true;
                } else {
                    t.shaNote = "SHA-256 不一致";
                    t.shaOk = false;
                    shaFail = true;
                }
            }
            Files.move(part, t.target, StandardCopyOption.REPLACE_EXISTING);
            part = null;
            if (shaFail) {
                t.fail("SHA-256 不一致");
                t.note = "已下载，但校验不一致：" + t.fileName();
                t.state = State.FAILED;
                return;
            }
            t.succeed();
        } catch (Throwable e) {
            if (part != null) {
                try {
                    Files.deleteIfExists(part);
                } catch (Throwable ignored) {
                }
            }
            if (t.cancelled) {
                t.state = State.CANCELLED;
                t.note = "已取消";
                t.finishedAt = System.currentTimeMillis();
                pendingNotice = "下载已取消：" + t.fileName();
            } else {
                t.fail(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            }
        } finally {
            t.activeThreads = 0;
        }
    }

    private static void segmented(Task t, Path part, long total, int threads) throws Exception {
        try (FileChannel ch = FileChannel.open(part, StandardOpenOption.CREATE, StandardOpenOption.READ,
                StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
            if (total > Integer.MAX_VALUE) {
                // 预分配会让 4G 以上的大文件瞬间占满盘，改成按写入自然增长
            }
            ch.write(ByteBuffer.wrap(new byte[]{0}), Math.max(0, total - 1));
            long chunk = Math.max(1, (total + threads - 1) / threads);
            ExecutorService pool = Executors.newFixedThreadPool(threads, r -> {
                Thread th = new Thread(r, "xl-download-seg");
                th.setDaemon(true);
                return th;
            });
            List<Future<?>> futures = new ArrayList<>();
            try {
                for (int i = 0; i < threads; i++) {
                    long start = i * chunk;
                    long end = Math.min(total - 1, start + chunk - 1);
                    if (start > end) break;
                    futures.add(pool.submit(() -> {
                        t.activeThreads++;
                        try {
                            fetchRange(t, ch, start, end);
                        } finally {
                            t.activeThreads--;
                        }
                        return null;
                    }));
                }
                for (Future<?> f : futures) {
                    try {
                        f.get();
                    } catch (ExecutionException e) {
                        Throwable cause = e.getCause() == null ? e : e.getCause();
                        throw cause instanceof Exception ex ? ex : new IOException(cause);
                    }
                }
            } finally {
                pool.shutdownNow();
            }
            if (t.done.get() < total && !t.cancelled) throw new IOException("分段没有写满");
        }
    }

    private static void fetchRange(Task t, FileChannel ch, long start, long end) throws Exception {
        long pos = start;
        int fails = 0;
        while (pos <= end && !t.cancelled && !t.abort) {
            HttpURLConnection c = null;
            try {
                c = open(t.url);
                t.connections.add(c);
                c.setRequestProperty("Range", "bytes=" + pos + "-" + end);
                int code = c.getResponseCode();
                if (code != 206 && code != 200) throw new IOException("HTTP " + code);
                if (code == 200) throw new IOException("服务器不支持分段下载");
                try (InputStream in = c.getInputStream()) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        if (t.cancelled || t.abort) return;
                        long remain = end - pos + 1;
                        if (n > remain) n = (int) remain;
                        ByteBuffer bb = ByteBuffer.wrap(buf, 0, n);
                        long at = pos;
                        while (bb.hasRemaining()) at += ch.write(bb, at);
                        pos += n;
                        t.done.addAndGet(n);
                    }
                }
                if (pos <= end) throw new IOException("连接提前结束");
            } catch (IOException e) {
                if (t.cancelled || t.abort) return;
                if (++fails > 3) throw e;
                try {
                    Thread.sleep(250L * fails);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                }
            } finally {
                if (c != null) {
                    t.connections.remove(c);
                    c.disconnect();
                }
            }
        }
    }

    private static void single(Task t, Path part) throws Exception {
        HttpURLConnection c = null;
        try {
            c = open(t.url);
            t.connections.add(c);
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
            long len = c.getContentLengthLong();
            if (len > 0) t.total = len;
            try (InputStream in = c.getInputStream(); OutputStream out = Files.newOutputStream(part)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (t.cancelled) return;
                    out.write(buf, 0, n);
                    t.done.addAndGet(n);
                }
            }
        } finally {
            if (c != null) {
                t.connections.remove(c);
                c.disconnect();
            }
        }
    }

    // ---------------------------------------------------------------- HTTP 探测

    private record Meta(long total, boolean ranges, String name, String contentType) {
    }

    private static Meta probe(Task t) {
        long total = -1;
        boolean ranges = false;
        String name = null;
        String type = "";
        HttpURLConnection head = null;
        try {
            head = open(t.url);
            head.setRequestMethod("HEAD");
            int code = head.getResponseCode();
            if (code >= 200 && code < 400) {
                long len = head.getContentLengthLong();
                if (len > 0) total = len;
                String ar = head.getHeaderField("Accept-Ranges");
                if (ar != null && ar.toLowerCase(Locale.ROOT).contains("bytes")) ranges = true;
                name = nameOf(head.getHeaderField("Content-Disposition"));
                type = safe(head.getContentType());
            }
        } catch (Throwable ignored) {
        } finally {
            if (head != null) head.disconnect();
        }
        if (total <= 0 || !ranges || name == null) {
            HttpURLConnection get = null;
            try {
                get = open(t.url);
                get.setRequestProperty("Range", "bytes=0-0");
                get.setRequestProperty("Accept-Encoding", "identity");
                int code = get.getResponseCode();
                if (code == 206) {
                    ranges = true;
                    String cr = get.getHeaderField("Content-Range");
                    long parsed = parseTotal(cr);
                    if (parsed > 0) total = parsed;
                } else if (code >= 200 && code < 300) {
                    long len = get.getContentLengthLong();
                    if (len > 0 && total <= 0) total = len;
                }
                if (name == null) name = nameOf(get.getHeaderField("Content-Disposition"));
                if (type.isBlank()) type = safe(get.getContentType());
            } catch (Throwable ignored) {
            } finally {
                if (get != null) get.disconnect();
            }
        }
        if (name == null) name = nameFromUrl(t.url, type);
        return new Meta(total, ranges, name, type);
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(30000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept", "*/*");
        return c;
    }

    private static long parseTotal(String contentRange) {
        if (contentRange == null) return -1;
        int slash = contentRange.lastIndexOf('/');
        if (slash < 0) return -1;
        try {
            return Long.parseLong(contentRange.substring(slash + 1).trim());
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private static String nameOf(String disposition) {
        if (disposition == null || disposition.isBlank()) return null;
        try {
            String lower = disposition.toLowerCase(Locale.ROOT);
            int star = lower.indexOf("filename*=");
            if (star >= 0) {
                String v = disposition.substring(disposition.indexOf('=', star) + 1).trim();
                if (v.startsWith("\"")) v = v.substring(1);
                int semi = v.indexOf(';');
                if (semi >= 0) v = v.substring(0, semi);
                v = v.replace("\"", "");
                int q = v.indexOf("''");
                if (q >= 0) v = v.substring(q + 2);
                return sanitize(URLDecoder.decode(v, StandardCharsets.UTF_8));
            }
            int plain = lower.indexOf("filename=");
            if (plain >= 0) {
                String v = disposition.substring(disposition.indexOf('=', plain) + 1).trim();
                if (v.startsWith("\"")) v = v.substring(1);
                int semi = v.indexOf(';');
                if (semi >= 0) v = v.substring(0, semi);
                v = v.replace("\"", "");
                return sanitize(v);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String nameFromUrl(String url, String type) {
        try {
            URI uri = URI.create(url);
            String path = uri.getPath();
            if (path != null && !path.isBlank()) {
                int slash = path.lastIndexOf('/');
                String name = slash >= 0 ? path.substring(slash + 1) : path;
                if (!name.isBlank()) {
                    String decoded = URLDecoder.decode(name, StandardCharsets.UTF_8);
                    if (decoded.contains(".")) return sanitize(decoded);
                    String ext = extension(type);
                    if (!ext.isEmpty()) return sanitize(decoded + ext);
                    return sanitize(decoded);
                }
            }
        } catch (Throwable ignored) {
        }
        String ext = extension(type);
        return "download" + ext;
    }

    private static String extension(String type) {
        if (type == null) return ".bin";
        String t = type.toLowerCase(Locale.ROOT);
        if (t.contains("mp4")) return ".mp4";
        if (t.contains("webm")) return ".webm";
        if (t.contains("mpeg") && t.contains("audio")) return ".mp3";
        if (t.contains("audio")) return ".mp3";
        if (t.contains("zip")) return ".zip";
        if (t.contains("json")) return ".json";
        if (t.contains("png")) return ".png";
        if (t.contains("jpeg")) return ".jpg";
        if (t.contains("pdf")) return ".pdf";
        return ".bin";
    }

    static String sanitize(String name) {
        if (name == null) return "download.bin";
        String n = name.replace('\\', '_').replace('/', '_')
                .replace(':', '_').replace('*', '_').replace('?', '_')
                .replace('"', '_').replace('<', '_').replace('>', '_').replace('|', '_').trim();
        while (n.endsWith(".")) n = n.substring(0, n.length() - 1);
        if (n.isBlank()) n = "download.bin";
        if (n.length() > 120) n = n.substring(0, 120);
        return n;
    }

    private static Path unique(Path target) {
        if (target == null) return null;
        if (!Files.exists(target)) return target;
        Path parent = target.getParent();
        String name = target.getFileName().toString();
        String stem = name;
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            stem = name.substring(0, dot);
            ext = name.substring(dot);
        }
        for (int i = 1; i < 1000; i++) {
            Path p = parent.resolve(stem + " (" + i + ")" + ext);
            if (!Files.exists(p)) return p;
        }
        return target;
    }

    private static String sha256(Path file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder b = new StringBuilder();
        for (byte x : md.digest()) b.append(String.format("%02x", x));
        return b.toString();
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    public static String size(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024L * 1024L) return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024L * 1024L) return String.format(Locale.ROOT, "%.1f MB", bytes / 1024.0 / 1024.0);
        return String.format(Locale.ROOT, "%.2f GB", bytes / 1024.0 / 1024.0 / 1024.0);
    }
}
