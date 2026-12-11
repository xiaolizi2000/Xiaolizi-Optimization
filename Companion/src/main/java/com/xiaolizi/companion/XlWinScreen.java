package com.xiaolizi.companion;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.WinScreen;
import net.minecraft.util.Util;

/**
 * 终末之诗：内容、滚动、样式全部沿用原版（credits.json 的 poem 段 + postcredits.txt），
 * 只把背景换成我们那套毛玻璃面板，再加一条页头和页脚提示。
 *
 * <p>原版的黑底（poem 模式下是末地传送门星空）在 {@code extractBackground} 里，
 * 覆盖掉就能整块换皮，而 {@code lines / scroll / scrollSpeed} 这些滚动逻辑一动不用动。</p>
 */
public class XlWinScreen extends WinScreen {

    private static final int MARGIN_X = 12;
    private static final int MARGIN_Y = 10;
    private static final int RADIUS = 18;

    private final long openedAt = Util.getMillis();
    /** true = 终末之诗；false = 通关后的制作人员名单，两者共用同一套玻璃滚动。 */
    private final boolean poemMode;

    public XlWinScreen(boolean poem, Runnable onFinished) {
        super(poem, onFinished);
        this.poemMode = poem;
    }

    private float anim() {
        return Paint.easeOut((Util.getMillis() - openedAt) / 320f);
    }

    private int fade() {
        return (int) (255 * anim());
    }

    private int accent() {
        return LauncherInfo.accentColor();
    }

    private int px() {
        return MARGIN_X;
    }

    private int py() {
        return MARGIN_Y;
    }

    private int pw() {
        return Math.max(240, this.width - MARGIN_X * 2);
    }

    private int ph() {
        return Math.max(140, this.height - MARGIN_Y * 2);
    }

    /**
     * 原版的黑底 / 末地星空换成玻璃面板，诗行照常由 super 画。
     *
     * <p>这里是每帧都要跑的，所以不用 {@link Glass#panel} 那套渐变+噪点+多层投影
     * （那是逐行 fill，1080p 下每帧几千次，滚动会明显掉帧），改成
     * "中间一块矩形 + 上下两条圆角 + 四条描边"，几十次 fill 就够。</p>
     */
    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        float t = anim();
        int x = px();
        int y = py();
        int w = pw();
        int h = ph();
        int r = Math.min(RADIUS, Math.min(w / 2, h / 2));

        boolean light = Theme.light();
        // 全屏内容背后一律挡死：原来 α130 会透出传送门和玩家，现在到 255
        g.fill(0, 0, this.width, this.height, Paint.withAlpha(light ? 0xEFF4F1 : 0x05090A, (int) (255 * t)));

        int body = Paint.withAlpha(Theme.panelBody(), (int) (252 * t));
        if (h > r * 2) g.fill(x, y + r, x + w, y + h - r, body);
        for (int i = 0; i < r; i++) {
            int ins = (int) Math.round(Paint.insetAt(i, r * 2, r));
            g.fill(x + ins, y + i, x + w - ins, y + i + 1, body);
            g.fill(x + ins, y + h - 1 - i, x + w - ins, y + h - i, body);
        }

        int edge = Paint.withAlpha(light ? 0x17211D : 0xFFFFFF, (int) ((light ? 55 : 24) * t));
        g.fill(x, y + r, x + 1, y + h - r, edge);
        g.fill(x + w - 1, y + r, x + w, y + h - r, edge);
        g.fill(x + r, y, x + w - r, y + 1, edge);
        g.fill(x + r, y + h - 1, x + w - r, y + h, edge);

        g.fill(x, y + r, x + 2, y + h - r, Paint.withAlpha(accent(), (int) (150 * t)));
    }

    /** 页头占掉的高度，诗行只在它下面滚。 */
    private int headerH() {
        return 46;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        // 诗行只在面板里滚：上下都裁在页头以下 / 面板底沿以上，滚再远也糊不出去
        int cx = px() + 3;
        int cy = py() + headerH();
        int cw = Math.max(1, pw() - 6);
        int ch = Math.max(1, ph() - headerH() - 10);
        try {
            g.enableScissor(cx, cy, cx + cw, cy + ch);
            super.extractRenderState(g, mouseX, mouseY, partialTick);
        } finally {
            try {
                g.disableScissor();
            } catch (Throwable ignored) {
            }
        }
        try {
            drawChrome(g);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 只有页头一条文字 + 分隔线，不再拿矩形渐变去盖圆角——
     * 矩形盖到圆角外就是之前那个"四角灰块"的老毛病。
     */
    private void drawChrome(GuiGraphicsExtractor g) {
        int f = fade();
        int x = px() + 16;
        int w = pw() - 32;
        Glass.header(g, this.font, x, py() + 12, w,
                poemMode ? "终末之诗" : "制作人员名单",
                poemMode ? "原版内容" : "Xiaolizi Studios × Mojang",
                "ESC 跳过", accent(), f);
        Glass.divider(g, x, py() + headerH() - 3, w, f);
    }
}



