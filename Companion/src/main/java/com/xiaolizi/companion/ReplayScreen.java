package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

import java.util.ArrayList;
import java.util.List;

/** 录像回放：开始/停止窗口录像，浏览录像并打开视频或看玩家路径。 */
public final class ReplayScreen extends GlassScreen {

    private List<ReplayRecorder.Recording> items = new ArrayList<>();
    private int selected;
    private double scroll;
    private long refreshedAt;
    private String note = "";
    private long noteAt;
    private long deleteArmedAt;
    private int hitRow = -1;

    private int controlY;
    private int controlH = 54;
    private int rowTopY;

    public ReplayScreen(Screen parent) {
        super(Component.literal("录像回放"), parent);
        StudioFfmpeg.load();
        refresh(true);
    }

    private void refresh(boolean force) {
        if (!force && Util.getMillis() - refreshedAt < 400L) return;
        items = ReplayRecorder.list();
        refreshedAt = Util.getMillis();
        if (selected >= items.size()) selected = Math.max(0, items.size() - 1);
    }

    private void say(String s) {
        note = s == null ? "" : s;
        noteAt = Util.getMillis();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        drawFrame(g);
        refresh(false);
        Minecraft mc = Minecraft.getInstance();
        float t = anim();
        int x = contentX();
        int w = contentW();
        controlY = listTop() + 4;
        rowTopY = controlY + controlH + 10;
        int bottomBarH = 30;
        int listBottom = listBottom() - bottomBarH - 8;
        int rowH = 42;
        int count = items.size();
        double maxScroll = Math.max(0, count * rowH - Math.max(1, listBottom - rowTopY));
        scroll = Math.max(0, Math.min(scroll, maxScroll));

        drawHeader(g, "录像回放", "窗口录像 + 玩家路径，20Hz 采样", "R 开始 / 停止");

        drawControl(g, mc, x, w, t, mouseX, mouseY);
        drawList(g, x, w, rowTopY, listBottom, rowH, mouseX, mouseY, t);
        drawBottom(g, x, w, listBottom + 6, t);
        String hint;
        if (!ReplayRecorder.error().isBlank()) hint = ReplayRecorder.error();
        else if (ReplayRecorder.recording()) hint = "● " + ReplayRecorder.statusText()
                + " · " + ReplayRecorder.sampleCount() + " 个路径点 · 再按 R 保存";
        else hint = note.isBlank() || Util.getMillis() - noteAt > 4000L
                ? "录像保存在 config/xiaolizi-replay/recordings"
                : note;
        drawFooter(g, hint, ReplayRecorder.recording() ? "FFmpeg " + StudioFfmpeg.version() : null);
    }

    private void drawControl(GuiGraphicsExtractor g, Minecraft mc, int x, int w, float t,
                             int mouseX, int mouseY) {
        boolean active = ReplayRecorder.recording();
        boolean canStart = mc.player != null && mc.level != null;
        int fill = Theme.pick(0x101A1D, 0xFFFFFF);
        Paint.roundRect(g, x, controlY, w, controlH, 12, Paint.withAlpha(fill, (int) (245 * t)));
        Paint.stroke(g, x, controlY, w, controlH, 12,
                Paint.withAlpha(active ? 0xE45757 : Theme.line(), (int) ((active ? 70 : 26) * t)));
        g.fill(x, controlY + 8, x + 3, controlY + controlH - 8,
                Paint.withAlpha(active ? 0xE45757 : accent(), (int) (210 * t)));

        String state = active ? "● 正在录制" : (canStart ? "准备录制" : "进入世界后可录制");
        g.text(font, state, x + 14, controlY + 10,
                Paint.withAlpha(active ? 0xE45757 : Theme.ink(), fade()), false);
        String sub = active
                ? ReplayRecorder.durationText(ReplayRecorder.elapsedMs()) + " · "
                + ReplayRecorder.sampleCount() + " 个路径点 · " + ReplayRecorder.sizeHint()
                : StudioFfmpeg.ready() ? "抓取 Minecraft 窗口，同时记录坐标与视角"
                : "FFmpeg 未连接，先去剪辑室指定目录";
        g.text(font, fit(sub, w - 118), x + 14, controlY + 28,
                Paint.withAlpha(active ? Theme.inkSoft() : Theme.inkMuted(), fade()), false);
        g.text(font, active ? "R 保存" : "R 开始", x + 14, controlY + 41,
                Paint.withAlpha(Theme.inkMuted(), fade()), false);

        int bw = 82;
        int bx = x + w - bw - 12;
        int by = controlY + 13;
        boolean hover = mouseX >= bx && mouseX <= bx + bw && mouseY >= by && mouseY <= by + 26;
        Paint.roundRect(g, bx, by, bw, 26, 9, Paint.withAlpha(
                active ? 0xD9534F : (canStart ? accent() : Theme.button()),
                (int) ((canStart || active ? 235 : 160) * t)));
        String label = active ? "停止" : "开始";
        g.text(font, label, bx + (bw - font.width(label)) / 2, by + 9,
                Paint.withAlpha(active || canStart ? 0xFFFFFF : Theme.inkMuted(), fade()), false);
        if (hover && (canStart || active)) {
            Paint.stroke(g, bx, by, bw, 26, 9, Paint.withAlpha(0xFFFFFF, 80));
        }
        controlButton = new int[]{bx, by, bw, 26};
    }

