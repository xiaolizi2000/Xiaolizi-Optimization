package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 内置文件管理器：在游戏里直接翻文件夹，不用切出去。
 *
 * <p>三件最常用的事：</p>
 * <ul>
 *   <li>从音乐卡片一键进 xiaolizi/music 文件夹，看到 mp3 点一下就播；</li>
 *   <li>把 mp3 从资源管理器拖进游戏窗口 —— 直接复制到当前文件夹（同名自动改名，不覆盖）；</li>
 *   <li>一键跳到 Terracotta 目录，或者干脆交给系统资源管理器打开。</li>
 * </ul>
 *
 * <p>列表和指令大全同一套骨架：左键点行、滚轮翻、右侧滚动条能拖、上下键 / PgUp / PgDn 也能翻。</p>
 */
public final class FileBrowserScreen extends GlassScreen {

    private static final int ROW_H = 22;
    private static final String[] CHIPS = {"上一级", "音乐", "陶瓦", "游戏目录", "磁盘", "选文件"};

    private record Entry(File file, boolean dir) {
    }

    private final List<Entry> rows = new ArrayList<>();
    private final ScrollBar bar = new ScrollBar();
    private File dir;
    private double scroll;
    private String notice = "";
    private long noticeAt;
    private boolean forever;
    /** 自检用：打开后自动点一次第一首 mp3（debug.screen=files-music-auto）。 */
    static boolean autoPlayOnce;

    public FileBrowserScreen(Screen parent, File dir) {
        super(Component.literal("文件"), parent);
        this.dir = dir == null ? Minecraft.getInstance().gameDirectory : dir;
        refresh();
    }

    // ------------------------------------------------------------ 目录

    private void refresh() {
        rows.clear();
        scroll = 0;
        if (dir == null || !dir.isDirectory()) {
            notice = "无法打开：" + (dir == null ? "?" : dir.getName());
            noticeAt = Util.getMillis();
            return;
        }
        File[] fs = dir.listFiles();
        if (fs == null) {
            notice = "无读取权限";
            noticeAt = Util.getMillis();
            return;
        }
        List<Entry> dirs = new ArrayList<>();
        List<Entry> files = new ArrayList<>();
        for (File f : fs) {
            if (f.getName().startsWith(".")) continue;
            (f.isDirectory() ? dirs : files).add(new Entry(f, f.isDirectory()));
        }
        Comparator<Entry> byName = Comparator.comparing(e -> e.file().getName().toLowerCase(Locale.ROOT));
        dirs.sort(byName);
        files.sort(byName);
        rows.addAll(dirs);
        rows.addAll(files);
    }

    private void go(File target) {
        if (target == null) return;   // 磁盘根目录再往上：什么都不做
        if (!target.isDirectory()) {
            note("路径不存在");
            return;
        }
        dir = target;
        menu = null;
        refresh();
    }

    private void note(String text) {
        notice = text;
        noticeAt = Util.getMillis();
        forever = false;
    }

    /** 一直挂在底部（自检用，免得跑完 4 秒就看不见了）。 */
    private void noteSticky(String text) {
        notice = text;
        noticeAt = Util.getMillis();
        forever = true;
    }

    private boolean isMusicDir() {
        try {
            return dir != null && dir.getCanonicalPath().equals(MusicPlayer.folder().getCanonicalPath());
        } catch (Throwable ignored) {
            return false;
        }
    }

    // ------------------------------------------------------------ 布局

    @Override
    protected int listTop() {
        // 上面让出一行小按钮
        return super.listTop() + 20;
    }

    private int viewH() {
        return Math.max(20, listBottom() - listTop());
    }

    private double maxScroll() {
        return Math.max(0, rows.size() * ROW_H - viewH());
    }

    private int chipsY() {
        return super.listTop() + 2;
    }

    private int chipW(int i) {
        return font.width(CHIPS[i]) + 12;
    }

    private int chipAt(double mx, double my) {
        int y = chipsY();
        if (my < y - 1 || my > y + 15) return -1;
        int x = contentX();
        for (int i = 0; i < CHIPS.length; i++) {
            int w = chipW(i);
            if (mx >= x && mx <= x + w) return i;
            x += w + 4;
        }
        return -1;
    }

