package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 游戏内的联机面板：不离开游戏就能把陶瓦联机叫起来。
 *
 * <p>陶瓦（Terracotta）本身是独立程序，模组能做的是"替玩家跑腿"：
 * 找到它 → 启动它 → 把房间码复制到剪贴板 → 房间开好后直接从游戏里连过去。
 * 找不到时这里会给出明确提示，而不是让玩家去翻启动器菜单。</p>
 */
public final class LanScreen extends Screen implements ImeGate.TextInputOwner {

    private static final int CARD_H = 196;
    private static final String[] BUTTONS = {"下载陶瓦", "复制房间码", "直连", "粘贴", "打开文件夹"};
    /** 陶瓦官方发布页：玩家不用自己找 jar/exe，点一下自动装到游戏目录。 */
    private static final String TERRACOTTA_URL = "https://github.com/burningtnt/Terracotta/releases/latest";

    private final Screen parent;
    /** 自检用：debug.screen=lan-dl 打开后自动点一次「下载陶瓦」，只跑一次。 */
    public static boolean autoDownloadOnce;
    private final StringBuilder input = new StringBuilder();
    private boolean focused = false;
    private String status = "";
    private int statusColor = 0x9FB3AC;
    private final long openedAt = Util.getMillis();
    private File terracotta;
    /** 全屏模糊只做一次：每帧一次高斯在软渲染下等于卡死。 */
    private boolean blurred;

    public LanScreen(Screen parent) {
        super(Component.literal("联机"));
        this.parent = parent;
        this.terracotta = findTerracotta();
        String last = CompanionConfig.lastRoomCode();
        if (last != null) this.input.append(last);
        this.status = terracotta != null
                ? "已找到陶瓦：" + terracotta.getName()
                : "未安装 Terracotta";
    }

    // ------------------------------------------------------------ 查找

    private static File findTerracotta() {
        try {
            String configured = CompanionConfig.terracottaPath();
            if (configured != null && !configured.isBlank()) {
                File f = new File(configured.trim());
                if (f.isFile()) return f;
            }
        } catch (Throwable ignored) {
        }
        List<File> roots = new ArrayList<>();
        try {
            File gd = Minecraft.getInstance().gameDirectory;
            roots.add(new File(gd, "Terracotta"));
            roots.add(new File(gd, "XiaoliziLauncher"));
            if (gd.getParentFile() != null) {
                roots.add(new File(gd.getParentFile(), "Terracotta"));
                roots.add(new File(gd.getParentFile(), "XiaoliziLauncher"));
            }
        } catch (Throwable ignored) {
        }
        String appData = System.getenv("APPDATA");
        if (appData != null) roots.add(new File(appData, "XiaoliziLauncher"));
        String home = System.getProperty("user.home");
        if (home != null) {
            roots.add(new File(home, "Desktop"));
            roots.add(new File(home, "Downloads"));
        }
        for (File root : roots) {
            File found = scan(root, 0, 3);
            if (found != null) return found;
        }
        return null;
    }

    private static File scan(File dir, int depth, int maxDepth) {
        if (dir == null || depth > maxDepth || !dir.isDirectory()) return null;
        File[] files = dir.listFiles();
        if (files == null) return null;
        for (File f : files) {
            String n = f.getName().toLowerCase();
            if (f.isFile() && n.startsWith("terracotta") && n.endsWith(".exe")) return f;
        }
        for (File f : files) {
            if (f.isDirectory()) {
                File found = scan(f, depth + 1, maxDepth);
                if (found != null) return found;
            }
        }
        return null;
    }

    // ------------------------------------------------------------ 动作

