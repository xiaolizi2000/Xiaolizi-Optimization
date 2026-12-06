package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;

/**
 * 主菜单左下角的「启动器徽章」。鼠标悬停会展开一张小卡片，
 * 显示启动器来源、版本与累计游玩时长。
 */
public final class TitleBadge {

    private static Object lastScreen;
    private static long shownAt;

    private TitleBadge() {
    }

    public static void render(Screen screen, GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        if (!(screen instanceof TitleScreen)) return;
        Minecraft mc = Minecraft.getInstance();
        Font font = mc == null ? null : mc.font;
        if (font == null) return;

        LauncherInfo.refresh();
        if (lastScreen != screen) {
            lastScreen = screen;
            shownAt = System.currentTimeMillis();
        }
        float anim = Paint.easeOut((System.currentTimeMillis() - shownAt) / 280f);
        if (anim <= 0.02f) return;

        String title = "XIAOLIZI'S LAUNCHER";
        String ver = LauncherInfo.detected ? "v" + LauncherInfo.launcherVersion : "独立启动";
        int tw = font.width(title);
        int vw = font.width(ver);

        int h = 20;
        int pad = 8;
        int icon = 12;
        int w = pad + icon + 7 + tw + 9 + vw + pad;
        int x = 10;
        int y = 8 - Math.round((1f - anim) * 7f);

        int accent = LauncherInfo.accentColor();
        int fade = (int) (255 * anim);
        boolean hover = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;

        // 底板：深玻璃 + 强调色薄雾
        Paint.roundRect(g, x, y, w, h, 10, Paint.withAlpha(0x0C1216, (int) (0xC0 * anim)));
        Paint.roundRect(g, x, y, w, h, 10, Paint.withAlpha(accent, (int) ((hover ? 0x42 : 0x20) * anim)));
        // 左侧强调色竖条，和启动器侧栏同源
        // 强调条收进圆角框里（圆角 10，x+3 的位置其实还在框线上）
        Paint.roundRect(g, x + 7, y + 8, 2, Math.max(4, h - 16), 1, Paint.withAlpha(accent, fade));
        Paint.grassBlock(g, x + pad + 2, y + (h - icon) / 2, icon, fade);
        g.text(font, title, x + pad + icon + 9, y + (h - 8) / 2, Paint.withAlpha(0xF2F7F4, fade), false);
        g.text(font, ver, x + w - pad - vw, y + (h - 8) / 2, Paint.withAlpha(accent, fade), false);

        if (hover) drawDetail(g, font, x, y + h + 6, w, accent, anim);
    }

    private static void drawDetail(GuiGraphicsExtractor g, Font font, int x, int y, int minWidth, int accent, float anim) {
        String l1 = "启动器 " + (LauncherInfo.detected ? "Xiaolizi's Launcher v" + LauncherInfo.launcherVersion : "未检测到档案");
        String l2 = "版本 " + LauncherInfo.versionId();
        String l3 = "累计游玩 " + LauncherInfo.playTotalText() + " ， F9 查看详情";
        int w = Math.max(minWidth + 40, Math.max(font.width(l1), Math.max(font.width(l2), font.width(l3))) + 22);
        int h = 50;
        Paint.shadow(g, x, y, w, h, 8, (int) (110 * anim));
        Paint.roundRect(g, x, y, w, h, 8, Paint.withAlpha(0x0C1216, (int) (0xE2 * anim)));
        Paint.roundRect(g, x, y, w, 2, 0, Paint.withAlpha(accent, (int) (200 * anim)));
        int ty = y + 9;
        g.text(font, l1, x + 10, ty, Paint.withAlpha(0xE8F1EC, (int) (255 * anim)), false);
        g.text(font, l2, x + 10, ty + 14, Paint.withAlpha(0x93A8A0, (int) (255 * anim)), false);
        g.text(font, l3, x + 10, ty + 28, Paint.withAlpha(accent, (int) (255 * anim)), false);
    }
}
