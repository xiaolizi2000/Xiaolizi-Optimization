package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

import java.util.List;
import java.util.Locale;

/** 俯视路径回放：左边是录像信息，右边是按时间重走的 2D 轨迹。 */
public final class ReplayPathScreen extends GlassScreen {

    private final ReplayRecorder.Recording rec;
    private List<ReplayRecorder.Point> points;
    private double time;
    private boolean playing = true;
    private long lastFrame = Util.getMillis();
    private boolean dragging;
    private double distance;
    private int canvasX;
    private int canvasY;
    private int canvasW;
    private int canvasH;
    private int[] playButton;
    private int[] openButton;

    public ReplayPathScreen(Screen parent, ReplayRecorder.Recording rec) {
        super(Component.literal("路径回放"), parent);
        this.rec = rec;
        this.points = rec == null ? List.of() : rec.points();
        this.distance = pathLength(points);
        this.time = 0;
    }

    private double total() {
        double t = rec == null ? 0 : rec.durationMs;
        if (!points.isEmpty()) t = Math.max(t, points.get(points.size() - 1).t);
        return Math.max(1, t);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        long now = Util.getMillis();
        double dt = Math.min(250, Math.max(0, now - lastFrame));
        lastFrame = now;
        if (playing && !dragging) {
            time += dt;
            if (time >= total()) {
                time = total();
                playing = false;
            }
        }
        drawFrame(g);
        drawHeader(g, "路径回放", rec == null ? "" : rec.name,
                playing ? "播放中" : "已暂停");
        drawInfo(g);

        int px = panelX();
        int pw = panelW();
        canvasX = px + pw + 12;
        canvasY = panelY();
        canvasW = Math.max(120, width - canvasX - 14);
        canvasH = panelH();
        drawCanvas(g, mouseX, mouseY);
        drawFooter(g, "空格 播放/暂停 · 左右方向键 ±5 秒 · 拖动进度", "Esc 返回");
    }

    private void drawInfo(GuiGraphicsExtractor g) {
        int x = contentX();
        int w = contentW();
        int y = listTop() + 6;
        String dim = rec == null ? "" : rec.dimText();
        String[][] rows = {
                {"文件", rec == null ? "" : rec.name},
                {"开始", rec == null ? "" : rec.startedText()},
                {"时长", ReplayRecorder.formatDuration((long) total())},
                {"路径点", (points.isEmpty() ? 0 : points.size()) + " 个 / 20Hz"},
                {"路径长度", String.format(Locale.ROOT, "%.1f 格", distance)},
                {"维度", dim.isEmpty() ? "未知" : dim},
                {"视频", rec != null && rec.hasVideo() ? rec.sizeText() : "没有 video.mp4"},
        };
        for (int i = 0; i < rows.length; i++) {
            int ry = y + i * 22;
            g.text(font, rows[i][0], x + 4, ry, Paint.withAlpha(Theme.inkMuted(), fade()), false);
            String v = fit(rows[i][1], w - 88);
            g.text(font, v, x + w - 4 - font.width(v), ry,
                    Paint.withAlpha(i == 6 && rec != null && !rec.hasVideo() ? 0xB06A5B : Theme.ink(), fade()), false);
        }
        int ty = y + rows.length * 22 + 6;
        g.text(font, "路径预览", x + 4, ty, Paint.withAlpha(Theme.inkSoft(), fade()), false);
        g.text(font, ReplayRecorder.durationText((long) time) + " / " + ReplayRecorder.durationText((long) total()),
                x + w - 4 - font.width(ReplayRecorder.durationText((long) total())) - 2,
                ty, Paint.withAlpha(accent(), fade()), false);

        int playY = listBottom() - 30;
        int bw = (w - 8) / 2;
        playButton = new int[]{x, playY, bw, 24};
        openButton = new int[]{x + bw + 8, playY, bw, 24};
        pill(g, playButton, playing ? "暂停" : "播放", rec != null && rec.hasVideo());
        pill(g, openButton, "打开视频", rec != null && rec.hasVideo());
    }

