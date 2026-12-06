package com.xiaolizi.companion;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * 一点点绘制原语：圆角、渐变边、缓动。只依赖原版 fill，不引任何外部库。
 *
 * <p>这块是每帧都跑的，所以圆角都按"中间一整块 + 上下两段圆角行"来画，
 * 只有 2r 行需要逐行算覆盖率，不会整块面板逐行 fill 上千次。</p>
 */
public final class Paint {

    private Paint() {
    }

    public static int withAlpha(int argb, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (argb & 0xFFFFFF);
    }

    public static int mix(int rgbA, int rgbB, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int r = (int) (((rgbA >> 16) & 0xFF) * (1 - t) + ((rgbB >> 16) & 0xFF) * t);
        int g = (int) (((rgbA >> 8) & 0xFF) * (1 - t) + ((rgbB >> 8) & 0xFF) * t);
        int b = (int) ((rgbA & 0xFF) * (1 - t) + (rgbB & 0xFF) * t);
        return (r << 16) | (g << 8) | b;
    }

    public static float easeOut(float t) {
        t = Math.max(0f, Math.min(1f, t));
        float inv = 1f - t;
        return 1f - inv * inv * inv;
    }

    /** 圆角矩形：直边部分一次 fill，只有上下两段圆角逐行做覆盖率抗锯齿。 */
    public static void roundRect(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int argb) {
        if (w <= 0 || h <= 0) return;
        int a = (argb >>> 24) & 0xFF;
        if (a <= 0) return;
        int r = Math.max(0, Math.min(radius, Math.min(w / 2, h / 2)));
        if (r == 0) {
            g.fill(x, y, x + w, y + h, argb);
            return;
        }
        int rgb = argb & 0xFFFFFF;
        int coreTop = r;
        int coreBottom = h - r;
        if (coreBottom > coreTop) {
            g.fill(x, y + coreTop, x + w, y + coreBottom, argb);
        }
        for (int dy = 0; dy < r; dy++) {
            roundRow(g, x, y + dy, w, h, r, dy, argb, rgb, a);
        }
        for (int dy = Math.max(coreBottom, 0); dy < h; dy++) {
            roundRow(g, x, y + dy, w, h, r, dy, argb, rgb, a);
        }
    }

    /** 单个圆角行：带覆盖率抗锯齿。 */
    private static void roundRow(GuiGraphicsExtractor g, int x, int py, int w, int h, int r,
                                 int dy, int argb, int rgb, int a) {
        double f = insetForRow(dy, h, r);
        int i = (int) Math.floor(f);
        float cover = (float) (i + 1 - f);
        int x0 = x + Math.max(0, i);
        int x1 = x + w - Math.max(0, i) - 1;
        if (x0 > x1) return;
        if (cover >= 0.999f) {
            g.fill(x0, py, x1 + 1, py + 1, argb);
        } else {
            int edge = withAlpha(rgb, (int) (a * cover));
            g.fill(x0, py, x0 + 1, py + 1, edge);
            if (x1 > x0) g.fill(x1, py, x1 + 1, py + 1, edge);
            if (x1 - 1 >= x0 + 1) g.fill(x0 + 1, py, x1, py + 1, argb);
        }
    }

    /** 某一行在圆角处的浮点内缩量。 */
    private static double insetForRow(int dy, int h, int r) {
        if (r <= 0) return 0;
        if (dy < r) {
            double d = r - dy - 0.5;
            return r - Math.sqrt(Math.max(0.0, (double) r * r - d * d));
        }
        if (dy >= h - r) {
            double d = r - (h - dy) - 0.5;
            return r - Math.sqrt(Math.max(0.0, (double) r * r - d * d));
        }
        return 0;
    }

    /** 某一行在圆角处的浮点内缩量。 */
    public static double insetAt(int dy, int h, int r) {
        return insetForRow(dy, h, r);
    }