    private int[] controlButton;

    private void drawList(GuiGraphicsExtractor g, int x, int w, int top, int bottom, int rowH,
                         int mouseX, int mouseY, float t) {
        hitRow = -1;
        if (items.isEmpty()) {
            g.text(font, "还没有录像，按 R 或点右侧「开始」", x + 4, top + 8,
                    Paint.withAlpha(Theme.inkMuted(), fade()), false);
            return;
        }
        int first = (int) (scroll / rowH);
        int last = Math.min(items.size(), first + (bottom - top) / rowH + 2);
        for (int i = first; i < last; i++) {
            ReplayRecorder.Recording r = items.get(i);
            int y = top + i * rowH - (int) scroll;
            if (y + rowH < top || y > bottom) continue;
            boolean hover = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY < y + rowH - 3;
            if (hover) hitRow = i;
            boolean sel = i == selected;
            int fill = Theme.pick(
                    (sel ? 0x152823 : (hover ? 0x182428 : 0x10191C)),
                    (sel ? 0xE0F2E8 : (hover ? 0xF5F8F6 : 0xFFFFFF)));
            Paint.roundRect(g, x, y, w, rowH - 3, 10, Paint.withAlpha(fill, (int) (245 * t)));
            Paint.stroke(g, x, y, w, rowH - 3, 10,
                    Paint.withAlpha(sel ? accent() : Theme.line(), (int) ((sel ? 80 : 22) * t)));
            if (sel) g.fill(x + 4, y + 7, x + 6, y + rowH - 10, Paint.withAlpha(accent(), fade()));

            String name = fit(r.name, w - 148);
            g.text(font, name, x + 14, y + 7,
                    Paint.withAlpha(sel ? Theme.ink() : Theme.inkSoft(), fade()), false);
            String meta = r.startedText().substring(Math.max(0, r.startedText().length() - 5))
                    + " · " + ReplayRecorder.durationText(r.durationMs)
                    + " · " + r.sizeText();
            g.text(font, meta, x + 14, y + 21,
                    Paint.withAlpha(Theme.inkMuted(), fade()), false);
            String right = r.hasVideo() ? "MP4" : "无视频";
            g.text(font, right, x + w - 14 - font.width(right), y + 7,
                    Paint.withAlpha(r.hasVideo() ? accentInk() : 0xB06A5B, fade()), false);
            String pts = r.points + " 点";
            g.text(font, pts, x + w - 14 - font.width(pts), y + 21,
                    Paint.withAlpha(Theme.inkMuted(), fade()), false);
        }
        if (items.size() * rowH > bottom - top) {
            int barH = Math.max(18, (bottom - top) * (bottom - top) / (items.size() * rowH));
            int barY = top + (int) (scroll * ((bottom - top) - barH) / Math.max(1, items.size() * rowH - (bottom - top)));
            g.fill(x + w - 4, top, x + w - 2, bottom, Paint.withAlpha(Theme.line(), 32));
            g.fill(x + w - 4, barY, x + w - 2, barY + barH, Paint.withAlpha(accent(), 110));
        }
    }

