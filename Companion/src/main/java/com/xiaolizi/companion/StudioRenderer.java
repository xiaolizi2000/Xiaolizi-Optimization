package com.xiaolizi.companion;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.RescaleOp;

/**
 * 合成器：把时间线上的素材、变换、关键帧、转场、滤镜和字幕画成一张画面。
 *
 * <p>预览和导出共用同一个渲染函数，所以“看到什么就导出什么”。
 * 画面坐标全部用 0..1 的相对值，换分辨率不会跑位。</p>
 */
public final class StudioRenderer {

    private StudioRenderer() {
    }

    public static BufferedImage render(StudioProject p, double time, int width, int height) {
        return render(p, time, width, height, java.util.Map.of());
    }

    /** 预览播放可以把已经解好的当前帧直接传进来，避免渲染线程重复解码。 */
    public static BufferedImage render(StudioProject p, double time, int width, int height,
                                       java.util.Map<String, BufferedImage> supplied) {
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setColor(Color.BLACK);
        g.fillRect(0, 0, width, height);

        // 底层先画，V2 / 字幕后画；音频轨只参与导出音轨，不参与画面
        for (StudioProject.Clip c : p.clips) {
            if (c == null || c.isAudio()) continue;
            if (time < c.start || time >= c.start + c.length) continue;
            drawClip(g, p, c, time, width, height, supplied);
        }
        g.dispose();
        return out;
    }

    private static void drawClip(Graphics2D g, StudioProject p, StudioProject.Clip c,
                                 double time, int width, int height,
                                 java.util.Map<String, BufferedImage> supplied) {
        double local = time - c.start;
        double[] a = c.sample(local);
        double alpha = a[4];
        if (c.fadeIn > 0 && local < c.fadeIn) alpha *= local / c.fadeIn;
        double tail = c.length - local;
        if (c.fadeOut > 0 && tail < c.fadeOut) alpha *= tail / c.fadeOut;

        // 转场：入场/出场各占 transitionDur，取更小的进度
        double inP = 1;
        double outP = 1;
        double td = Math.max(0.05, c.transitionDur);
        if (c.transitionIn > 0) inP = clamp(local / td);
        if (c.transitionOut > 0) outP = clamp(tail / td);
        double trans = Math.min(inP, outP);
        double offsetX = 0;
        double offsetY = 0;
        double zoom = 1;
        double wipe = 1;
        int tin = c.transitionIn;
        int tout = c.transitionOut;
        int type = local < td && tin > 0 ? tin : (tail < td && tout > 0 ? tout : 0);
        if (type == 1) alpha *= trans;
        else if (type == 2) offsetX = -(1 - trans) * width;
        else if (type == 3) offsetX = (1 - trans) * width;
        else if (type == 4) offsetY = -(1 - trans) * height;
        else if (type == 5) {
            zoom = 0.82 + 0.18 * trans;
            alpha *= trans;
        } else if (type == 6) {
            wipe = trans;
            alpha *= Math.min(1, trans * 2);
        }
        alpha = clamp(alpha);

        if (c.isText()) {
            drawText(g, c, a, alpha, width, height, offsetX, offsetY, zoom, wipe, local);
            return;
        }
        StudioProject.Media m = p.findMedia(c.mediaId);
        if (m == null || !"video".equals(m.type) && !"image".equals(m.type)) return;
        double sec = c.srcIn + local * c.speed;
        BufferedImage img = supplied == null ? null : supplied.get(c.id);
        if (img == null && supplied != null) img = supplied.get(c.mediaId);
        if (img == null) img = StudioMedia.frame(m, sec);
        if (img == null) return;
        if (c.filter != 0) img = filterImage(img, c.filter);

        int cw = Math.max(1, (int) Math.round(a[2] * width * zoom));
        int ch = Math.max(1, (int) Math.round(a[3] * height * zoom));
        int cx = (int) Math.round(a[0] * width + a[2] * width / 2.0 + offsetX);
        int cy = (int) Math.round(a[1] * height + a[3] * height / 2.0 + offsetY);
        int ix = (int) Math.round(-cw / 2.0);
        int iy = (int) Math.round(-ch / 2.0);

        java.awt.Composite old = g.getComposite();
        Shape oldClip = g.getClip();
        g.setComposite(AlphaComposite.SrcOver.derive((float) alpha));
        g.translate(cx, cy);
        g.rotate(Math.toRadians(a[5]));
        if (wipe < 1) {
            g.clipRect(ix, iy, Math.max(1, (int) (cw * wipe)), ch);
        }
        if (c.corner > 0) {
            double cr = c.corner * Math.min(cw, ch);
            g.clip(new RoundRectangle2D.Double(ix, iy, cw, ch, cr, cr));
        }
        g.drawImage(img, ix, iy, cw, ch, null);
        g.setClip(oldClip);
        g.rotate(-Math.toRadians(a[5]));
        g.translate(-cx, -cy);
        g.setComposite(old);
    }