    /** 圆角竖向渐变：直边按 3px 一段近似，圆角处逐行内缩，四角不会露出方形色块。 */
    public static void roundRectVGradient(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius,
                                          int topArgb, int bottomArgb) {
        if (w <= 0 || h <= 0) return;
        int a0 = (topArgb >>> 24) & 0xFF;
        int a1 = (bottomArgb >>> 24) & 0xFF;
        if (a0 <= 0 && a1 <= 0) return;
        int rr = Math.max(0, Math.min(radius, Math.min(w / 2, h / 2)));
        if (rr == 0) {
            vGradient(g, x, y, w, h, topArgb, bottomArgb);
            return;
        }
        int coreTop = rr;
        int coreBottom = h - rr;
        if (coreBottom > coreTop) {
            int step = Quality.gradientStep();
            for (int py = coreTop; py < coreBottom; py += step) {
                int py2 = Math.min(coreBottom, py + step);
                float t = h == 1 ? 0f : (float) ((py + py2) * 0.5f) / (h - 1);
                int color = withAlpha(mix(topArgb, bottomArgb, t), (int) (a0 * (1 - t) + a1 * t));
                if (((color >>> 24) & 0xFF) <= 0) continue;
                g.fill(x, y + py, x + w, y + py2, color);
            }
        }
        for (int dy = 0; dy < rr; dy++) {
            gradientRow(g, x, y + dy, w, h, rr, dy, topArgb, bottomArgb, a0, a1);
        }
        for (int dy = Math.max(coreBottom, 0); dy < h; dy++) {
            gradientRow(g, x, y + dy, w, h, rr, dy, topArgb, bottomArgb, a0, a1);
        }
    }

    private static void gradientRow(GuiGraphicsExtractor g, int x, int py, int w, int h, int rr, int dy,
                                    int topArgb, int bottomArgb, int a0, int a1) {
        float t = h == 1 ? 0f : (float) dy / (h - 1);
        int color = withAlpha(mix(topArgb, bottomArgb, t), (int) (a0 * (1 - t) + a1 * t));
        int alpha = (color >>> 24) & 0xFF;
        if (alpha <= 0) return;
        double f = insetForRow(dy, h, rr);
        int i = (int) Math.floor(f);
        float cover = (f <= 0.001) ? 1f : (float) (i + 1 - f);
        int x0 = x + Math.max(0, i);
        int x1 = x + w - Math.max(0, i) - 1;
        if (x0 > x1) return;
        if (cover >= 0.999f) {
            g.fill(x0, py, x1 + 1, py + 1, color);
        } else {
            int rgb = color & 0xFFFFFF;
            g.fill(x0, py, x0 + 1, py + 1, withAlpha(rgb, (int) (alpha * cover)));
            g.fill(x1, py, x1 + 1, py + 1, withAlpha(rgb, (int) (alpha * cover)));
            if (x1 - 1 >= x0 + 1) g.fill(x0 + 1, py, x1, py + 1, color);
        }
    }

    /** 1px 圆角描边（只画边，不填充内部），直边两条竖线，圆角处逐行。 */
    public static void stroke(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int argb) {
        if (w <= 0 || h <= 0) return;
        int a = (argb >>> 24) & 0xFF;
        if (a <= 0) return;
        int rgb = argb & 0xFFFFFF;
        int r = Math.max(0, Math.min(radius, Math.min(w / 2, h / 2)));
        int coreTop = r;
        int coreBottom = h - r;
        if (coreBottom > coreTop) {
            g.fill(x, y + coreTop, x + 1, y + coreBottom, argb);
            g.fill(x + w - 1, y + coreTop, x + w, y + coreBottom, argb);
        }
        for (int dy = 0; dy < r; dy++) {
            strokeRow(g, x, y + dy, w, h, r, dy, argb, rgb, a);
        }
        for (int dy = Math.max(coreBottom, 0); dy < h; dy++) {
            strokeRow(g, x, y + dy, w, h, r, dy, argb, rgb, a);
        }
    }

    private static void strokeRow(GuiGraphicsExtractor g, int x, int py, int w, int h, int r,
                                  int dy, int argb, int rgb, int a) {
        double f = insetForRow(dy, h, r);
        int i = (int) Math.floor(f);
        float cover = f <= 0.001 ? 1f : (float) (i + 1 - f);
        int x0 = x + Math.max(0, i);
        int x1 = x + w - Math.max(0, i) - 1;
        if (x0 > x1) return;
        int edge = withAlpha(rgb, (int) (a * Math.min(1f, cover)));
        if (dy == 0 || dy == h - 1) {
            g.fill(x0, py, x0 + 1, py + 1, edge);
            g.fill(x1, py, x1 + 1, py + 1, edge);
            if (x1 - 1 >= x0 + 1) g.fill(x0 + 1, py, x1, py + 1, argb);
        } else {
            g.fill(x0, py, x0 + 1, py + 1, edge);
            g.fill(x1, py, x1 + 1, py + 1, edge);
        }
    }