    private void pill(GuiGraphicsExtractor g, int[] r, String label, boolean enabled) {
        Paint.roundRect(g, r[0], r[1], r[2], r[3], 8,
                Paint.withAlpha(enabled ? accent() : Theme.button(), enabled ? 215 : 160));
        g.text(font, label, r[0] + (r[2] - font.width(label)) / 2, r[1] + 8,
                Paint.withAlpha(enabled ? 0xFFFFFF : Theme.inkMuted(), fade()), false);
    }

    private void drawCanvas(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        int fill = Theme.pick(0x0B1316, 0xF7FAF8);
        Paint.roundRect(g, canvasX, canvasY, canvasW, canvasH, radius(),
                Paint.withAlpha(fill, (int) (240 * anim())));
        Paint.stroke(g, canvasX, canvasY, canvasW, canvasH, radius(),
                Paint.withAlpha(Theme.line(), 30));

        int pad = 30;
        int left = canvasX + pad;
        int top = canvasY + pad;
        int right = canvasX + canvasW - pad;
        int bottom = canvasY + canvasH - 64;
        if (right <= left || bottom <= top) return;

        if (points.isEmpty()) {
            g.text(font, "这个录像没有路径数据", canvasX + 24, canvasY + 24,
                    Paint.withAlpha(Theme.inkMuted(), fade()), false);
            drawProgress(g, canvasX + 20, canvasY + canvasH - 44, canvasW - 40);
            return;
        }

        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE;
        double minZ = Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (ReplayRecorder.Point p : points) {
            minX = Math.min(minX, p.x); maxX = Math.max(maxX, p.x);
            minZ = Math.min(minZ, p.z); maxZ = Math.max(maxZ, p.z);
        }
        double span = Math.max(16, Math.max(maxX - minX, maxZ - minZ));
        double cx = (minX + maxX) / 2;
        double cz = (minZ + maxZ) / 2;
        double scale = Math.min(right - left, bottom - top) / span;
        double ox = (left + right) / 2.0;
        double oy = (top + bottom) / 2.0;
        double gridStep = 16;
        while (span / gridStep > 14) gridStep *= 2;

        // 世界网格：细线，给距离一个参照
        int grid = Paint.withAlpha(Theme.inkMuted(), 26);
        for (double gx = Math.floor(minX / gridStep) * gridStep; gx <= maxX + gridStep; gx += gridStep) {
            int sx = (int) Math.round(ox + (gx - cx) * scale);
            if (sx >= left && sx <= right) line(g, sx, top, sx, bottom, grid, 1);
        }
        for (double gz = Math.floor(minZ / gridStep) * gridStep; gz <= maxZ + gridStep; gz += gridStep) {
            int sy = (int) Math.round(oy - (gz - cz) * scale);
            if (sy >= top && sy <= bottom) line(g, left, sy, right, sy, grid, 1);
        }

        // 全路径：淡线
        int full = Paint.withAlpha(Theme.inkMuted(), 95);
        int step = Math.max(1, points.size() / 700);
        int prevX = screenX(points.get(0), cx, ox, scale);
        int prevY = screenY(points.get(0), cz, oy, scale);
        for (int i = step; i < points.size(); i += step) {
            int sx = screenX(points.get(i), cx, ox, scale);
            int sy = screenY(points.get(i), cz, oy, scale);
            line(g, prevX, prevY, sx, sy, full, 1);
            prevX = sx;
            prevY = sy;
        }

        // 已走过：强调线
        int accent = Paint.withAlpha(accent(), 225);
        ReplayRecorder.Point a = pointAt(time);
        int headX = screenX(a, cx, ox, scale);
        int headY = screenY(a, cz, oy, scale);
        double walked = Math.min(time, total());
        int wStep = Math.max(1, points.size() / 500);
        int x0 = screenX(points.get(0), cx, ox, scale);
        int y0 = screenY(points.get(0), cz, oy, scale);
        for (int i = wStep; i < points.size(); i += wStep) {
            if (points.get(i).t > walked) {
                line(g, x0, y0, headX, headY, accent, 2);
                break;
            }
            int sx = screenX(points.get(i), cx, ox, scale);
            int sy = screenY(points.get(i), cz, oy, scale);
            line(g, x0, y0, sx, sy, accent, 2);
            x0 = sx; y0 = sy;
        }

        // 起点、终点
        int sx0 = screenX(points.get(0), cx, ox, scale);
        int sy0 = screenY(points.get(0), cz, oy, scale);
        marker(g, sx0, sy0, 4, Paint.withAlpha(0x3FA46A, 255));
        ReplayRecorder.Point end = points.get(points.size() - 1);
        marker(g, screenX(end, cx, ox, scale), screenY(end, cz, oy, scale), 4,
                Paint.withAlpha(0xE45757, 235));

        // 当前位置 + 朝向
        int yawLen = 9;
        double yaw = Math.toRadians(a.yaw);
        line(g, headX, headY,
                headX + (int) Math.round(-Math.sin(yaw) * yawLen),
                headY + (int) Math.round(Math.cos(yaw) * yawLen),
                Paint.withAlpha(Theme.ink(), 210), 2);
        Paint.roundRect(g, headX - 4, headY - 4, 8, 8, 4, Paint.withAlpha(0xFFFFFF, 245));
        Paint.roundRect(g, headX - 3, headY - 3, 6, 6, 3, Paint.withAlpha(accent(), 255));

        // 比例尺与坐标
        String coords = String.format(Locale.ROOT, "X %.0f  Z %.0f  Y %.0f", a.x, a.z, a.y);
        g.text(font, coords, canvasX + 16, canvasY + 12, Paint.withAlpha(Theme.inkSoft(), fade()), false);
        String gs = String.format(Locale.ROOT, "网格 %d 格", (int) gridStep);
        g.text(font, gs, canvasX + canvasW - 16 - font.width(gs), canvasY + 12,
                Paint.withAlpha(Theme.inkMuted(), fade()), false);

        drawProgress(g, canvasX + 20, canvasY + canvasH - 42, canvasW - 40);
    }

