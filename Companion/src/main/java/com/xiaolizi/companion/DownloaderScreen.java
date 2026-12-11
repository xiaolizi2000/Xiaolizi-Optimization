package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 下载器界面：一个链接、一个保存位置、线程数，剩下交给后台。
 *
 * <p>字段全部自绘，EditBox 只负责接收键盘和剪贴板；这样 GUI 缩放变化时
 * 输入框和面板边框不会对不上。下载状态从 {@link Downloader} 直接读，界面关掉也不会停。</p>
 */
public final class DownloaderScreen extends GlassScreen implements ImeGate.TextInputOwner {

    private EditBox urlBox;
    private EditBox nameBox;
    private EditBox dirBox;
    private EditBox shaBox;
    private int focus;
    private int threads = 8;
    private int labelW = 40;
    private String notice = "";
    private long noticeAt;
    private final Map<String, int[]> hits = new LinkedHashMap<>();

    private static String lastDir = "";
    private static int lastThreads = 8;

    public DownloaderScreen(Screen parent) {
        super(Component.literal("下载器"), parent);
    }

    @Override
    protected void init() {
        int widest = Math.max(
                Math.max(font.width(I18n.tr("链接")), font.width(I18n.tr("文件名"))),
                Math.max(font.width(I18n.tr("目录")), font.width(I18n.tr("校验"))));
        labelW = Math.min(150, Math.max(40, widest + 16));
        int x = contentX();
        int w = contentW();
        int y = listTop() + 4;
        int h = rowH();
        urlBox = box(x, y, w, "粘贴 http / https 直链", 1000);
        nameBox = box(x, y + h + 4, w, "留空则按链接自动命名", 160);
        dirBox = box(x, y + (h + 4) * 2, w, "保存目录", 500);
        shaBox = box(x, y + (h + 4) * 3, w, "SHA-256（可选）", 128);
        dirBox.setValue(lastDir == null || lastDir.isBlank() ? Downloader.defaultDir().toString() : lastDir);
        threads = lastThreads;
        focus = 0;
    }

    private EditBox box(int x, int y, int w, String hint, int max) {
        EditBox b = new EditBox(font, x + labelW, y, Math.max(20, w - labelW - 8), rowH() - 2,
                Component.literal(hint));
        b.setMaxLength(max);
        b.setBordered(false);
        b.setTextColor(Theme.ink());
        b.setHint(Component.literal(hint));
        return b;
    }

    private int rowH() {
        return listContentHeight() < 190 ? 22 : 24;
    }

    private EditBox focusedBox() {
        return switch (focus) {
            case 0 -> urlBox;
            case 1 -> nameBox;
            case 2 -> dirBox;
            default -> shaBox;
        };
    }

    private void setFocus(int i) {
        focus = Math.max(0, Math.min(3, i));
        EditBox b = focusedBox();
        if (b != null) b.setFocused(true);
    }

    // ---------------------------------------------------------------- 渲染

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        hits.clear();
        if (width < 420 || height < 240) {
            g.fill(0, 0, width, height, pick(0xF0081114, 0xFFF4F8F5));
            String a = "下载器需要更大的界面";
            String b = "按 F11 全屏，或在选项里把 GUI 缩放调小";
            g.text(font, a, (width - font.width(a)) / 2, height / 2 - 12, ink(), false);
            g.text(font, b, (width - font.width(b)) / 2, height / 2 + 4, inkSoft(), false);
            return;
        }
        // EditBox 只保留一个焦点，否则 Tab / 回车会串到别的框
        for (EditBox b : new EditBox[]{urlBox, nameBox, dirBox, shaBox}) {
            if (b != null) b.setFocused(b == focusedBox());
        }
        drawFrame(g);
        Downloader.tick();
        Downloader.Task task = Downloader.current();
        String status = task == null ? threads + "/16"
                : (task.state == Downloader.State.RUNNING ? percent(task) : stateText(task.state));

        int x = contentX();
        int w = contentW();
        drawHeader(g, "下载器", "多线程分段 · 失败重试 · 后台继续 · SHA-256", status);