    private void clickChip(int i, double mx, double my) {
        switch (i) {
            case 0 -> go(dir == null ? null : dir.getParentFile());
            case 1 -> go(MusicPlayer.folder());
            case 2 -> go(new File(Minecraft.getInstance().gameDirectory, "Terracotta"));
            case 3 -> go(Minecraft.getInstance().gameDirectory);
            case 4 -> openRoots(mx, my);
            case 5 -> {
                noteSticky("正在打开选择框…");
                MusicPicker.open(f -> {
                    forever = false;
                    if (f == null) {
                        String err = MusicPicker.lastError();
                        note(err == null ? "未选择文件" : err);
                    } else if (MusicPlayer.playExternal(f)) {
                        note("试听：" + f.getName());
                    } else {
                        note("仅支持 mp3 文件");
                    }
                });
            }
            default -> {
                if (FileUtil.openInSystem(dir)) note("已用系统资源管理器打开");
                else note("系统未响应");
            }
        }
    }

    // ------------------------------------------------------------ 右键菜单 / 盘符菜单

    private String[] menu;
    private File[] menuTargets;
    private int menuX;
    private int menuY;
    private int menuW;

    /** 右键某个文件/文件夹：设音乐目录、交给系统打开。 */
    private void openMenu(File target, double mx, double my) {
        if (target == null) return;
        String[] items = target.isDirectory()
                ? new String[]{"设为音乐文件夹", "用系统打开"}
                : new String[]{"用系统打开"};
        showMenu(items, new File[]{target, target}, mx, my);
    }

    /** 「磁盘」：把机器上的所有盘列出来，一个都别漏。 */
    private void openRoots(double mx, double my) {
        File[] roots;
        try {
            roots = File.listRoots();
        } catch (Throwable t) {
            roots = null;
        }
        if (roots == null || roots.length == 0) {
            note("没有可用的磁盘");
            return;
        }
        List<File> list = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (File r : roots) {
            if (r == null) continue;
            String p = r.getPath();
            if (p == null || p.isBlank()) continue;
            list.add(r);
            names.add(p.length() > 1 && p.endsWith("\\") ? p.substring(0, p.length() - 1) : p);
        }
        if (names.isEmpty()) {
            note("没有可用的磁盘");
            return;
        }
        showMenu(names.toArray(new String[0]), list.toArray(new File[0]), mx, my);
    }

    private void showMenu(String[] items, File[] targets, double mx, double my) {
        menu = items;
        menuTargets = targets;
        menuW = 0;
        for (String s : menu) menuW = Math.max(menuW, font.width(s));
        menuW += 18;
        int mh = menu.length * 16 + 8;
        menuX = (int) Math.max(4, Math.min(mx, width - menuW - 4));
        menuY = (int) Math.max(4, Math.min(my, height - mh - 4));
    }

    private int menuItemAt(double mx, double my) {
        if (menu == null) return -1;
        if (mx < menuX || mx > menuX + menuW) return -1;
        int rel = (int) (my - menuY - 4);
        if (rel < 0) return -1;
        int i = rel / 16;
        return i >= 0 && i < menu.length ? i : -1;
    }

    private void clickMenu(int i) {
        String item = menu[i];
        File t = menuTargets != null && i < menuTargets.length ? menuTargets[i] : null;
        menu = null;
        if (t == null) return;
        if ("设为音乐文件夹".equals(item)) {
            if (MusicPlayer.setFolder(t)) {
                if (MusicPlayer.count() > 0) MusicPlayer.playAt(0);
                note("音乐文件夹 → " + t.getName());
            } else {
                note("该文件夹不可用");
            }
        } else if ("用系统打开".equals(item)) {
            if (FileUtil.openInSystem(t)) note("已交由系统打开");
            else note("系统未响应");
        } else {
            go(t);
        }
    }

    private void drawMenu(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        if (menu == null) return;
        int mh = menu.length * 16 + 8;
        Paint.roundRect(g, menuX, menuY, menuW, mh, 6,
                Paint.withAlpha(Theme.pick(0x0C1513, 0xFFFFFF), Theme.mixAlpha(240, 255)));
        Paint.stroke(g, menuX, menuY, menuW, mh, 6, Paint.withAlpha(accent(), 120));
        for (int i = 0; i < menu.length; i++) {
            int iy = menuY + 4 + i * 16;
            boolean hov = mouseX >= menuX + 2 && mouseX <= menuX + menuW - 2
                    && mouseY >= iy && mouseY <= iy + 15;
            if (hov) Paint.roundRect(g, menuX + 2, iy, menuW - 4, 15, 3, Paint.withAlpha(accent(), 90));
            g.text(font, menu[i], menuX + 9, iy + 4,
                    Paint.withAlpha(hov ? Theme.ink() : Theme.inkSoft(), fade()), false);
        }
    }

    private int rowAt(double mx, double my) {
        if (mx < contentX() || mx > contentX() + contentW()) return -1;
        if (my < listTop() || my > listBottom()) return -1;
        int rel = (int) (my - listTop() + scroll);
        if (rel < 0) return -1;
        int i = rel / ROW_H;
        return i >= 0 && i < rows.size() ? i : -1;
    }

