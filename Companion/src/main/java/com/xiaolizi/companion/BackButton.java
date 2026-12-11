package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;

/**
 * 统一的“返回”按钮：左上角一枚 48×16 的灰色小胶囊，箭头自己画。
 *
 * <p>所有自绘界面都共用同一个尺寸和位置，鼠标悬停时提亮，点一下回到来源界面。</p>
 */
public final class BackButton {

    public static final int W = 48;
    public static final int H = 16;

    private BackButton() {
    }

    /** 正常位置：贴着屏幕左上角，压在面板上沿外面。 */
    public static int x(Screen screen) {
        if (screen instanceof XiaoliziMapScreen) return screen.width - W - 10;
        return 8;
    }

    public static int y(Screen screen) {
        if (screen instanceof XiaoliziMapScreen) return screen.height - H - 10;
        if (screen instanceof ChromeBrowserScreen || screen instanceof LiteBrowserScreen) {
            return screen.height - H - 8;
        }
        return 4;
    }

    /** 只给本模组自己的界面加，原版和其他模组界面一律不碰。 */
    public static boolean ours(Screen screen) {
        if (screen == null) return false;
        String name = screen.getClass().getName();
        if (!name.startsWith("com.xiaolizi.companion.")) return false;
        return !(screen instanceof StudioScreen) && !(screen instanceof XlWinScreen);
    }

    public static boolean hit(double mx, double my, Screen screen) {
        return hit(mx, my, x(screen), y(screen));
    }

    public static boolean hit(double mx, double my, int x, int y) {
        return mx >= x && mx <= x + W && my >= y && my <= y + H;
    }

    public static void draw(GuiGraphicsExtractor g, Screen screen, int mx, int my) {
        draw(g, screen, x(screen), y(screen), mx, my);
    }

    public static void draw(GuiGraphicsExtractor g, Screen screen, int x, int y, int mx, int my) {
        boolean hover = hit(mx, my, x, y);
        int fill = Theme.pick(0x101817, 0xFFFFFF);
        Paint.roundRect(g, x, y, W, H, 8, Paint.withAlpha(fill, hover ? 205 : 148));
        int edge = Theme.pick(0x6E8580, 0x9AA7A1);
        Paint.stroke(g, x, y, W, H, 8, Paint.withAlpha(hover ? Theme.APPLE_GREEN : edge, hover ? 230 : 150));
        int ink = Theme.pick(0xEAF5F0, 0x17211D);
        drawArrow(g, x + 5, y + 4, hover ? Theme.APPLE_GREEN : ink);
        g.text(Minecraft.getInstance().font, "返回", x + 18, y + 4, ink, false);
    }

    /** 8×8 左箭头：竖杠 + 三格箭头，纯像素，不用字符。 */
    private static void drawArrow(GuiGraphicsExtractor g, int x, int y, int color) {
        for (int i = 0; i < 5; i++) g.fill(x + 1 + i, y + 3, x + 7, y + 4, color);
        g.fill(x + 1, y + 2, x + 2, y + 5, color);
        g.fill(x + 2, y + 1, x + 3, y + 6, color);
        g.fill(x + 3, y, x + 4, y + 7, color);
    }

    /** 点中就走各界面自己的 onClose，回到 parent。 */
    public static boolean click(Screen screen, double mx, double my) {
        if (!hit(mx, my, screen)) return false;
        screen.onClose();
        return true;
    }
}
