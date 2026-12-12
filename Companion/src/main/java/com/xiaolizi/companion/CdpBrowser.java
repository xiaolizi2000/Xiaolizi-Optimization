package com.xiaolizi.companion;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * 用本机 Edge/Chrome 的 Chromium 内核做真浏览器。
 *
 * <p>启动一个独立的 headless 实例，开一个只给本模组用的 profile，
 * 通过 DevTools 协议截帧、转发鼠标键盘。这样游戏里能跑完整 JS、登录、视频，
 * 又不用把 200MB 的 CEF 塞进模组 jar。</p>
 */
public final class CdpBrowser {

    public static final int VIEW_W = 1280;
    public static final int VIEW_H = 720;

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5)).build();
    private static final Object START_LOCK = new Object();
    private static final List<Tab> TABS = new CopyOnWriteArrayList<>();
    private static final AtomicBoolean HOOK = new AtomicBoolean();

    private static volatile boolean started;
    private static volatile boolean starting;
    private static volatile String error = "";
    private static volatile String browserName = "";
    private static volatile int port;
    private static volatile Process process;
    private static final java.util.concurrent.atomic.AtomicLong BROWSER_PID = new java.util.concurrent.atomic.AtomicLong();
    private static volatile Tab active;
    private static ScheduledExecutorService scheduler;

    private CdpBrowser() {
    }

    public static boolean ready() {
        return started;
    }

    public static boolean starting() {
        return starting;
    }

    public static String error() {
        return error;
    }

    public static String browserName() {
        return browserName;
    }

    public static List<Tab> tabs() {
        return TABS;
    }

    public static Tab activeTab() {
        return active;
    }

    public static void activate(Tab tab) {
        active = tab;
    }

    public static void startAsync() {
        if (started || starting) return;
        synchronized (START_LOCK) {
            if (started || starting) return;
            starting = true;
            Thread t = new Thread(CdpBrowser::boot, "xl-browser-boot");
            t.setDaemon(true);
            t.start();
        }
    }

    private static void boot() {
        try {
            Path base = Minecraft.getInstance().gameDirectory.toPath()
                    .resolve("config").resolve("xiaolizi-browser");
            Files.createDirectories(base);
            if (reuseExisting(base)) {
                starting = false;
                return;
            }
            String exe = findBrowser();
            if (exe == null) {
                error = "没找到 Edge / Chrome，可改用轻量视图";
                starting = false;
                return;
            }
            Path profile = base.resolve("profile");
            Files.createDirectories(profile);
            port = freePort();
            Path log = profile.getParent().resolve("chrome.log");
            ProcessBuilder pb = new ProcessBuilder(exe,
                    "--headless=new",
                    "--disable-gpu",
                    "--no-first-run",
                    "--no-default-browser-check",
                    "--disable-background-timer-throttling",
                    "--disable-renderer-backgrounding",
                    "--remote-allow-origins=*",
                    "--remote-debugging-port=" + port,
                    "--user-data-dir=" + profile.toAbsolutePath(),
                    "--window-size=" + VIEW_W + "," + VIEW_H,
                    "about:blank");
            pb.redirectErrorStream(true);
            pb.redirectOutput(log.toFile());
            process = pb.start();
            if (HOOK.compareAndSet(false, true)) {
                Runtime.getRuntime().addShutdownHook(new Thread(CdpBrowser::shutdown, "xl-browser-shutdown"));
            }
            String version = "";
            for (int i = 0; i < 24; i++) {
                if (!process.isAlive()) break;
                try {
                    HttpResponse<String> r = HTTP.send(HttpRequest.newBuilder(uri("/json/version"))
                            .timeout(Duration.ofSeconds(2)).GET().build(), HttpResponse.BodyHandlers.ofString());
                    if (r.statusCode() == 200) {
                        JsonObject o = JsonParser.parseString(r.body()).getAsJsonObject();
                        version = o.has("Browser") ? o.get("Browser").getAsString() : "Chromium";
                        break;
                    }
                } catch (Exception ignored) {
                }
                Thread.sleep(450);
            }
            if (version.isEmpty()) {
                error = "Chromium 启动失败，日志在 config/xiaolizi-browser/chrome.log";
                starting = false;
                return;
            }
            browserName = version;
            writeState(base);
            startLoops();
            started = true;
            starting = false;
        } catch (Throwable t) {
            error = "浏览器启动失败：" + t.getMessage();
            starting = false;
        }
    }

    private static void startLoops() {
        if (scheduler != null) return;
        scheduler = Executors.newScheduledThreadPool(2, r -> {
            Thread t = new Thread(r, "xl-browser-cdp");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(CdpBrowser::captureTick, 0, 80, TimeUnit.MILLISECONDS);
        scheduler.scheduleWithFixedDelay(CdpBrowser::titleTick, 0, 2, TimeUnit.SECONDS);
    }

    private static Path stateFile(Path base, String name) {
        return base.resolve(name);
    }

    private static void writeState(Path base) {
        try {
            Files.writeString(stateFile(base, "port"), Integer.toString(port));
            long pid = process != null ? process.pid() : BROWSER_PID.get();
            if (pid > 0) Files.writeString(stateFile(base, "browser.pid"), Long.toString(pid));
        } catch (Exception ignored) {
        }
    }

    private static boolean reuseExisting(Path base) {
        try {
            Path portPath = stateFile(base, "port");
            if (!Files.exists(portPath)) return false;
            int p = Integer.parseInt(Files.readString(portPath).trim());
            port = p;
            HttpResponse<String> r = HTTP.send(HttpRequest.newBuilder(uri("/json/version"))
                    .timeout(Duration.ofSeconds(3)).GET().build(), HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() != 200) return false;
            JsonObject o = JsonParser.parseString(r.body()).getAsJsonObject();
            browserName = o.has("Browser") ? o.get("Browser").getAsString() : "Chromium";
            Path pidPath = stateFile(base, "browser.pid");
            if (Files.exists(pidPath)) BROWSER_PID.set(Long.parseLong(Files.readString(pidPath).trim()));
            startLoops();
            started = true;
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void openTab(String url, Consumer<Tab> done) {
        if (!started) {
            if (done != null) Minecraft.getInstance().execute(() -> done.accept(null));
            return;
        }
        Thread t = new Thread(() -> {
            try {
                String target = url == null || url.isBlank() ? "about:blank" : url;
                String encoded = URLEncoder.encode(target, StandardCharsets.UTF_8);
                HttpRequest req = HttpRequest.newBuilder(uri("/json/new?url=" + encoded))
                        .timeout(Duration.ofSeconds(8)).PUT(HttpRequest.BodyPublishers.noBody()).build();
                HttpResponse<String> r = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
                if (r.statusCode() / 100 != 2) throw new IOException("HTTP " + r.statusCode());
                JsonObject o = JsonParser.parseString(r.body()).getAsJsonObject();
                String id = o.get("id").getAsString();
                String ws = o.get("webSocketDebuggerUrl").getAsString();
                Tab tab = new Tab(id, ws);
                tab.title = target;
                tab.url = target;
                tab.connect();
                tab.navigate(target);
                TABS.add(tab);
                active = tab;
                if (done != null) Minecraft.getInstance().execute(() -> done.accept(tab));
            } catch (Throwable ex) {
                if (done != null) Minecraft.getInstance().execute(() -> done.accept(null));
            }
        }, "xl-browser-newtab");
        t.setDaemon(true);
        t.start();
    }

    public static void closeTab(Tab tab) {
        if (tab == null) return;
        TABS.remove(tab);
        tab.close();
        Thread t = new Thread(() -> {
            try {
                HTTP.send(HttpRequest.newBuilder(uri("/json/close/" + tab.id()))
                        .timeout(Duration.ofSeconds(3)).GET().build(), HttpResponse.BodyHandlers.ofString());
            } catch (Exception ignored) {
            }
        }, "xl-browser-closetab");
        t.setDaemon(true);
        t.start();
        if (active == tab) active = TABS.isEmpty() ? null : TABS.get(TABS.size() - 1);
    }

    private static void captureTick() {
        try {
            Tab tab = active;
            if (tab == null || !tab.ready() || tab.capturePending() || !tab.captureAllowed()) return;
            tab.capture();
        } catch (Throwable ignored) {
        }
    }

    private static void titleTick() {
        try {
            HttpResponse<String> r = HTTP.send(HttpRequest.newBuilder(uri("/json/list"))
                    .timeout(Duration.ofSeconds(3)).GET().build(), HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() != 200) return;
            JsonArray arr = JsonParser.parseString(r.body()).getAsJsonArray();
            for (JsonElement e : arr) {
                JsonObject o = e.getAsJsonObject();
                if (!o.has("id")) continue;
                String id = o.get("id").getAsString();
                for (Tab tab : TABS) {
                    if (!tab.id().equals(id)) continue;
                    if (o.has("title") && !o.get("title").getAsString().isBlank()) tab.title = o.get("title").getAsString();
                    if (o.has("url") && !o.get("url").getAsString().isBlank()) tab.url = o.get("url").getAsString();
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void shutdown() {
        try {
            if (process != null && process.isAlive()) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
            } else if (BROWSER_PID.get() > 0) {
                ProcessHandle.of(BROWSER_PID.get()).ifPresent(h -> {
                    h.descendants().forEach(ProcessHandle::destroyForcibly);
                    h.destroyForcibly();
                });
            }
            Path base = Minecraft.getInstance().gameDirectory.toPath()
                    .resolve("config").resolve("xiaolizi-browser");
            Files.deleteIfExists(stateFile(base, "port"));
            Files.deleteIfExists(stateFile(base, "browser.pid"));
        } catch (Throwable ignored) {
        }
    }

    private static String findBrowser() {
        String custom = CompanionConfig.browserPath();
        if (custom != null && !custom.isBlank() && Files.exists(Path.of(custom))) return custom;
        List<String> candidates = new ArrayList<>();
        String pf = System.getenv("ProgramFiles");
        String pf86 = System.getenv("ProgramFiles(x86)");
        String local = System.getenv("LOCALAPPDATA");
        if (pf86 != null) candidates.add(pf86 + "\\Microsoft\\Edge\\Application\\msedge.exe");
        if (pf != null) candidates.add(pf + "\\Microsoft\\Edge\\Application\\msedge.exe");
        if (pf != null) candidates.add(pf + "\\Google\\Chrome\\Application\\chrome.exe");
        if (pf86 != null) candidates.add(pf86 + "\\Google\\Chrome\\Application\\chrome.exe");
        if (local != null) candidates.add(local + "\\Google\\Chrome\\Application\\chrome.exe");
        candidates.add("/usr/bin/google-chrome");
        candidates.add("/usr/bin/chromium");
        candidates.add("/Applications/Google Chrome.app/Contents/MacOS/Google Chrome");
        for (String c : candidates) {
            try {
                if (c != null && Files.exists(Path.of(c))) return c;
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private static URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    public static final class Tab {
        private final String id;
        private final String wsUrl;
        private final CdpClient client;
        private final Object frameLock = new Object();
        private volatile String title = "新标签页";
        private volatile String url = "";
        private volatile boolean ready;
        private volatile boolean capturePending;
        private volatile NativeImage pendingFrame;
        private volatile long navAt;

        Tab(String id, String wsUrl) {
            this.id = id;
            this.wsUrl = wsUrl;
            this.client = new CdpClient(this);
        }

        public String id() {
            return id;
        }

        public String title() {
            return title;
        }

        public String url() {
            return url;
        }

        public boolean ready() {
            return ready;
        }

        boolean capturePending() {
            return capturePending;
        }

        boolean captureAllowed() {
            return System.currentTimeMillis() - navAt >= 280L;
        }

        void connect() {
            client.connect(wsUrl);
        }

        public void navigate(String target) {
            url = target;
            navAt = System.currentTimeMillis();
            JsonObject p = new JsonObject();
            p.addProperty("url", target);
            client.send("Page.navigate", p, null);
        }

        public void reload() {
            navAt = System.currentTimeMillis();
            JsonObject p = new JsonObject();
            p.addProperty("ignoreCache", false);
            client.send("Page.reload", p, null);
        }

        public void back() {
            navAt = System.currentTimeMillis();
            eval("history.back()");
        }

        public void forward() {
            navAt = System.currentTimeMillis();
            eval("history.forward()");
        }

        public void eval(String js) {
            JsonObject p = new JsonObject();
            p.addProperty("expression", js);
            p.addProperty("userGesture", true);
            client.send("Runtime.evaluate", p, null);
        }

        public void insertText(String text) {
            JsonObject p = new JsonObject();
            p.addProperty("text", text);
            client.send("Input.insertText", p, null);
        }

        public void mouse(String type, double x, double y, String button, int clickCount) {
            JsonObject p = new JsonObject();
            p.addProperty("type", type);
            p.addProperty("x", Math.max(0, Math.min(VIEW_W, x)));
            p.addProperty("y", Math.max(0, Math.min(VIEW_H, y)));
            p.addProperty("button", button);
            p.addProperty("clickCount", clickCount);
            p.addProperty("buttons", type.equals("mousePressed") ? (button.equals("right") ? 2 : 1) : 0);
            client.send("Input.dispatchMouseEvent", p, null);
        }

        public void click(double x, double y) {
            // Chromium 只收到 pressed/released 时经常把点击丢掉：先把指针移到目标上，
            // 让它更新 hover / 命中测试，再按下和松开。
            mouse("mouseMoved", x, y, "none", 0);
            mouse("mousePressed", x, y, "left", 1);
            mouse("mouseReleased", x, y, "left", 1);
        }

        public void wheel(double x, double y, double delta) {
            mouse("mouseMoved", x, y, "none", 0);
            JsonObject p = new JsonObject();
            p.addProperty("type", "mouseWheel");
            p.addProperty("x", x);
            p.addProperty("y", y);
            p.addProperty("deltaX", 0);
            p.addProperty("deltaY", delta);
            client.send("Input.dispatchMouseEvent", p, null);
        }

        public void key(int vk, String key, String code) {
            key(vk, key, code, null);
        }

        /**
         * 带文本的按键。Chromium 的 rawKeyDown 不会生成字符，空格和回车必须用 keyDown + text，
         * 否则网页里的输入框收不到空格，表单也不会被回车提交。
         */
        public void key(int vk, String key, String code, String text) {
            JsonObject p = new JsonObject();
            p.addProperty("type", text == null || text.isEmpty() ? "rawKeyDown" : "keyDown");
            p.addProperty("windowsVirtualKeyCode", vk);
            p.addProperty("nativeVirtualKeyCode", vk);
            p.addProperty("key", key);
            p.addProperty("code", code);
            if (text != null && !text.isEmpty()) {
                p.addProperty("text", text);
                p.addProperty("unmodifiedText", text);
            }
            client.send("Input.dispatchKeyEvent", p, null);
            JsonObject up = p.deepCopy();
            up.addProperty("type", "keyUp");
            client.send("Input.dispatchKeyEvent", up, null);
        }

        public NativeImage takeFrame() {
            synchronized (frameLock) {
                NativeImage f = pendingFrame;
                pendingFrame = null;
                return f;
            }
        }

        void putFrame(NativeImage image) {
            synchronized (frameLock) {
                if (pendingFrame != null) pendingFrame.close();
                pendingFrame = image;
            }
        }

        void capture() {
            capturePending = true;
            JsonObject p = new JsonObject();
            p.addProperty("format", "png");
            p.addProperty("fromSurface", true);
            p.addProperty("captureBeyondViewport", false);
            client.send("Page.captureScreenshot", p, result -> {
                capturePending = false;
                try {
                    String data = result.getAsJsonObject("result").get("data").getAsString();
                    byte[] bytes = Base64.getDecoder().decode(data);
                    putFrame(NativeImage.read(bytes));
                } catch (Throwable t) {
                    // 帧解析失败就跳过这一帧，下一帧继续
                }
            });
        }

        void close() {
            ready = false;
            client.close();
            synchronized (frameLock) {
                if (pendingFrame != null) {
                    pendingFrame.close();
                    pendingFrame = null;
                }
            }
        }
    }

    /** 一条页面 WebSocket，按 id 收结果。 */
    private static final class CdpClient implements WebSocket.Listener {
        private final Tab tab;
        private final AtomicInteger ids = new AtomicInteger(1);
        private final Map<Integer, Consumer<JsonObject>> callbacks = new ConcurrentHashMap<>();
        private volatile WebSocket ws;
        private final Object sendLock = new Object();
        private final StringBuilder buffer = new StringBuilder();

        CdpClient(Tab tab) {
            this.tab = tab;
        }

        void connect(String url) {
            try {
                ws = HTTP.newWebSocketBuilder()
                        .connectTimeout(Duration.ofSeconds(8))
                        .buildAsync(URI.create(url), this)
                        .get(10, TimeUnit.SECONDS);
                tab.ready = true;
                JsonObject enable = new JsonObject();
                send("Page.enable", enable, null);
                JsonObject metrics = new JsonObject();
                metrics.addProperty("width", VIEW_W);
                metrics.addProperty("height", VIEW_H);
                metrics.addProperty("deviceScaleFactor", 1);
                metrics.addProperty("mobile", false);
                metrics.addProperty("screenWidth", VIEW_W);
                metrics.addProperty("screenHeight", VIEW_H);
                send("Emulation.setDeviceMetricsOverride", metrics, null);
            } catch (Throwable t) {
                tab.ready = false;
            }
        }

        void send(String method, JsonObject params, Consumer<JsonObject> callback) {
            WebSocket socket = ws;
            if (socket == null) return;
            int id = ids.getAndIncrement();
            if (callback != null) callbacks.put(id, callback);
            JsonObject root = new JsonObject();
            root.addProperty("id", id);
            root.addProperty("method", method);
            root.add("params", params == null ? new JsonObject() : params);
            try {
                synchronized (sendLock) {
                    socket.sendText(root.toString(), true);
                }
            } catch (Throwable t) {
                callbacks.remove(id);
            }
        }

        void close() {
            WebSocket socket = ws;
            ws = null;
            try {
                if (socket != null) socket.sendClose(WebSocket.NORMAL_CLOSURE, "bye");
            } catch (Throwable ignored) {
            }
        }

        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
        }

        @Override
        public CompletableFuture<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            buffer.append(data);
            if (last) {
                String text = buffer.toString();
                buffer.setLength(0);
                try {
                    JsonObject root = JsonParser.parseString(text).getAsJsonObject();
                    if (root.has("id")) {
                        Consumer<JsonObject> cb = callbacks.remove(root.get("id").getAsInt());
                        if (cb != null) cb.accept(root);
                    }
                } catch (Throwable ignored) {
                }
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            tab.ready = false;
        }
    }
}