    private void drawProgress(GuiGraphicsExtractor g, int x, int y, int w) {
        double ratio = Math.max(0, Math.min(1, time / total()));
        g.fill(x, y, x + w, y + 3, Paint.withAlpha(Theme.line(), 40));
        g.fill(x, y, x + (int) (w * ratio), y + 3, Paint.withAlpha(accent(), 220));
        int knobX = x + (int) (w * ratio);
        Paint.roundRect(g, knobX - 3, y - 3, 6, 9, 3, Paint.withAlpha(accent(), 245));
        String t = ReplayRecorder.durationText((long) time) + " / " + ReplayRecorder.durationText((long) total());
        g.text(font, t, x + w - font.width(t), y - 16, Paint.withAlpha(Theme.inkSoft(), fade()), false);
    }

    private int screenX(ReplayRecorder.Point p, double cx, double ox, double scale) {
        return (int) Math.round(ox + (p.x - cx) * scale);
    }

    private int screenY(ReplayRecorder.Point p, double cz, double oy, double scale) {
        return (int) Math.round(oy - (p.z - cz) * scale);
    }

    private void marker(GuiGraphicsExtractor g, int x, int y, int r, int color) {
        Paint.roundRect(g, x - r, y - r, r * 2, r * 2, r, color);
        Paint.stroke(g, x - r, y - r, r * 2, r * 2, r, Paint.withAlpha(0xFFFFFF, 140));
    }

