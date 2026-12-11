package com.xiaolizi.companion;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.List;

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
        float m = Theme.morph();
        // 深浅色是一层叠一层淡出的，不做 if 硬切，切主题时背景也在过渡
        g.fill(0, 0, w, h, Paint.withAlpha(0x05090A, (int) (112 * (1 - m) * t)));
        g.fill(0, 0, w, h, Paint.withAlpha(0xF2F7F4, (int) (146 * m * t)));
        Paint.vGradient(g, 0, 0, w, h,
                Paint.withAlpha(0xFFFFFF, (int) (55 * m * t)),
                Paint.withAlpha(Theme.pick(0x000000, 0x17211D), (int) (Theme.mixAlpha(96, 18) * t)));
        g.fill(w - w / 3, 0, w, h / 4,
                Paint.withAlpha(Theme.tintAccent(0x2AD8A5), (int) ((7 * m + 8 * (1 - m)) * t)));
    }

    /** 玻璃面板本体。 */
    public static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int accent, float t) {
        if (w <= 0 || h <= 0) return;
        int r = Math.max(2, Math.min(radius, Math.min(w / 2, h / 2)));
        boolean lean = Quality.soft();
        float m = Theme.morph();

        // 投影：只向下偏移、不向外扩，避免四个角露出灰色硬边
        if (!lean) {
            Paint.roundRect(g, x + 1, y + 6, w - 2, h, r,
                    Paint.withAlpha(0x17211D, (int) (Theme.mixAlpha(28, 20) * t)));
        }
        Paint.roundRect(g, x + 1, y + 3, w - 2, h, r,
                Paint.withAlpha(0x17211D, (int) (Theme.mixAlpha(52, 26) * t)));

        // 玻璃体：浅色模式是暖白，深色模式偏冷深色
        Paint.roundRect(g, x, y, w, h, r, Paint.withAlpha(Theme.panelBody(), (int) (Theme.panelAlpha() * t)));
        // 内部竖向渐变：上亮下暗，塑料/玻璃的厚度感（按圆角内缩，四角不留方块）
        Paint.roundRectVGradient(g, x + 1, y + 1, w - 2, h - 2, Math.max(1, r - 1),
                Paint.withAlpha(Theme.pick(0x263033, 0xFFFFFF), (int) (Theme.mixAlpha(120, 96) * t)),
                Paint.withAlpha(Theme.pick(0x05090A, 0x17211D), (int) (Theme.mixAlpha(140, 18) * t)));
        // 顶部高光带（软渲染下这层最贵也最看不出来，直接省掉）
        if (!lean) {
            Paint.roundRectVGradient(g, x + 2, y + 2, w - 4, Math.min(h - 4, 74), Math.max(1, r - 2),
                    Paint.withAlpha(0xFFFFFF, (int) (Theme.mixAlpha(20, 70) * t)), Paint.withAlpha(0xFFFFFF, 0));
        }

        // 噪点：几条极淡的横纹，模拟磨砂
        for (int i = 0; i < (lean ? 0 : 26); i++) {
            int ny = y + 6 + (int) ((long) (h - 12) * ((i * 37) % 101) / 101);
            if (ny >= y + h - 3) continue;
            int ins = (int) Math.ceil(Paint.insetAt(ny - y, h, r)) + 2;
            if (x + ins >= x + w - ins) continue;
            g.fill(x + ins, ny, x + w - ins, ny + 1,
                    Paint.withAlpha(Theme.pick(0xFFFFFF, 0x17211D),
                            (int) (((i % 3 == 0) ? 4 : 2) * t * (0.55f + 0.45f * m))));
        }

        // 描边 + 内高光：浅色用深色细线，深色用白色细线
        Paint.stroke(g, x, y, w, h, r,
                Paint.withAlpha(Theme.line(), (int) (Theme.mixAlpha(26, 52) * t)));
        Paint.stroke(g, x + 1, y + 1, w - 2, h - 2, Math.max(1, r - 1),
                Paint.withAlpha(0xFFFFFF, (int) (Theme.mixAlpha(10, 82) * t)));
        // 左侧垂直强调条：收进面板里面，跟描边留一点距离，别骑在框线上
        Paint.roundRect(g, x + 3, y + r + 2, 2, Math.max(0, h - (r + 2) * 2), 1,
                Paint.withAlpha(accent, (int) (150 * t)));
        // 收个尾：底部反光（同样贴圆角）
        if (!lean) {
            Paint.roundRectVGradient(g, x + 1, y + h - 26, w - 2, 25, Math.max(1, r - 1),
                    Paint.withAlpha(0xFFFFFF, 0), Paint.withAlpha(0xFFFFFF, (int) (Theme.mixAlpha(9, 70) * t)));
        }
    }

    /** 标题：左侧强调竖条 + 主副标题 + 右侧信息。文字先翻译再量宽，避免外文溢出面板。 */
    public static void header(GuiGraphicsExtractor g, Font font, int x, int y, int w,
                              String title, String subtitle, String rightNote, int accent, int fade) {
        header(g, font, x, y, w, title, subtitle, rightNote, accent, fade, 2);
    }

    public static void header(GuiGraphicsExtractor g, Font font, int x, int y, int w,
                              String title, String subtitle, String rightNote, int accent, int fade,
                              int subtitleLines) {
        String titleText = I18n.tr(title);
        String subtitleText = I18n.tr(subtitle);
        String noteText = rightNote == null ? "" : I18n.tr(rightNote);

        int noteW = 0;
        if (!noteText.isEmpty() && w >= 260) {
            int noteMax = Math.min(w / 3, w - 140);
            noteText = fit(font, noteText, Math.max(40, noteMax));
            noteW = font.width(noteText);
        } else {
            noteText = "";
        }

        int titleMax = w - 22 - (noteW > 0 ? noteW + 18 : 0);
        titleText = fit(font, titleText, Math.max(40, titleMax));

        Paint.roundRect(g, x, y + 1, 3, 20, 2, Paint.withAlpha(accent, fade));
        g.text(font, titleText, x + 11, y + 1, Paint.withAlpha(Theme.ink(), fade), false);
        if (noteW > 0) {
            g.text(font, noteText, x + w - noteW, y + 1,
                    Paint.withAlpha(Theme.inkMuted(), fade), false);
        }

        List<String> lines = wrap(font, subtitleText, Math.max(40, w - 22), Math.max(1, subtitleLines));
        for (int i = 0; i < lines.size(); i++) {
            g.text(font, lines.get(i), x + 11, y + 13 + i * 10,
                    Paint.withAlpha(Theme.inkSoft(), fade), false);
        }
    }

    /** 单行截断，超宽补省略号。 */
    public static String fit(Font font, String s, int maxW) {
        if (s == null || s.isEmpty() || maxW <= 0) return "";
        if (font.width(s) <= maxW) return s;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            if (font.width(b.toString() + s.charAt(i) + "…") > maxW) break;
            b.append(s.charAt(i));
        }
        return b.isEmpty() ? "…" : b + "…";
    }

    /** 按像素宽折行，最多 maxLines 行；最后一行超宽时截断。 */
    private static List<String> wrap(Font font, String s, int maxW, int maxLines) {
        List<String> out = new java.util.ArrayList<>();
        if (s == null || s.isEmpty() || maxW <= 0 || maxLines <= 0) return out;
        String rest = s.trim();
        for (int line = 0; line < maxLines && !rest.isEmpty(); line++) {
            if (font.width(rest) <= maxW || line == maxLines - 1) {
                out.add(fit(font, rest, maxW));
                break;
            }
            int cut = 1;
            int lastSpace = -1;
            for (int i = 0; i < rest.length(); i++) {
                if (font.width(rest.substring(0, i + 1)) > maxW) break;
                cut = i + 1;
                if (rest.charAt(i) == ' ') lastSpace = i;
            }
            if (lastSpace > 2) cut = lastSpace;
            out.add(rest.substring(0, cut).trim());
            rest = rest.substring(cut).trim();
        }
        return out;
    }

    /** 分隔线：1px 亮线 + 下面 1px 暗线，做出凹槽感。 */
    public static void divider(GuiGraphicsExtractor g, int x, int y, int w, int fade) {
        g.fill(x, y, x + w, y + 1,
                Paint.withAlpha(Theme.pick(0xFFFFFF, 0x17211D),
                        Theme.mixAlpha((int) (fade * 0.10f), (int) (fade * 0.16f))));
        g.fill(x, y + 1, x + w, y + 2,
                Paint.withAlpha(Theme.pick(0x000000, 0xFFFFFF),
                        Theme.mixAlpha((int) (fade * 0.22f), (int) (fade * 0.55f))));
    }

    /** 行底板：悬停时透出强调色。 */
    public static void row(GuiGraphicsExtractor g, int x, int y, int w, int h, int accent, boolean hover, float t) {
        if (hover) {
            Paint.roundRect(g, x, y, w, h, 8,
                    Paint.withAlpha(accent, (int) (Theme.mixAlpha(34, 30) * t)));
            Paint.stroke(g, x, y, w, h, 8,
                    Paint.withAlpha(accent, (int) (Theme.mixAlpha(70, 78) * t)));
            Paint.roundRect(g, x + 1, y + 1, 2, Math.max(0, h - 2), 1, Paint.withAlpha(accent, (int) (210 * t)));
        } else {
            Paint.roundRect(g, x, y, w, h, 8,
                    Paint.withAlpha(Theme.pick(0xFFFFFF, 0x17211D), (int) (Theme.mixAlpha(9, 13) * t)));
            if (Theme.light()) {
                Paint.stroke(g, x, y, w, h, 8,
                        Paint.withAlpha(0x17211D, (int) (Theme.morph() * 18 * t)));
            }
        }
    }

    /** 小胶囊（状态值）。 */
    public static void pill(GuiGraphicsExtractor g, Font font, int rightEdge, int y, String text, int color, int fade) {
        int pw = font.width(text) + 14;
        int x = rightEdge - pw;
        Paint.roundRect(g, x, y, pw, 14, 7, Paint.withAlpha(color, (int) (fade * 0.16f)));
        Paint.stroke(g, x, y, pw, 14, 7, Paint.withAlpha(color, (int) (fade * 0.30f)));
        int ink = Theme.pick(color & 0xFFFFFF, Paint.mix(color & 0xFFFFFF, 0x000000, 0.45f));
        g.text(font, text, x + 7, y + 3, Paint.withAlpha(ink, fade), false);
    }
}