        int y = listTop() + 4;
        int h = rowH();
        fieldRow(g, "链接", urlBox, "粘贴 http / https 直链", 0, x, y, w, h, mouseX, mouseY);
        y += h + 4;
        fieldRow(g, "文件名", nameBox, "留空则按链接自动命名", 1, x, y, w, h, mouseX, mouseY);
        y += h + 4;
        fieldRow(g, "目录", dirBox, "保存目录", 2, x, y, w, h, mouseX, mouseY);
        y += h + 4;
        fieldRow(g, "校验", shaBox, "SHA-256（可选）", 3, x, y, w - 78, h, mouseX, mouseY);
        threadControl(g, x + w - 74, y, 74, h);

        y += h + 6;
        int bw = Math.max(48, (w - 20) / 5);
        boolean running = task != null && task.state == Downloader.State.RUNNING;
        button(g, "start", running ? "下载中" : "开始下载", x, y, bw, 22, true, !running);
        button(g, "cancel", "取消", x + bw + 5, y, bw, 22, false, running);
        button(g, "paste", "粘贴链接", x + (bw + 5) * 2, y, bw, 22, false, !running);
        button(g, "browse", "浏览目录", x + (bw + 5) * 3, y, bw, 22, false, !running);
        button(g, "copy", "复制链接", x + (bw + 5) * 4, y, Math.max(40, w - (bw + 5) * 4), 22, false, task != null);

        int py = y + 28;
        drawProgress(g, task, x, py, w, Math.max(20, listBottom() - py - 4));