    /** Bresenham，只用 fill，1 或 2 像素粗。 */
    private void line(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int color, int thick) {
        int dx = Math.abs(x2 - x1), sx = x1 < x2 ? 1 : -1;
        int dy = -Math.abs(y2 - y1), sy = y1 < y2 ? 1 : -1;
        int err = dx + dy;
        int guard = 0;
        while (guard++ < 20000) {
            g.fill(x1, y1, x1 + thick, y1 + thick, color);
            if (x1 == x2 && y1 == y2) break;
            int e2 = err * 2;
            if (e2 >= dy) { err += dy; x1 += sx; }
            if (e2 <= dx) { err += dx; y1 += sy; }
        }
    }

    private ReplayRecorder.Point pointAt(double ms) {
        if (points.isEmpty()) return new ReplayRecorder.Point(0, 0, 0, 0, 0, 0, "");
        int lo = 0, hi = points.size() - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (points.get(mid).t <= ms) lo = mid; else hi = mid - 1;
        }
        ReplayRecorder.Point p = points.get(lo);
        if (lo + 1 < points.size()) {
            ReplayRecorder.Point n = points.get(lo + 1);
            double d = n.t - p.t;
            if (d > 0 && ms > p.t) {
                float f = (float) Math.min(1, (ms - p.t) / d);
                return new ReplayRecorder.Point((long) ms,
                        p.x + (n.x - p.x) * f, p.y + (n.y - p.y) * f, p.z + (n.z - p.z) * f,
                        p.yaw + (n.yaw - p.yaw) * f, p.pitch + (n.pitch - p.pitch) * f, p.dim);
            }
        }
        return p;
    }

    private double pathLength(List<ReplayRecorder.Point> pts) {
        if (pts.size() < 2) return 0;
        double d = 0;
        ReplayRecorder.Point a = pts.get(0);
        for (int i = 1; i < pts.size(); i++) {
            ReplayRecorder.Point b = pts.get(i);
            d += Math.sqrt(sq(b.x - a.x) + sq(b.y - a.y) + sq(b.z - a.z));
            a = b;
        }
        return d;
    }

    private double sq(double v) {
        return v * v;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        if (!Clicks.isLeft(event)) return super.mouseClicked(event, doubleClick);
        int mx = (int) event.x();
        int my = (int) event.y();
        if (inside(playButton, mx, my)) {
            if (time >= total() - 1) time = 0;
            playing = !playing;
            return true;
        }
        if (inside(openButton, mx, my)) {
            if (rec != null && rec.hasVideo()) ReplayRecorder.openVideo(rec);
            return true;
        }
        if (mx >= canvasX && mx <= canvasX + canvasW && my >= canvasY && my < canvasY + canvasH - 24) {
            dragging = true;
            seekTo(mx);
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (dragging) {
            seekTo((int) event.x());
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (dragging) {
            dragging = false;
            return true;
        }
        return super.mouseReleased(event);
    }

    private void seekTo(int mx) {
        double left = canvasX + 20;
        double right = canvasX + canvasW - 20;
        double rel = (mx - left) / Math.max(1, right - left);
        time = Math.max(0, Math.min(total(), rel * total()));
        playing = false;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == 32) { // space
            if (time >= total() - 1) time = 0;
            playing = !playing;
            return true;
        }
        if (event.key() == 263) { // left
            time = Math.max(0, time - 5000);
            playing = false;
            return true;
        }
        if (event.key() == 262) { // right
            time = Math.min(total(), time + 5000);
            playing = false;
            return true;
        }
        return super.keyPressed(event);
    }

    private boolean inside(int[] r, int x, int y) {
        return r != null && x >= r[0] && x <= r[0] + r[2] && y >= r[1] && y <= r[1] + r[3];
    }

    private String fit(String s, int max) {
        if (s == null) return "";
        if (font.width(s) <= max) return s;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            if (font.width(out.toString() + s.charAt(i) + "…") > max) break;
            out.append(s.charAt(i));
        }
        return out + "…";
    }
}