    /** 兼容旧调用：现在画的是真正的描边。 */
    public static void roundRectOutline(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int argb) {
        stroke(g, x, y, w, h, radius, argb);
    }

    /** 竖向渐变（分段近似，段数按高度自适应，最多 48 段）。 */
    public static void vGradient(GuiGraphicsExtractor g, int x, int y, int w, int h, int topArgb, int bottomArgb) {
        if (w <= 0 || h <= 0) return;
        int segments = Math.max(1, Math.min(48, Math.max(1, h / 2)));
        for (int i = 0; i < segments; i++) {
            float t = segments == 1 ? 0f : (float) i / (segments - 1);
            int color = withAlpha(mix(topArgb, bottomArgb, t),
                    (int) (((topArgb >>> 24) & 0xFF) * (1 - t) + ((bottomArgb >>> 24) & 0xFF) * t));
            int y0 = y + (int) ((long) h * i / segments);
            int y1 = y + (int) ((long) h * (i + 1) / segments);
            g.fill(x, y0, x + w, y1, color);
        }
    }

    /** 两层柔和投影，做出"浮起来"的感觉。 */
    public static void shadow(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int alpha) {
        roundRect(g, x - 3, y + 4, w + 6, h + 4, radius + 3, withAlpha(0x000000, alpha / 3));
        roundRect(g, x - 1, y + 2, w + 2, h + 2, radius + 1, withAlpha(0x000000, alpha / 2));
    }

    /** 横向渐变条（用 24 段近似，够顺滑也不吃性能）。 */
    public static void hGradient(GuiGraphicsExtractor g, int x, int y, int w, int h, int leftArgb, int rightArgb) {
        int segments = Math.max(1, Math.min(48, w / 2));
        for (int i = 0; i < segments; i++) {
            float t = segments == 1 ? 0f : (float) i / (segments - 1);
            int color = withAlpha(mix(leftArgb, rightArgb, t), (int) (((leftArgb >>> 24) & 0xFF) * (1 - t) + ((rightArgb >>> 24) & 0xFF) * t));
            int x0 = x + (int) ((long) w * i / segments);
            int x1 = x + (int) ((long) w * (i + 1) / segments);
            g.fill(x0, y, x1, y + h, color);
        }
    }

    /** 草方块小图标，纯 fill 拼出来的像素画。 */
    public static void grassBlock(GuiGraphicsExtractor g, int x, int y, int size, int alpha) {
        int unit = Math.max(1, size / 12);
        int s = unit * 12;
        int top = withAlpha(0x6FCE4A, alpha);
        int topDark = withAlpha(0x4FA836, alpha);
        int dirt = withAlpha(0x9A7350, alpha);
        int dirtDark = withAlpha(0x7A5940, alpha);
        int edge = withAlpha(0x2B3A2A, Math.min(255, alpha + 40));

        g.fill(x, y, x + s, y + s, edge);
        g.fill(x + unit, y + unit, x + s - unit, y + 4 * unit, top);
        g.fill(x + unit, y + 4 * unit, x + s - unit, y + s - unit, dirt);
        // 草叶参差
        g.fill(x + unit, y + 4 * unit, x + 3 * unit, y + 5 * unit, topDark);
        g.fill(x + 6 * unit, y + 4 * unit, x + s - unit, y + 5 * unit, topDark);
        // 泥土颗粒
        g.fill(x + 3 * unit, y + 6 * unit, x + 5 * unit, y + 7 * unit, dirtDark);
        g.fill(x + 7 * unit, y + 9 * unit, x + 9 * unit, y + 10 * unit, dirtDark);
        g.fill(x + 2 * unit, y + 10 * unit, x + 3 * unit, y + 11 * unit, dirtDark);
    }
}