    private int[] actionRects;

    private void drawBottom(GuiGraphicsExtractor g, int x, int w, int y, float t) {
        String[] labels = {"打开视频", "看路径", "文件夹", "删除"};
        int gap = 6;
        int bw = (w - gap * 3) / 4;
        actionRects = new int[4];
        for (int i = 0; i < labels.length; i++) {
            int bx = x + i * (bw + gap);
            int by = y;
            boolean enabled = selected >= 0 && selected < items.size();
            if (i == 3 && deleteArmedAt > 0 && Util.getMillis() - deleteArmedAt < 4000) {
                labels[i] = "确认删除";
            }
            Paint.roundRect(g, bx, by, bw, 24, 8,
                    Paint.withAlpha(enabled ? Theme.button() : Theme.surfaceSoft(), (int) (230 * t)));
            Paint.stroke(g, bx, by, bw, 24, 8, Paint.withAlpha(Theme.line(), 24));
            g.text(font, labels[i], bx + (bw - font.width(labels[i])) / 2, by + 8,
                    Paint.withAlpha(enabled ? Theme.inkSoft() : Theme.inkMuted(), fade()), false);
            actionRects[i] = bx;
        }
        actionY = y;
    }

    private int actionY;

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        if (!Clicks.isLeft(event)) return super.mouseClicked(event, doubleClick);
        int mx = (int) event.x();
        int my = (int) event.y();
        if (inside(controlButton, mx, my)) {
            Minecraft mc = Minecraft.getInstance();
            if (ReplayRecorder.recording()) {
                ReplayRecorder.stop(mc);
                say("已保存");
            } else {
                if (ReplayRecorder.start(mc)) say("开始录像");
                else say(ReplayRecorder.error());
            }
            refresh(true);
            return true;
        }
        if (hitRow >= 0) {
            selected = hitRow;
            if (doubleClick) openPath();
            return true;
        }
        if (actionRects != null && my >= actionY && my <= actionY + 24) {
            for (int i = 0; i < actionRects.length; i++) {
                int bx = actionRects[i];
                int bw = (contentW() - 18) / 4;
                if (mx >= bx && mx <= bx + bw) {
                    action(i);
                    return true;
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    private void action(int i) {
        if (selected < 0 || selected >= items.size()) {
            say("先选一个录像");
            return;
        }
        ReplayRecorder.Recording r = items.get(selected);
        switch (i) {
            case 0 -> {
                if (r.hasVideo()) {
                    ReplayRecorder.openVideo(r);
                    say("已用系统播放器打开");
                } else say("这个录像没有 video.mp4");
            }
            case 1 -> openPath();
            case 2 -> {
                ReplayRecorder.openFolder(r);
                say("已打开录像目录");
            }
            case 3 -> {
                long now = Util.getMillis();
                if (deleteArmedAt > 0 && now - deleteArmedAt < 4000) {
                    deleteArmedAt = 0;
                    if (ReplayRecorder.delete(r)) {
                        say("已删除");
                        refresh(true);
                    } else say(ReplayRecorder.error());
                } else {
                    deleteArmedAt = now;
                    say("再点一次「确认删除」");
                }
            }
            default -> {
            }
        }
    }

    private void openPath() {
        if (selected < 0 || selected >= items.size()) {
            say("先选一个录像");
            return;
        }
        Minecraft.getInstance().setScreenAndShow(new ReplayPathScreen(this, items.get(selected)));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        scroll -= scrollY * 28;
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == 18) { // R
            Minecraft mc = Minecraft.getInstance();
            if (ReplayRecorder.recording()) {
                ReplayRecorder.stop(mc);
                say("已保存");
            } else if (ReplayRecorder.start(mc)) {
                say("开始录像");
            } else say(ReplayRecorder.error());
            refresh(true);
            return true;
        }
        if (event.key() == 264) return true;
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

    private int accentInk() {
        int a = accent() & 0xFFFFFF;
        return Theme.pick(a, Paint.mix(a, 0x000000, 0.38f));
    }
}