    // ------------------------------------------------------------ 渲染

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        drawFrame(g);
        float t = anim();
        int f = fade();
        int x = contentX();
        int w = contentW();

        String path = dir == null ? "" : FileUtil.shortPath(dir);
        drawHeader(g, "文件", path, rows.size() + " 项");

        drawChips(g, mouseX, mouseY);

        scroll = Math.max(0, Math.min(maxScroll(), scroll));

        if (rows.isEmpty()) {
            g.text(font, "此文件夹为空", x + 6, listTop() + 8, Paint.withAlpha(Theme.inkMuted(), f), false);
            g.text(font, "可将文件拖入以复制到此处", x + 6, listTop() + 22, Paint.withAlpha(Theme.inkMuted(), f), false);
        }

        int y = (int) (listTop() - scroll);
        beginListClip(g);
        try {
            for (Entry e : rows) {
                if (y + ROW_H >= listTop() && y <= listBottom()) {
                    drawRow(g, e, x, y, w, mouseX, mouseY, t);
                }
                y += ROW_H;
            }
        } finally {
            endListClip(g);
        }

        drawBar(g);

        String hint = isMusicDir()
                ? "单击播放，右键查看操作"
                : "右键查看操作，拖入文件以复制";
        drawFooter(g, hint, (forever || Util.getMillis() - noticeAt < 4000) ? notice : null);

        drawMenu(g, mouseX, mouseY);