        String foot = !notice.isEmpty() && Util.getMillis() - noticeAt < 4000 ? notice
                : "下载在后台进行，关掉界面也不会中断";
        drawFooter(g, foot, task != null && task.state == Downloader.State.RUNNING ? task.speedText() : "");
    }

    private void fieldRow(GuiGraphicsExtractor g, String label, EditBox box, String hint,
                          int index, int x, int y, int w, int h, int mouseX, int mouseY) {
        boolean on = focus == index;
        Paint.roundRect(g, x, y, w, h, 7, Paint.withAlpha(Theme.field(), on ? 235 : 205));
        Paint.stroke(g, x, y, w, h, 7, on ? Paint.withAlpha(accent(), 200) : Paint.withAlpha(Theme.line(), 36));
        g.text(font, label, x + 9, y + (h - 8) / 2, Paint.withAlpha(on ? Theme.ink() : Theme.inkMuted(), fade()), false);
        String value = box == null || box.getValue() == null ? "" : box.getValue();
        int tx = x + labelW;
        int max = w - labelW - 9;
        boolean blink = (Util.getMillis() / 500) % 2 == 0;
        if (value.isEmpty()) {
            g.text(font, fit(I18n.tr(hint), max), tx, y + (h - 8) / 2, Paint.withAlpha(Theme.inkMuted(), fade()), false);
            if (on && blink) g.fill(tx, y + 4, tx + 1, y + h - 4, Paint.withAlpha(accent(), fade()));
        } else {
            String shown = fitTail(value, max);
            g.text(font, shown, tx, y + (h - 8) / 2, Paint.withAlpha(Theme.ink(), fade()), false);
            if (on && blink) {
                int cw = Math.min(max, font.width(shown));
                g.fill(tx + cw + 1, y + 4, tx + cw + 2, y + h - 4, Paint.withAlpha(accent(), fade()));
            }
        }
    }

    private void threadControl(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        Paint.roundRect(g, x, y, w, h, 7, Paint.withAlpha(Theme.field(), 205));
        Paint.stroke(g, x, y, w, h, 7, Paint.withAlpha(Theme.line(), 36));
        int cy = y + (h - 8) / 2;
        g.text(font, "-", x + 9, cy, inkSoft(), false);
        String n = String.valueOf(threads);
        g.text(font, n, x + (w - font.width(n)) / 2, cy, ink(), false);
        g.text(font, "+", x + w - 15, cy, inkSoft(), false);
        hits.put("threadMinus", new int[]{x + 3, y, 20, h});
        hits.put("threadPlus", new int[]{x + w - 22, y, 22, h});
    }

    private void drawProgress(GuiGraphicsExtractor g, Downloader.Task task, int x, int y, int w, int h) {
        if (h < 16) return;
        Paint.roundRect(g, x, y, w, h, 9, Paint.withAlpha(pick(0x101A1D, 0xE9F2ED), 34));
        int f = fade();
        if (task == null) {
            g.text(font, "等待任务", x + 12, y + 9, Paint.withAlpha(ink(), f), false);
            g.text(font, "支持 Range 的服务器会按线程数切成多段并行下载", x + 12, y + 22,
                    Paint.withAlpha(inkMuted(), f), false);
            return;
        }
        int top = y + 9;
        if (task.state == Downloader.State.RUNNING) {
            float p = task.progress();
            g.text(font, "正在下载", x + 12, top, Paint.withAlpha(ink(), f), false);
            String right = task.etaText().isEmpty() ? task.sizeText() : task.sizeText() + "  ETA " + task.etaText();
            g.text(font, right, x + w - 12 - font.width(right), top, Paint.withAlpha(inkMuted(), f), false);
            Paint.roundRect(g, x + 12, top + 14, w - 24, 7, 4, Paint.withAlpha(Theme.line(), 34));
            if (p >= 0) {
                Paint.roundRect(g, x + 12, top + 14, Math.max(2, (int) ((w - 24) * p)), 7, 4, accent());
            } else {
                int phase = (int) ((Util.getMillis() / 40) % (w - 24));
                Paint.roundRect(g, x + 12 + Math.max(0, phase - 40), top + 14, 40, 7, 4, Paint.withAlpha(accent(), 160));
            }
            String line = p >= 0
                    ? Math.round(p * 100) + "% · " + (task.activeThreads > 0 ? task.activeThreads + "T" : task.note)
                    : "大小未知 · " + (task.activeThreads > 0 ? task.activeThreads + "T" : task.note);
            g.text(font, line, x + 12, top + 24, Paint.withAlpha(accent(), f), false);
            if (h >= 42) g.text(font, task.fileName(), x + 12, top + 36, Paint.withAlpha(inkMuted(), f), false);
            return;
        }
        if (task.state == Downloader.State.DONE) {
            g.text(font, "下载完成", x + 12, top, Paint.withAlpha(greenInk(), f), false);
            g.text(font, task.sizeText(), x + w - 12 - font.width(task.sizeText()), top,
                    Paint.withAlpha(inkMuted(), f), false);
            g.text(font, fitTail(task.fileName(), w - 24), x + 12, top + 14, Paint.withAlpha(ink(), f), false);
            if (!task.shaNote.isEmpty()) {
                g.text(font, task.shaNote, x + 12, top + 26,
                        Paint.withAlpha(task.shaOk ? greenInk() : 0xFFD96B6B, f), false);
            } else if (h >= 46) {
                g.text(font, "已保存到 xiaolizi-downloads", x + 12, top + 26, Paint.withAlpha(inkMuted(), f), false);
            }
            return;
        }
        if (task.state == Downloader.State.CANCELLED) {
            g.text(font, "已取消", x + 12, top, Paint.withAlpha(inkMuted(), f), false);
            g.text(font, task.fileName(), x + 12, top + 14, Paint.withAlpha(inkSoft(), f), false);
            return;
        }
        g.text(font, "下载失败", x + 12, top, Paint.withAlpha(0xFFD96B6B, f), false);
        g.text(font, fit(task.error, w - 24), x + 12, top + 14, Paint.withAlpha(inkSoft(), f), false);
        g.text(font, fitTail(task.url, w - 24), x + 12, top + 26, Paint.withAlpha(inkMuted(), f), false);
    }

    private void button(GuiGraphicsExtractor g, String id, String label, int x, int y, int w, int h,
                        boolean primary, boolean enabled) {
        int bg = primary && enabled ? Paint.withAlpha(accent(), 220)
                : Paint.withAlpha(pick(0x203035, 0xDDE7E2), enabled ? 0x88 : 0x44);
        Paint.roundRect(g, x, y, w, h, 6, bg);
        Paint.stroke(g, x, y, w, h, 6, primary && enabled ? Paint.withAlpha(accent(), 230)
                : Paint.withAlpha(Theme.line(), 48));
        int color = primary && enabled ? 0xFF071713 : (enabled ? ink() : inkMuted());
        String text = fit(I18n.tr(label), w - 8);
        g.text(font, text, x + (w - font.width(text)) / 2, y + (h - 8) / 2 + 1,
                Paint.withAlpha(color, fade()), false);
        if (enabled) hits.put(id, new int[]{x, y, w, h});
    }

    // ---------------------------------------------------------------- 交互

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        if (!Clicks.isLeft(event)) return super.mouseClicked(event, doubleClick);
        String hit0 = hitAt(event.x(), event.y());
        if ("threadMinus".equals(hit0) || "threadPlus".equals(hit0)) {
            threads = "threadMinus".equals(hit0)
                    ? Math.max(Downloader.MIN_THREADS, threads - 1)
                    : Math.min(Downloader.MAX_THREADS, threads + 1);
            lastThreads = threads;
            return true;
        }
        int x = contentX();
        int y = listTop() + 4;
        int h = rowH();
        if (event.y() >= y && event.y() < y + h) {
            setFocus(0);
            return true;
        }
        if (event.y() >= y + h + 4 && event.y() < y + (h + 4) * 2) {
            setFocus(1);
            return true;
        }
        if (event.y() >= y + (h + 4) * 2 && event.y() < y + (h + 4) * 2 + h) {
            setFocus(2);
            return true;
        }
        if (event.y() >= y + (h + 4) * 3 && event.y() < y + (h + 4) * 3 + h) {
            setFocus(3);
            return true;
        }
        String hit = hitAt(event.x(), event.y());
        if (hit == null) return true;
        switch (hit) {
            case "threadMinus" -> {
                threads = Math.max(Downloader.MIN_THREADS, threads - 1);
                lastThreads = threads;
            }
            case "threadPlus" -> {
                threads = Math.min(Downloader.MAX_THREADS, threads + 1);
                lastThreads = threads;
            }
            case "start" -> startDownload();
            case "cancel" -> Downloader.cancel();
            case "paste" -> pasteLink();
            case "browse" -> browseDir();
            case "copy" -> {
                Downloader.Task t = Downloader.current();
                if (t != null && Minecraft.getInstance().keyboardHandler != null) {
                    Minecraft.getInstance().keyboardHandler.setClipboard(t.url);
                    note("已复制链接");
                }
            }
            default -> {
            }
        }
        return true;
    }

    private void startDownload() {
        String url = value(urlBox);
        if (url.isEmpty()) {
            note("先粘贴下载链接");
            return;
        }
        String name = value(nameBox);
        String sha = value(shaBox);
        Path dir;
        try {
            String d = value(dirBox).trim();
            if (d.isEmpty()) d = Downloader.defaultDir().toString();
            dir = Path.of(d);
            if (!dir.isAbsolute()) dir = Minecraft.getInstance().gameDirectory.toPath().resolve(dir);
            if (Files.isRegularFile(dir)) {
                note("保存目录是一个文件");
                return;
            }
        } catch (Throwable e) {
            note("目录路径不对：" + e.getMessage());
            return;
        }
        try {
            lastDir = dir.toString();
            lastThreads = threads;
            Downloader.start(url, dir, name, threads, sha);
            note("已加入后台下载");
            noticeAt = Util.getMillis();
        } catch (Throwable e) {
            note(e.getMessage() == null ? "无法开始下载" : e.getMessage());
        }
    }

    private void pasteLink() {
        try {
            Minecraft mc = Minecraft.getInstance();
            String clip = mc.keyboardHandler == null ? "" : mc.keyboardHandler.getClipboard();
            if (clip == null || clip.isBlank()) {
                note("剪贴板为空");
                return;
            }
            String first = clip.trim().split("\\R")[0].trim();
            if (urlBox != null) {
                urlBox.setValue(first);
                setFocus(0);
                if (nameBox != null && nameBox.getValue().isBlank()) {
                    nameBox.setValue(autoName(first));
                }
            }
            note("已从剪贴板粘贴");
        } catch (Throwable e) {
            note("读取剪贴板失败");
        }
    }

    private static String autoName(String url) {
        try {
            String path = java.net.URI.create(url).getPath();
            if (path == null) return "";
            int slash = path.lastIndexOf('/');
            String n = slash >= 0 ? path.substring(slash + 1) : path;
            if (n.isBlank()) return "";
            n = java.net.URLDecoder.decode(n, java.nio.charset.StandardCharsets.UTF_8);
            String low = n.toLowerCase(java.util.Locale.ROOT);
            if (low.endsWith(".mp4") || low.endsWith(".zip") || low.endsWith(".jar") || low.endsWith(".png")
                    || low.endsWith(".jpg") || low.endsWith(".mp3") || low.endsWith(".json")) return n;
            return "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    private void browseDir() {
        try {
            String d = value(dirBox).trim();
            Path p = Path.of(d.isEmpty() ? Downloader.defaultDir().toString() : d);
            if (!p.isAbsolute()) p = Minecraft.getInstance().gameDirectory.toPath().resolve(p);
            if (Files.isDirectory(p)) {
                Minecraft.getInstance().setScreenAndShow(new FileBrowserScreen(this, p.toFile()));
            } else {
                note("目录还不存在，下载时会自动创建");
            }
        } catch (Throwable e) {
            note("目录路径不对");
        }
    }

    private void note(String text) {
        notice = text == null ? "" : text;
        noticeAt = Util.getMillis();
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == 256) {
            onClose();
            return true;
        }
        if (event.key() == 257) {
            startDownload();
            return true;
        }
        if (event.key() == 258) {
            setFocus((focus + 1) % 4);
            return true;
        }
        EditBox box = focusedBox();
        if (box != null && box.keyPressed(event)) return true;
        return super.keyPressed(event);
    }

    @Override
    public boolean wantsTextInput() {
        return focusedBox() != null;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        EditBox box = focusedBox();
        return box != null && box.charTyped(event);
    }

    private String hitAt(double mx, double my) {
        String out = null;
        for (Map.Entry<String, int[]> e : hits.entrySet()) {
            int[] r = e.getValue();
            if (mx >= r[0] && mx <= r[0] + r[2] && my >= r[1] && my <= r[1] + r[3]) out = e.getKey();
        }
        return out;
    }

    // ---------------------------------------------------------------- 小工具

    private String value(EditBox b) {
        return b == null || b.getValue() == null ? "" : b.getValue().trim();
    }

    private String stateText(Downloader.State s) {
        return switch (s) {
            case RUNNING -> "下载中";
            case DONE -> "已完成";
            case FAILED -> "失败";
            case CANCELLED -> "已取消";
        };
    }

    private String percent(Downloader.Task t) {
        float p = t.progress();
        return p < 0 ? "下载中" : Math.round(p * 100) + "%";
    }

    private int pick(int dark, int light) {
        return Theme.pick(dark, light);
    }

    private int ink() {
        return Theme.ink();
    }

    private int inkSoft() {
        return Theme.inkSoft();
    }

    private int inkMuted() {
        return Theme.inkMuted();
    }

    private int greenInk() {
        return Theme.pick(0x8FE7BF, 0x147A52);
    }

    private String fit(String s, int maxW) {
        if (s == null) return "";
        if (font.width(s) <= maxW) return s;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            if (font.width(b.toString() + s.charAt(i) + "…") > maxW) break;
            b.append(s.charAt(i));
        }
        return b + "…";
    }

    private String fitTail(String s, int maxW) {
        if (s == null) return "";
        if (font.width(s) <= maxW) return s;
        String out = s;
        while (out.length() > 1 && font.width("…" + out.substring(1)) > maxW) out = out.substring(1);
        return "…" + out;
    }
}