    private static void drawText(Graphics2D g, StudioProject.Clip c, double[] a, double alpha,
                                 int width, int height, double offsetX, double offsetY, double zoom,
                                 double wipe, double local) {
        String text = c.text == null || c.text.isEmpty() ? "双击输入字幕" : c.text;
        if (c.textAnim == 3) {
            int n = (int) Math.round(text.length() * clamp(local / Math.max(0.25, c.length * 0.55)));
            text = text.substring(0, Math.max(1, Math.min(text.length(), n)));
        }
        int size = Math.max(8, (int) Math.round(c.fontSize * height / 720.0 * zoom));
        Font font = new Font("Microsoft YaHei", Font.BOLD, size);
        g.setFont(font);
        FontMetrics fm = g.getFontMetrics();
        int tw = fm.stringWidth(text);
        int th = fm.getHeight();
        int boxX = (int) Math.round(a[0] * width + offsetX);
        int boxW = Math.max(1, (int) Math.round(a[2] * width));
        int boxY = (int) Math.round(a[1] * height + offsetY);
        int boxH = Math.max(1, (int) Math.round(a[3] * height));
        int x = boxX + 4;
        if (c.align == 1) x = boxX + (boxW - tw) / 2;
        else if (c.align == 2) x = boxX + boxW - tw - 4;
        int y = boxY + boxH / 2 + fm.getAscent() / 2 - 2;
        if (c.textAnim == 2) y += (int) ((1 - clamp(local / Math.max(0.2, c.transitionDur))) * 24);
        if (c.textAnim == 1) alpha *= clamp(local / Math.max(0.2, c.transitionDur));

        java.awt.Composite old = g.getComposite();
        Shape oldClip = g.getClip();
        g.setComposite(AlphaComposite.SrcOver.derive((float) clamp(alpha)));
        if (wipe < 1) g.clipRect(boxX, boxY, Math.max(1, (int) (boxW * wipe)), boxH);
        if (c.textBg == 1) {
            g.setColor(new Color(0, 0, 0, 150));
            g.fillRect(boxX - 4, y - fm.getAscent() - 2, tw + 8, th + 2);
        } else if (c.textBg == 2) {
            g.setColor(new Color(0, 0, 0, 150));
            g.fillRoundRect(boxX - 8, y - fm.getAscent() - 4, tw + 16, th + 6, 10, 10);
        }
        if (c.textStroke == 1) {
            g.setColor(new Color(0, 0, 0, 210));
            for (int dx = -2; dx <= 2; dx += 2) {
                for (int dy = -2; dy <= 2; dy += 2) {
                    if (dx == 0 && dy == 0) continue;
                    g.drawString(text, x + dx, y + dy);
                }
            }
        } else if (c.textStroke == 2) {
            g.setColor(new Color(0, 0, 0, 190));
            g.drawString(text, x + 2, y + 2);
        }
        g.setColor(new Color(c.textColor, true));
        g.drawString(text, x, y);
        g.setClip(oldClip);
        g.setComposite(old);
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }

    public static String filterName(int f) {
        return switch (f) {
            case 1 -> "黑白";
            case 2 -> "暖色";
            case 3 -> "冷色";
            case 4 -> "褪色";
            case 5 -> "高对比";
            case 6 -> "低饱和";
            case 7 -> "复古";
            case 8 -> "夜景";
            case 9 -> "胶片";
            case 10 -> "鲜亮";
            default -> "原片";
        };
    }

    public static int filterCount() {
        return 11;
    }

    private static BufferedImage filterImage(BufferedImage src, int filter) {
        if (filter == 0) return src;
        int w = src.getWidth();
        int h = src.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        if (filter == 2 || filter == 3 || filter == 4 || filter == 8) {
            float[] scales;
            float[] offsets;
            if (filter == 2) {
                scales = new float[]{1.10f, 1.00f, 0.82f, 1f};
                offsets = new float[]{8f, 4f, 0f, 0f};
            } else if (filter == 3) {
                scales = new float[]{0.82f, 1.00f, 1.12f, 1f};
                offsets = new float[]{0f, 2f, 8f, 0f};
            } else if (filter == 8) {
                scales = new float[]{0.72f, 0.82f, 1.08f, 1f};
                offsets = new float[]{-8f, -4f, 10f, 0f};
            } else {
                scales = new float[]{1.02f, 0.96f, 0.88f, 1f};
                offsets = new float[]{10f, 6f, 0f, 0f};
            }
            RescaleOp op = new RescaleOp(scales, offsets, null);
            op.filter(src, out);
            return out;
        }
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = src.getRGB(x, y);
                int alpha = (argb >>> 24) & 0xFF;
                int r = (argb >> 16) & 0xFF;
                int gg = (argb >> 8) & 0xFF;
                int b = argb & 0xFF;
                if (filter == 1) {
                    int v = (r * 30 + gg * 59 + b * 11) / 100;
                    r = gg = b = v;
                } else if (filter == 5) {
                    r = contrast(r, 1.6f);
                    gg = contrast(gg, 1.6f);
                    b = contrast(b, 1.6f);
                } else if (filter == 6) {
                    int v = (r * 30 + gg * 59 + b * 11) / 100;
                    r = (int) (v + (r - v) * 0.45f);
                    gg = (int) (v + (gg - v) * 0.45f);
                    b = (int) (v + (b - v) * 0.45f);
                } else if (filter == 7) {
                    int nr = Math.min(255, (int) (r * 1.05 + 18));
                    int ng = Math.min(255, (int) (gg * 0.92 + 8));
                    int nb = Math.min(255, (int) (b * 0.78));
                    r = nr;
                    gg = ng;
                    b = nb;
                } else if (filter == 9) {
                    int nr = Math.min(255, (int) (r * 1.02 + 6));
                    int ng = Math.min(255, (int) (gg * 1.0 + 4));
                    int nb = Math.min(255, (int) (b * 0.92 + 12));
                    r = nr;
                    gg = ng;
                    b = nb;
                } else if (filter == 10) {
                    int v = (r * 30 + gg * 59 + b * 11) / 100;
                    r = clamp255((int) (v + (r - v) * 1.35f) + 6);
                    gg = clamp255((int) (v + (gg - v) * 1.35f) + 6);
                    b = clamp255((int) (v + (b - v) * 1.35f) + 6);
                }
                out.setRGB(x, y, (alpha << 24) | (r << 16) | (gg << 8) | b);
            }
        }
        return out;
    }

    private static int contrast(int v, float k) {
        return clamp255((int) ((v - 128) * k + 128));
    }

    private static int clamp255(int v) {
        return Math.max(0, Math.min(255, v));
    }
}
