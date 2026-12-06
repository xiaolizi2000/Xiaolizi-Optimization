package com.xiaolizi.companion;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * 毛玻璃面板：原版模糊打底 + 半透明深色玻璃 + 顶部高光 + 1px 描边 + 左侧强调条。
 *
 * <p>不引 shader，全部用 fill 叠加，所以任何显卡、任何 guiScale 下都一样，
 * 也不会跟光影包抢渲染管线。层次从后到前：投影 → 玻璃体 → 竖向冷调渐变 →
 * 顶部高光带 → 噪点 → 描边 → 强调光边。</p>
 */
public final class Glass {

    private Glass() {
    }

    /** 整屏背景：模糊（由调用方先调 blurBeforeThisStratum）+ 压暗 + 四周渐暗。 */
    public static void backdrop(GuiGraphicsExtractor g, int w, int h, float t) {
        g.fill(0, 0, w, h, Paint.withAlpha(0x05090A, (int) (112 * t)));
        Paint.vGradient(g, 0, 0, w, h, Paint.withAlpha(0x000000, 0), Paint.withAlpha(0x000000, (int) (96 * t)));
        // 右上角一点冷光，避免整屏发死（一次 fill 就够，别每帧画圆角）
        g.fill(w - w / 3, 0, w, h / 4, Paint.withAlpha(0x8FD8C0, (int) (8 * t)));
    }

    /** 玻璃面板本体。 */
    public static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int accent, float t) {
        if (w <= 0 || h <= 0) return;
        int r = Math.max(2, Math.min(radius, Math.min(w / 2, h / 2)));
        boolean lean = Quality.soft();

        // 投影：只向下偏移、不向外扩，避免四个角露出灰色硬边
        if (!lean) {
            Paint.roundRect(g, x + 1, y + 6, w - 2, h, r, Paint.withAlpha(0x000000, (int) (28 * t)));
        }
        Paint.roundRect(g, x + 1, y + 3, w - 2, h, r, Paint.withAlpha(0x000000, (int) (52 * t)));

        // 玻璃体：偏冷的深色，半透明让底下的模糊透出来
        Paint.roundRect(g, x, y, w, h, r, Paint.withAlpha(Theme.panelBody(), (int) (Theme.panelAlpha() * t)));
        // 内部竖向渐变：上亮下暗，塑料/玻璃的厚度感（按圆角内缩，四角不留方块）
        Paint.roundRectVGradient(g, x + 1, y + 1, w - 2, h - 2, Math.max(1, r - 1),
                Paint.withAlpha(0x263033, (int) (120 * t)), Paint.withAlpha(0x05090A, (int) (140 * t)));
        // 顶部高光带（软渲染下这层最贵也最看不出来，直接省掉）
        if (!lean) {
            Paint.roundRectVGradient(g, x + 2, y + 2, w - 4, Math.min(h - 4, 74), Math.max(1, r - 2),
                    Paint.withAlpha(0xFFFFFF, (int) (20 * t)), Paint.withAlpha(0xFFFFFF, 0));
        }

        // 噪点：几条极淡的横纹，模拟磨砂
        for (int i = 0; i < (lean ? 0 : 26); i++) {
            int ny = y + 6 + (int) ((long) (h - 12) * ((i * 37) % 101) / 101);
            if (ny >= y + h - 3) continue;
            int ins = (int) Math.ceil(Paint.insetAt(ny - y, h, r)) + 2;
            if (x + ins >= x + w - ins) continue;
            g.fill(x + ins, ny, x + w - ins, ny + 1, Paint.withAlpha(0xFFFFFF, (int) (((i % 3 == 0) ? 5 : 3) * t)));
        }

        // 描边 + 内高光
        Paint.stroke(g, x, y, w, h, r, Paint.withAlpha(0xFFFFFF, (int) (26 * t)));
        Paint.stroke(g, x + 1, y + 1, w - 2, h - 2, Math.max(1, r - 1), Paint.withAlpha(0xFFFFFF, (int) (10 * t)));
        // 左侧垂直强调条：收进面板里面，跟描边留一点距离，别骑在框线上
        Paint.roundRect(g, x + 3, y + r + 2, 2, Math.max(0, h - (r + 2) * 2), 1,
                Paint.withAlpha(accent, (int) (150 * t)));
        // 收个尾：底部反光（同样贴圆角）
        if (!lean) {
            Paint.roundRectVGradient(g, x + 1, y + h - 26, w - 2, 25, Math.max(1, r - 1),
                    Paint.withAlpha(0xFFFFFF, 0), Paint.withAlpha(0xFFFFFF, (int) (9 * t)));
        }
    }

    /** 标题：左侧强调竖条 + 主副标题 + 右侧信息。 */
    public static void header(GuiGraphicsExtractor g, Font font, int x, int y, int w,
                              String title, String subtitle, String rightNote, int accent, int fade) {
        Paint.roundRect(g, x, y + 1, 3, 20, 2, Paint.withAlpha(accent, fade));
        g.text(font, title, x + 11, y + 1, Paint.withAlpha(0xF5FBF7, fade), false);
        g.text(font, subtitle, x + 11, y + 13, Paint.withAlpha(0x7C918C, fade), false);
        if (rightNote != null && !rightNote.isEmpty()) {
            g.text(font, rightNote, x + w - font.width(rightNote), y + 6, Paint.withAlpha(0x6F857F, fade), false);
        }
    }

    /** 分隔线：1px 亮线 + 下面 1px 暗线，做出凹槽感。 */
    public static void divider(GuiGraphicsExtractor g, int x, int y, int w, int fade) {
        g.fill(x, y, x + w, y + 1, Paint.withAlpha(0xFFFFFF, (int) (fade * 0.10f)));
        g.fill(x, y + 1, x + w, y + 2, Paint.withAlpha(0x000000, (int) (fade * 0.22f)));
    }

    /** 行底板：悬停时透出强调色。 */
    public static void row(GuiGraphicsExtractor g, int x, int y, int w, int h, int accent, boolean hover, float t) {
        if (hover) {
            Paint.roundRect(g, x, y, w, h, 8, Paint.withAlpha(accent, (int) (34 * t)));
            Paint.stroke(g, x, y, w, h, 8, Paint.withAlpha(accent, (int) (70 * t)));
            Paint.roundRect(g, x + 1, y + 1, 2, Math.max(0, h - 2), 1, Paint.withAlpha(accent, (int) (210 * t)));
        } else {
            Paint.roundRect(g, x, y, w, h, 8, Paint.withAlpha(0xFFFFFF, (int) (9 * t)));
        }
    }

    /** 小胶囊（状态值）。 */
    public static void pill(GuiGraphicsExtractor g, Font font, int rightEdge, int y, String text, int color, int fade) {
        int pw = font.width(text) + 14;
        int x = rightEdge - pw;
        Paint.roundRect(g, x, y, pw, 14, 7, Paint.withAlpha(color, (int) (fade * 0.16f)));
        Paint.stroke(g, x, y, pw, 14, 7, Paint.withAlpha(color, (int) (fade * 0.30f)));
        g.text(font, text, x + 7, y + 3, Paint.withAlpha(color, fade), false);
    }
}







