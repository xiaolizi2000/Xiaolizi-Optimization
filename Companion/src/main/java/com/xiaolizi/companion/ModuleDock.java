package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;

/**
 * 标题屏右下角的模块坞：一排 8×8 自绘图标，点一下就进对应界面。
 *
 * <p>图标全部按像素画，不用 emoji；鼠标悬停时在图标上方浮出名字。</p>
 */
public final class ModuleDock {

    private static final int ICON = 16;
    private static final int STEP = 17;
    private static final int PER_ROW_MAX = 16;
    private static final int MARGIN_LEFT = 20;

    private ModuleDock() {
    }

    private record Mod(String id, String label, String[] icon) {
    }

    private static final Mod[] MODS = {
            new Mod("studio", "剪辑室", new String[]{
                    "11111111", "10011001", "10011001", "11111111",
                    "10011001", "10011001", "11111111", "00000000"}),
            new Mod("browser", "浏览器", new String[]{
                    "11111111", "10101000", "11111111", "10000001",
                    "10000001", "10000001", "10000001", "11111111"}),
            new Mod("map", "地图", new String[]{
                    "01111100", "11000110", "01111011", "00111100",
                    "11000011", "10000001", "01111110", "00000000"}),
            new Mod("replay", "回放", new String[]{
                    "00000000", "01100000", "01111000", "01111110",
                    "01111110", "01111000", "01100000", "00000000"}),
            new Mod("toolbox", "工具箱", new String[]{
                    "00000000", "00111100", "01111110", "11111111",
                    "10100101", "10100101", "11111111", "00000000"}),
            new Mod("settings", "设置", new String[]{
                    "00100100", "01111110", "11100111", "11011011",
                    "11011011", "11100111", "01111110", "00100100"}),
            new Mod("panel", "控制台", new String[]{
                    "01111110", "01000010", "01111110", "01000010",
                    "01011010", "01000010", "01111110", "00000000"}),
            new Mod("lyrics", "歌词", new String[]{
                    "00000000", "01111110", "01000010", "01111110",
                    "00000000", "01111110", "01000010", "01111110"}),
            new Mod("online", "在线音乐", new String[]{
                    "00000000", "00011000", "00111100", "01111110",
                    "11111111", "11111111", "01111110", "00000000"}),
            new Mod("lan", "联机", new String[]{
                    "00011000", "00111100", "00011000", "00000000",
                    "00000000", "00100100", "01111110", "00100100"}),
            new Mod("files", "文件", new String[]{
                    "00000000", "01110000", "01111110", "01111110",
                    "01111110", "01111110", "01111110", "00000000"}),
            new Mod("chat", "聊天记录", new String[]{
                    "00111100", "01111110", "11111111", "11111111",
                    "11111111", "01111110", "00111000", "00010000"}),
            new Mod("command", "指令", new String[]{
                    "00011000", "00011000", "00110000", "00110000",
                    "01100000", "01100000", "11000000", "11000000"}),
            new Mod("ultimate", "终极自定义", new String[]{
                    "00011000", "00011000", "00111100", "11111111",
                    "11111111", "00111100", "00011000", "00011000"}),
            new Mod("waypoint", "路径点", new String[]{
                    "00111100", "01100110", "01100110", "00111100",
                    "00011000", "00011000", "00011000", "00000000"}),
            new Mod("expedition", "探险", new String[]{
                    "00111100", "01100110", "11011011", "11000011",
                    "11000011", "11011011", "01100110", "00111100"}),
    };

    private static int cols(int width) {
        int fit = Math.max(1, (Math.max(1, width) - MARGIN_LEFT - 8) / STEP);
        return Math.max(1, Math.min(PER_ROW_MAX, fit));
    }

    private static int rows(int width) {
        return (MODS.length + cols(width) - 1) / cols(width);
    }

    private static int left(int width) {
        return MARGIN_LEFT;
    }

    /** 贴着「Mojang AB」那行的下面、版本号上面，横排一列图标。 */
    private static int top(int width, int height) {
        return height - 60 - rows(width) * STEP + 3;
    }

    private static int cellX(int width, int i) {
        return left(width) + (i % cols(width)) * STEP;
    }

    private static int cellY(int width, int height, int i) {
        int r = i / cols(width);
        return top(width, height) + r * STEP;
    }