        if (autoPlayOnce && !rows.isEmpty()) {
            autoPlayOnce = false;
            try {
                for (Entry e : rows) {
                    if (!e.dir() && isMp3(e.file())) {
                        boolean ok = MusicPlayer.playFile(e.file());
                        noteSticky(ok ? "自检：正在播放 " + e.file().getName() : "自检：播放失败");
                        break;
                    }
                }
            } catch (Throwable th) {
                noteSticky("自检异常：" + th.getClass().getSimpleName());
            }
        }
    }

    private void drawChips(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        int y = chipsY();
        int x = contentX();
        int f = fade();
        for (int i = 0; i < CHIPS.length; i++) {
            int w = chipW(i);
            boolean hover = mouseX >= x && mouseX <= x + w && mouseY >= y - 1 && mouseY <= y + 15;
            Paint.roundRect(g, x, y, w, 14, 4,
                    Paint.withAlpha(hover ? accent() : 0xFFFFFF, hover ? 90 : 20));
            g.text(font, CHIPS[i], x + 6, y + 3,
                    Paint.withAlpha(hover ? Theme.ink() : Theme.inkSoft(), f), false);
            x += w + 4;
        }
    }

    private void drawBar(GuiGraphicsExtractor g) {
        if (maxScroll() <= 1) {
            bar.hide();
            return;
        }
        int trackX = panelX() + panelW() - 9;
        int trackH = viewH();
        int barH = Math.max(18, (int) (trackH * (double) trackH / (rows.size() * ROW_H)));
        int barY = listTop() + (int) ((trackH - barH) * (scroll / maxScroll()));
        Paint.roundRect(g, trackX, listTop(), 4, trackH, 2, Paint.withAlpha(Theme.pick(0xFFFFFF, 0x17211D), Theme.mixAlpha(22, 40)));
        int bw = bar.dragging() ? 6 : 4;
        Paint.roundRect(g, trackX + (4 - bw) / 2, barY, bw, barH, 3,
                Paint.withAlpha(accent(), bar.dragging() ? 255 : 205));
        bar.update(trackX, listTop(), trackH, barY, barH);
    }

    private void drawRow(GuiGraphicsExtractor g, Entry e, int x, int y, int w,
                         int mouseX, int mouseY, float t) {
        boolean hover = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + ROW_H - 3;
        Glass.row(g, x, y + 1, w, ROW_H - 4, accent(), hover, t);
        int f = fade();
        String name = e.file().getName() + (e.dir() ? "/" : "");
        String tag = tagOf(e);
        int tagW = font.width(tag);
        int tagColor = e.dir() ? Theme.inkMuted()
                : (isMp3(e.file()) ? Theme.pick(0x7FD8A8, 0x0F6B49) : Theme.inkMuted());
        int nameColor = e.dir() ? Theme.ink()
                : (isMp3(e.file())
                ? (hover ? Theme.pick(0xFFE7A3, 0x8A5A00) : Theme.pick(0x8FE3B8, 0x147A52))
                : (hover ? Theme.ink() : Theme.inkSoft()));

        int iconX = x + 9;
        int iconY = y + 6;
        if (e.dir()) {
            Paint.roundRect(g, iconX, iconY + 2, 11, 7, 1, Paint.withAlpha(accent(), hover ? 255 : 215));
            Paint.roundRect(g, iconX, iconY, 5, 3, 1, Paint.withAlpha(accent(), hover ? 255 : 215));
        } else {
            Paint.roundRect(g, iconX + 1, iconY - 1, 9, 11, 1,
                    Paint.withAlpha(isMp3(e.file()) ? Theme.pick(0x8FE3B8, 0x147A52) : Theme.inkSoft(),
                            hover ? 255 : 190));
        }

        String shown = fitTail(name, Math.max(20, w - 26 - tagW - 12));
        g.text(font, shown, x + 24, y + 7, Paint.withAlpha(nameColor, f), false);
        g.text(font, tag, x + w - 9 - tagW, y + 7, Paint.withAlpha(tagColor, f), false);
    }

    private String tagOf(Entry e) {
        if (e.dir()) return "文件夹";
        String n = e.file().getName().toLowerCase(Locale.ROOT);
        String size = FileUtil.size(e.file().length());
        if (n.endsWith(".mp3")) return "MP3，" + size;
        if (n.endsWith(".lrc")) return "歌词";
        if (n.endsWith(".exe")) return "程序，" + size;
        if (n.endsWith(".zip") || n.endsWith(".tar.gz") || n.endsWith(".tgz")) return "压缩包，" + size;
        if (n.endsWith(".jar")) return "JAR，" + size;
        if (n.endsWith(".log") || n.endsWith(".txt")) return "文本，" + size;
        return size;
    }

    private static boolean isMp3(File f) {
        return f.getName().toLowerCase(Locale.ROOT).endsWith(".mp3");
    }

    /** 从尾部截断（文件名的结尾信息量更大：扩展名、编号）。 */
    private String fitTail(String s, int max) {
        if (s == null) return "";
        if (font.width(s) <= max) return s;
        String cut = s;
        while (cut.length() > 1 && font.width("…" + cut) > max) {
            cut = cut.substring(1);
        }
        return "…" + cut;
    }

    // ------------------------------------------------------------ 交互

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        scroll -= scrollY * 24;
        scroll = Math.max(0, Math.min(maxScroll(), scroll));
        return true;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        if (menu != null) {
            int mi = menuItemAt(event.x(), event.y());
            if (mi >= 0) {
                clickMenu(mi);
                return true;
            }
            menu = null;
            return true;
        }
        if (Clicks.isLeft(event) && bar.press(event.x(), event.y())) {
            scroll = bar.dragTo(event.y(), maxScroll());
            return true;
        }
        int chip = chipAt(event.x(), event.y());
        if (chip >= 0 && (Clicks.isLeft(event) || Clicks.isRight(event))) {
            clickChip(chip, event.x(), event.y());
            return true;
        }
        int idx = rowAt(event.x(), event.y());
        if (idx >= 0) {
            Entry e = rows.get(idx);
            if (Clicks.isLeft(event)) {
                if (e.dir()) {
                    go(e.file());
                } else if (isMp3(e.file())) {
                    if (MusicPlayer.playFile(e.file())) note("正在播放：" + e.file().getName());
                    else note("无法播放：" + e.file().getName());
                } else {
                    note("右键交给系统打开");
                }
                return true;
            }
            if (Clicks.isRight(event)) {
                openMenu(e.file(), event.x(), event.y());
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (bar.dragging()) {
            scroll = bar.dragTo(event.y(), maxScroll());
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (bar.dragging()) {
            bar.release();
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (menu != null) {
            menu = null;
            return true;
        }
        switch (event.key()) {
            case 264 -> {
                scroll += 48;
                scroll = Math.min(maxScroll(), scroll);
                return true;
            }
            case 265 -> {
                scroll -= 48;
                scroll = Math.max(0, scroll);
                return true;
            }
            case 259 -> {
                go(dir == null ? null : dir.getParentFile());
                return true;
            }
            default -> {
                return super.keyPressed(event);
            }
        }
    }

    /** 拖进窗口的文件：直接复制到当前文件夹；正在看 music 就顺手刷新曲库。 */
    @Override
    public void onFilesDrop(List<Path> paths) {
        if (paths == null || paths.isEmpty() || dir == null) return;
        int ok = 0;
        String err = null;
        for (Path p : paths) {
            String e = FileUtil.copyInto(p, dir);
            if (e == null) ok++;
            else err = e;
        }
        boolean music = isMusicDir();
        refresh();
        if (music) MusicPlayer.reload();
        if (err != null) note(err);
        else note("已复制 " + ok + " 个文件 → " + dir.getName());
    }
}