    private void launchTerracotta() {
        if (terracotta == null) terracotta = findTerracotta();
        if (terracotta == null) {
            installOrLaunch();
            return;
        }
        try {
            new ProcessBuilder(terracotta.getAbsolutePath())
                    .directory(terracotta.getParentFile())
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.appendTo(new File(terracotta.getParentFile(), "terracotta.log")))
                    .start();
            setStatus("Terracotta 已启动，建房后自动读取房间码。", 0x4ADE80);
            watchLog(new File(terracotta.getParentFile(), "terracotta.log"));
        } catch (Throwable ex) {
            setStatus("启动失败：" + ex.getMessage(), 0xE57373);
        }
    }

    /**
     * 一颗按钮包办"装 → 启动"：
     * 已经装了就直接启动；没装但下载目录里有陶瓦压缩包就地解压安装；都没有就打开下载页。
     * 玩家不需要自己往哪个文件夹里放东西。
     */
    private void installOrLaunch() {
        if (terracotta == null) terracotta = findTerracotta();
        if (terracotta != null) {
            launchTerracotta();
            return;
        }
        File zip = findDownloadedPackage();
        if (zip != null) {
            installFrom(zip);
            return;
        }
        if (TerracottaDownload.running()) {
            setStatus("正在下载，请勿重复操作。", 0x8FA79E);
            return;
        }
        startDownload();
    }

    /** 游戏里直接下：带进度条，慢的话自动换加速线路。 */
    private void startDownload() {
        setStatus("正在获取最新版本并选择可用线路…", 0x8FA79E);
        File dir = new File(Minecraft.getInstance().gameDirectory, "Terracotta");
        TerracottaDownload.start(dir,
                zip -> Minecraft.getInstance().execute(() -> installFrom(zip)),
                msg -> Minecraft.getInstance().execute(() -> setStatus(msg, 0xE0A23C)));
    }

    private static File findDownloadedPackage() {
        String home = System.getProperty("user.home");
        if (home == null) return null;
        for (String name : new String[]{"Downloads", "下载", "Desktop", "桌面"}) {
            File dir = new File(home, name);
            if (!dir.isDirectory()) continue;
            File[] files = dir.listFiles();
            if (files == null) continue;
            for (File f : files) {
                String n = f.getName().toLowerCase();
                if (n.startsWith("terracotta") && (n.endsWith(".zip") || n.endsWith(".tar.gz") || n.endsWith(".tgz"))) return f;
            }
        }
        return null;
    }

    private void installFrom(File zip) {
        File target = new File(Minecraft.getInstance().gameDirectory, "Terracotta");
        setStatus("正在解压 " + zip.getName() + " …", 0x8FA79E);
        Thread th = new Thread(() -> {
            String err = null;
            try {
                String n = zip.getName().toLowerCase();
                if (n.endsWith(".tar.gz") || n.endsWith(".tgz")) {
                    untarGz(zip, target);
                } else {
                    unzipInto(zip, target);
                }
            } catch (Throwable ex) {
                err = ex.getMessage() == null ? ex.toString() : ex.getMessage();
            }
            final String e = err;
            Minecraft.getInstance().execute(() -> {
                if (e != null) {
                    setStatus("解压失败：" + e, 0xE57373);
                    return;
                }
                terracotta = findTerracotta();
                if (terracotta != null) {
                    setStatus("陶瓦已装好：" + terracotta.getName() + "，再次点击「下载陶瓦」即可启动", 0x4ADE80);
                } else {
                    setStatus("解压完成但未找到 terracotta.exe，安装包结构可能异常", 0xE0A23C);
                }
            });
        }, "xl-terracotta-install");
        th.setDaemon(true);
        th.start();
    }

    private static void unzipInto(File zip, File target) throws java.io.IOException {
        String root = target.getCanonicalPath();
        if (!target.isDirectory() && !target.mkdirs()) throw new java.io.IOException("建不了目录 " + target);
        try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(
                new java.io.BufferedInputStream(new java.io.FileInputStream(zip)))) {
            java.util.zip.ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                File out = new File(target, entry.getName());
                // 防 zip 里带 ../ 跑到别处
                if (!out.getCanonicalPath().startsWith(root)) continue;
                if (entry.isDirectory()) {
                    out.mkdirs();
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null) parent.mkdirs();
                try (java.io.FileOutputStream fo = new java.io.FileOutputStream(out)) {
                    in.transferTo(fo);
                }
            }
        }
    }

    /**
     * 解 .tar.gz（陶瓦官方就发这个格式）。自己按 tar 的 512 字节头解析，
     * 不依赖系统有没有 tar 命令，也不用引第三方库。
     */
    private static void untarGz(File tgz, File target) throws java.io.IOException {
        String root = target.getCanonicalPath();
        if (!target.isDirectory() && !target.mkdirs()) throw new java.io.IOException("建不了目录 " + target);
        try (java.util.zip.GZIPInputStream gz = new java.util.zip.GZIPInputStream(
                new java.io.BufferedInputStream(new java.io.FileInputStream(tgz), 64 * 1024))) {
            byte[] head = new byte[512];
            while (true) {
                int got = gz.readNBytes(head, 0, 512);
                if (got < 512) break;
                boolean blank = true;
                for (byte b : head) {
                    if (b != 0) {
                        blank = false;
                        break;
                    }
                }
                if (blank) break;
                String name = tarString(head, 0, 100);
                String prefix = tarString(head, 345, 155);
                long size = tarOctal(head, 124, 12);
                char type = (char) (head[156] & 0xFF);
                String full = prefix.isEmpty() ? name : prefix + "/" + name;
                long padded = size + ((512 - (size % 512)) % 512);
                if (full.isEmpty() || full.contains("..")) {
                    skipFully(gz, padded);
                    continue;
                }
                File out = new File(target, full);
                if (!out.getCanonicalPath().startsWith(root)) {
                    skipFully(gz, padded);
                    continue;
                }
                if (type == '5') {
                    out.mkdirs();
                    skipFully(gz, padded);
                    continue;
                }
                if (type == '0' || type == 0 || type == '7') {
                    File parent = out.getParentFile();
                    if (parent != null) parent.mkdirs();
                    try (java.io.FileOutputStream fo = new java.io.FileOutputStream(out)) {
                        long left = size;
                        byte[] buf = new byte[32 * 1024];
                        while (left > 0) {
                            int n = gz.read(buf, 0, (int) Math.min(buf.length, left));
                            if (n < 0) break;
                            fo.write(buf, 0, n);
                            left -= n;
                        }
                    }
                    skipFully(gz, padded - size);
                    continue;
                }
                skipFully(gz, padded);
            }
        }
    }

    private static String tarString(byte[] head, int off, int len) {
        int end = off;
        while (end < off + len && head[end] != 0) end++;
        return new String(head, off, end - off, java.nio.charset.StandardCharsets.UTF_8);
    }

    private static long tarOctal(byte[] head, int off, int len) {
        long v = 0;
        for (int i = off; i < off + len; i++) {
            byte b = head[i];
            if (b == 0 || b == ' ') continue;
            if (b < '0' || b > '7') break;
            v = v * 8 + (b - '0');
        }
        return v;
    }

    private static void skipFully(java.io.InputStream in, long n) throws java.io.IOException {
        long left = n;
        byte[] buf = new byte[8192];
        while (left > 0) {
            long skipped = in.skip(left);
            if (skipped > 0) {
                left -= skipped;
                continue;
            }
            int n2 = in.read(buf, 0, (int) Math.min(buf.length, left));
            if (n2 < 0) return;
            left -= n2;
        }
    }

    private void openDownloadPage() {
        try {
            if (java.awt.Desktop.isDesktopSupported()) {
                java.awt.Desktop.getDesktop().browse(new java.net.URI(TERRACOTTA_URL));
                setStatus("已打开 Terracotta 下载页，下载完成后再次点击「下载陶瓦」即可安装。", 0x4ADE80);
            } else {
                setStatus("下载地址：" + TERRACOTTA_URL, 0xE0A23C);
            }
        } catch (Throwable ex) {
            setStatus("无法打开浏览器，请手动访问：" + TERRACOTTA_URL, 0xE0A23C);
        }
    }

    private void copyCode() {
        String text = input.toString().trim();
        if (text.isEmpty()) {
            setStatus("请输入房间码，或选择“粘贴”读取剪贴板内容。", 0xE0A23C);
            return;
        }
        CompanionConfig.setLastRoomCode(text);
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
            setStatus("房间码已复制：" + text, 0x4ADE80);
        } catch (Throwable ex) {
            setStatus("剪贴板不可用，房间码已写入配置：" + text, 0xE0A23C);
        }
    }

    private void pasteFromClipboard() {
        try {
            Object data = Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
            if (data instanceof String s && !s.isBlank()) {
                input.setLength(0);
                input.append(s.trim());
                setStatus("已粘贴：" + s.trim(), 0x4ADE80);
            } else {
                setStatus("剪贴板中没有文本。", 0xE0A23C);
            }
        } catch (Throwable ex) {
            setStatus("读取剪贴板失败：" + ex.getMessage(), 0xE57373);
        }
    }

    private void connect() {
        String text = input.toString().trim();
        if (!ServerAddress.isValidAddress(text)) {
            setStatus("直连地址格式为 host:port，例如 127.0.0.1:25565。", 0xE0A23C);
            return;
        }
        try {
            ServerData data = new ServerData("陶瓦房间", text, ServerData.Type.OTHER);
            ConnectScreen.startConnecting(this, Minecraft.getInstance(),
                    ServerAddress.parseString(text), data, false, null);
            setStatus("正在连接 " + text, 0x4ADE80);
        } catch (Throwable ex) {
            setStatus("连接失败：" + ex.getMessage(), 0xE57373);
        }
    }

    /**
     * 陶瓦把房间信息写在 terracotta.log 里，启动后盯一会儿新写的内容：
     * 有端口就填成 127.0.0.1:端口（直接能连），只有房间码就填房间码。
     */
    private void watchLog(File log) {
        final long start = log.isFile() ? log.length() : 0;
        Thread th = new Thread(() -> {
            for (int i = 0; i < 60; i++) {
                try {
                    Thread.sleep(500);
                } catch (InterruptedException e) {
                    return;
                }
                try {
                    if (!log.isFile() || log.length() <= start) continue;
                    String all = java.nio.file.Files.readString(log.toPath(),
                            java.nio.charset.StandardCharsets.UTF_8);
                    String tail = all.length() > start ? all.substring((int) start) : all;
                    String port = grab(tail, "(?i)(?:port|端口)\\s*[:：=]?\\s*(\\d{2,5})");
                    String code = grab(tail, "(?i)(?:room\\s*code|房间码|code)\\s*[:：=]?\\s*([A-Za-z0-9]{4,16})");
                    String fill = port != null ? "127.0.0.1:" + port : code;
                    if (fill == null) continue;
                    final String value = fill;
                    Minecraft.getInstance().execute(() -> {
                        input.setLength(0);
                        input.append(value);
                        setStatus("已从陶瓦日志读到：" + value, 0x4ADE80);
                    });
                    return;
                } catch (Throwable ignored) {
                }
            }
        }, "xl-terracotta-log");
        th.setDaemon(true);
        th.start();
    }

    private static String grab(String text, String regex) {
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile(regex).matcher(text);
            return m.find() ? m.group(1) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 在系统文件管理器里打开陶瓦所在目录（没装就退到游戏目录下的 Terracotta）。 */
    private void openTerracottaFolder() {
        if (terracotta == null) terracotta = findTerracotta();
        File dir = terracotta != null ? terracotta.getParentFile() : null;
        if (dir == null || !dir.isDirectory()) {
            dir = new File(Minecraft.getInstance().gameDirectory, "Terracotta");
        }
        if (!dir.isDirectory()) dir = Minecraft.getInstance().gameDirectory;
        String err = FileUtil.openInSystem(dir) ? null : "系统未能打开该路径";
        if (err == null) {
            setStatus("已打开文件夹：" + dir.getAbsolutePath(), 0x4ADE80);
        } else {
            setStatus("无法打开文件夹：" + err, 0xE0A23C);
        }
    }

    private void setStatus(String text, int color) {
        this.status = text;
        this.statusColor = color;
    }

    // ------------------------------------------------------------ 布局（全部相对卡片算，小窗口也不挤）

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int cardW() {
        return Math.min(this.width - 32, 400);
    }

    private int cardX() {
        return (this.width - cardW()) / 2;
    }

    private int cardY() {
        return Math.max(12, (this.height - CARD_H) / 2);
    }

    private int inputY() {
        return cardY() + 56;
    }

    private int inputW() {
        return cardW() - 44;
    }

    private int buttonW() {
        return (inputW() - 32) / BUTTONS.length;
    }

    private int buttonY() {
        return inputY() + 30;
    }

    private int buttonX(int index) {
        return cardX() + 22 + index * (buttonW() + 8);
    }

    private boolean inBox(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    // ------------------------------------------------------------ 渲染

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        if (autoDownloadOnce) {
            autoDownloadOnce = false;
            startDownload();
        }
        if (!blurred && !Quality.soft()) {
            blurred = true;
            try {
                g.blurBeforeThisStratum();
            } catch (Throwable ignored) {
            }
        }
        int accent = LauncherInfo.accentColor();
        float t = Paint.easeOut((Util.getMillis() - openedAt) / 200f);
        int fade = (int) (255 * t);
        int w = cardW();
        int x = cardX();
        int y = cardY();

        Glass.backdrop(g, this.width, this.height, t);
        Glass.panel(g, x, y, w, CARD_H, 16, accent, t);

        boolean light = Theme.light();
        g.text(font, "联机服务，Terracotta", x + 22, y + 18, Paint.withAlpha(Theme.ink(), fade), false);
        g.text(font, "启动服务、复制房间码或直接连接", x + 22, y + 33, Paint.withAlpha(Theme.inkSoft(), fade), false);

        int ix = x + 22;
        int iy = inputY();
        Paint.roundRect(g, ix, iy, inputW(), 22, 7, light
                ? Paint.withAlpha(0xFFFFFF, Math.round((focused ? 235 : 190) * t))
                : Paint.withAlpha(0xFFFFFF, (int) ((focused ? 26 : 14) * t)));
        if (light) Paint.stroke(g, ix, iy, inputW(), 22, 7, Paint.withAlpha(Theme.line(), (int) ((focused ? 70 : 25) * t)));
        if (focused) Paint.roundRect(g, ix, iy + 21, inputW(), 1, 1, Paint.withAlpha(accent, 200));
        String text = input.toString();
        String shown = text.isEmpty() ? "房间码 或 127.0.0.1:25565" : text;
        g.text(font, shown, ix + 8, iy + 7, Paint.withAlpha(text.isEmpty() ? Theme.inkMuted() : Theme.ink(), fade), false);
        if (focused && (Util.getMillis() / 500) % 2 == 0) {
            int caretX = ix + 8 + font.width(text);
            g.fill(caretX + 1, iy + 6, caretX + 2, iy + 17, Paint.withAlpha(accent, fade));
        }

        for (int i = 0; i < BUTTONS.length; i++) {
            int bx = buttonX(i);
            int by = buttonY();
            boolean hover = inBox(mouseX, mouseY, bx, by, buttonW(), 20);
            Paint.roundRect(g, bx, by, buttonW(), 20, 8, light
                    ? Paint.withAlpha(hover ? 0xD7E5DE : 0xE6EFEA, Math.round(240 * t))
                    : Paint.withAlpha(0xFFFFFF, (int) ((hover ? 34 : 18) * t)));
            if (light) Paint.stroke(g, bx, by, buttonW(), 20, 8, Paint.withAlpha(Theme.line(), 24));
            String label = i == 0
                    ? (TerracottaDownload.running() ? "下载中…" : (terracotta != null ? "启动陶瓦" : BUTTONS[i]))
                    : BUTTONS[i];
            g.text(font, label, bx + (buttonW() - font.width(label)) / 2, by + 6,
                    Paint.withAlpha(hover ? Theme.ink() : Theme.inkSoft(), fade), false);
        }

        int sy = buttonY() + 34;
        // 下载中：进度条 + 已下/总量 + 速度 + 当前线路
        if (TerracottaDownload.running()) {
            int bx = x + 22;
            int by = buttonY() + 28;
            int bw = inputW();
            Paint.roundRect(g, bx, by, bw, 8, 4, light
                    ? Paint.withAlpha(Theme.line(), (int) (18 * t))
                    : Paint.withAlpha(0xFFFFFF, (int) (18 * t)));
            float pr = TerracottaDownload.progress();
            int barColor = Paint.withAlpha(accent, (int) (230 * t));
            if (pr >= 0) {
                int fw = Math.max(2, Math.round(bw * pr));
                Paint.roundRect(g, bx, by, Math.min(bw, fw), 8, 4, barColor);
            } else {
                // 总大小还不知道：跑一条来回扫的光条，避免看着像卡死
                int fw = Math.max(30, bw / 5);
                int span = bw - fw;
                int off = span <= 0 ? 0 : (int) ((Util.getMillis() / 6) % (span * 2));
                if (off > span) off = span * 2 - off;
                Paint.roundRect(g, bx + off, by, fw, 8, 4, barColor);
            }
            StringBuilder info = new StringBuilder();
            if (pr >= 0) info.append((int) (pr * 100)).append("%  ");
            info.append(TerracottaDownload.sizeText());
            String sp = TerracottaDownload.speedText();
            if (!sp.isEmpty()) info.append(" ， ").append(sp);
            String via = TerracottaDownload.via();
            if (!via.isEmpty()) info.append(" ， ").append(via);
            g.text(font, info.toString(), bx, by + 12, Paint.withAlpha(Theme.inkMuted(), fade), false);
            sy = by + 28;
        }
        for (String line : wrap(status, inputW())) {
            if (sy > y + CARD_H - 34) break;
            g.text(font, line, x + 22, sy, Paint.withAlpha(light
                    ? Paint.mix(statusColor & 0xFFFFFF, 0x000000, 0.45f) : statusColor, fade), false);
            sy += 11;
        }

        String path = terracotta == null ? "未安装，点击「下载陶瓦」安装到游戏目录" : terracotta.getAbsolutePath();
        g.text(font, shorten(path, inputW()), x + 22, y + CARD_H - 20, Paint.withAlpha(Theme.inkMuted(), fade), false);
    }

    private String shorten(String s, int max) {
        if (s == null) return "";
        if (font.width(s) <= max) return s;
        String cut = s;
        while (font.width(cut) > max - 8 && cut.length() > 4) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut + "...";
    }

    private List<String> wrap(String text, int maxWidth) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            line.append(text.charAt(i));
            if (font.width(line.toString()) > maxWidth) {
                out.add(line.toString());
                line.setLength(0);
            }
        }
        if (line.length() > 0) out.add(line.toString());
        return out;
    }

    // ------------------------------------------------------------ 交互

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        if (!Clicks.isLeft(event)) return super.mouseClicked(event, doubleClick);
        int mx = (int) event.x();
        int my = (int) event.y();
        if (inBox(mx, my, cardX() + 22, inputY(), inputW(), 22)) {
            focused = true;
            return true;
        }
        focused = false;
        for (int i = 0; i < BUTTONS.length; i++) {
            if (inBox(mx, my, buttonX(i), buttonY(), buttonW(), 20)) {
                switch (i) {
                    case 0 -> installOrLaunch();
                    case 1 -> copyCode();
                    case 2 -> connect();
                    case 3 -> pasteFromClipboard();
                    default -> openTerracottaFolder();
                }
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean wantsTextInput() {
        return focused;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (!focused) return super.charTyped(event);
        if (!event.isAllowedChatCharacter()) return super.charTyped(event);
        if (input.length() < 64) input.append(event.codepointAsString());
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (!focused) return super.keyPressed(event);
        int key = event.key();
        if (key == 259) {
            if (input.length() > 0) input.setLength(input.length() - 1);
            return true;
        }
        if (key == 257 || key == 335) {
            connect();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        CompanionConfig.setLastRoomCode(input.toString().trim());
        Minecraft.getInstance().setScreenAndShow(parent);
    }
}