    /** 标题屏每帧最后画，压在音乐卡和扁平条上面。 */
    public static void render(GuiGraphicsExtractor g, Screen screen, int mouseX, int mouseY) {
        Minecraft mc = Minecraft.getInstance();
        int c = cols(screen.width);
        int r = rows(screen.width);
        int x0 = left(screen.width);
        int y0 = top(screen.width, screen.height);
        int shelfW = c * STEP + 7;
        int shelfH = r * STEP + 6;
        Paint.roundRect(g, x0 - 6, y0 - 4, shelfW, shelfH, 7,
                Paint.withAlpha(Theme.pick(0x07100D, 0xFFFFFF), Theme.light() ? 120 : 66));
        Paint.stroke(g, x0 - 6, y0 - 4, shelfW, shelfH, 7,
                Paint.withAlpha(Theme.APPLE_GREEN, 70));
        int hovered = -1;
        for (int i = 0; i < MODS.length; i++) {
            int x = cellX(screen.width, i);
            int y = cellY(screen.width, screen.height, i);
            boolean hover = mouseX >= x && mouseX <= x + ICON && mouseY >= y && mouseY <= y + ICON;
            if (hover) hovered = i;
            int fill = Theme.pick(0x08110E, 0xFFFFFF);
            if (hover) {
                Paint.roundRect(g, x, y, ICON, ICON, 4, Paint.withAlpha(fill, 165));
                Paint.stroke(g, x, y, ICON, ICON, 4, Paint.withAlpha(Theme.APPLE_GREEN, 190));
            } else {
                Paint.roundRect(g, x, y, ICON, ICON, 4, Paint.withAlpha(fill, 58));
            }
            drawPattern(g, MODS[i].icon(), x, y,
                    hover ? Theme.APPLE_GREEN : Theme.pick(0xD8E8E1, 0x273A33));
        }
        if (hovered < 0) return;
        Mod mod = MODS[hovered];
        int w = mc.font.width(mod.label()) + 12;
        int x = cellX(screen.width, hovered) + ICON / 2 - w / 2;
        int y = cellY(screen.width, screen.height, hovered) - 19;
        x = Math.max(4, Math.min(screen.width - w - 4, x));
        Paint.roundRect(g, x, y, w, 16, 8, Paint.withAlpha(Theme.pick(0x0A1311, 0xFFFFFF), 220));
        Paint.stroke(g, x, y, w, 16, 8, Paint.withAlpha(Theme.APPLE_GREEN, 150));
        g.text(mc.font, mod.label(), x + 6, y + 4, Theme.pick(0xEAF5F0, 0x17211D), false);
    }

    /** 标题屏点击优先走这里，命中就打开模块。 */
    public static boolean click(Screen parent, double mx, double my) {
        for (int i = 0; i < MODS.length; i++) {
            int x = cellX(parent.width, i);
            int y = cellY(parent.width, parent.height, i);
            if (mx >= x && mx <= x + ICON && my >= y && my <= y + ICON) {
                open(parent, MODS[i].id());
                return true;
            }
        }
        return false;
    }

    private static void open(Screen parent, String id) {
        Minecraft mc = Minecraft.getInstance();
        Screen target = switch (id) {
            case "studio" -> {
                StudioScreen.open(parent);
                yield null;
            }
            case "browser" -> {
                ChromeBrowserScreen.open(parent);
                yield null;
            }
            case "map" -> {
                XiaoliziMapScreen.open(parent);
                yield null;
            }
            case "replay" -> new ReplayScreen(parent);
            case "toolbox" -> new ToolboxScreen(parent);
            case "settings" -> new CompanionSettingsScreen(parent);
            case "panel" -> new CompanionScreen(parent);
            case "lyrics" -> new LyricsScreen(parent);
            case "online" -> new OnlineMusicScreen(parent);
            case "lan" -> new LanScreen(parent);
            case "files" -> new FileBrowserScreen(parent, mc.gameDirectory);
            case "chat" -> new ChatLogScreen(parent);
            case "command" -> new CommandBookScreen(parent);
            case "ultimate" -> new UltimateCustomScreen(parent);
            case "waypoint" -> new WaypointScreen(parent);
            case "expedition" -> new ExpeditionScreen(parent);
            default -> null;
        };
        if (target != null) mc.setScreenAndShow(target);
    }

    /** 把 8×8 的点阵放大成整格图标；点阵里只有 1 的地方落笔。 */
    private static void drawPattern(GuiGraphicsExtractor g, String[] rows, int x, int y, int color) {
        int s = Math.max(1, ICON / 8);
        int ox = x + (ICON - 8 * s) / 2;
        int oy = y + (ICON - 8 * s) / 2;
        for (int r = 0; r < rows.length && r < 8; r++) {
            String row = rows[r];
            for (int c = 0; c < 8 && c < row.length(); c++) {
                if (row.charAt(c) == '1') {
                    g.fill(ox + c * s, oy + r * s, ox + c * s + s, oy + r * s + s, color);
                }
            }
        }
    }
}
