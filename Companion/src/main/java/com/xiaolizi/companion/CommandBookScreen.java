package com.xiaolizi.companion;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

import java.util.List;

/**
 * 指令大全：原版指令（不含 /xl）的左侧抽屉列表，点一行复制示例。
 *
 * <p>列表来自服务器下发的指令树，所以"有没有权限、装了什么数据包"都能反映出来；
 * 中文说明来自 {@link VanillaCommandZh}。标题屏没有连接时显示"未连接"。</p>
 */
public final class CommandBookScreen extends GlassScreen {

    private static final int ROW_H = 36;

    private final List<VanillaCommandZh.Cmd> cmds;
    private double scroll = 0;
    private String notice = "";
    private long noticeAt = 0;

    public CommandBookScreen(Screen parent) {
        super(Component.literal("指令大全"), parent);
        this.cmds = VanillaCommandZh.build();
    }

    private int viewH() {
        return Math.max(20, listBottom() - listTop());
    }

    private double maxScroll() {
        return Math.max(0, cmds.size() * ROW_H - viewH());
    }

    @Override
    protected void init() {
        scroll = 0;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        drawFrame(g);
        float t = anim();
        int f = fade();
        int x = contentX();
        int w = contentW();

        String count = cmds.isEmpty() ? "未连接" : cmds.size() + " 条";
        drawHeader(g, "指令大全", "原版指令及中文说明", count);

        int top = listTop();
        int bottom = listBottom();
        if (scroll < 0) scroll = 0;
        if (scroll > maxScroll()) scroll = maxScroll();

        if (cmds.isEmpty()) {
            g.text(font, "进入世界后加载指令列表", x + 6, top + 8, Paint.withAlpha(Theme.inkMuted(), f), false);
        }

        int y = (int) (top - scroll);
        g.enableScissor(x, top - 2, x + w, bottom + 2);
        try {
            for (VanillaCommandZh.Cmd c : cmds) {
                if (y + ROW_H >= top && y <= bottom) {
                    drawRow(g, c, x, y, w, mouseX, mouseY, t);
                }
                y += ROW_H;
            }
        } finally {
            g.disableScissor();
        }

        if (maxScroll() > 1) {
            int trackX = panelX() + panelW() - 9;
            int trackH = viewH();
            int barH = Math.max(18, (int) (trackH * (double) trackH / (cmds.size() * ROW_H)));
            int barY = top + (int) ((trackH - barH) * (scroll / maxScroll()));
            Paint.roundRect(g, trackX, top, 4, trackH, 2, Paint.withAlpha(Theme.pick(0xFFFFFF, 0x17211D), Theme.mixAlpha(22, 40)));
            int bw = bar.dragging() ? 6 : 4;
            Paint.roundRect(g, trackX + (4 - bw) / 2, barY, bw, barH, 3,
                    Paint.withAlpha(accent(), bar.dragging() ? 255 : 205));
            bar.update(trackX, top, trackH, barY, barH);
        } else {
            bar.hide();
        }

        drawFooter(g, "滚动浏览，单击复制指令",
                (!notice.isEmpty() && Util.getMillis() - noticeAt < 3000) ? notice : null);
    }

    private void drawRow(GuiGraphicsExtractor g, VanillaCommandZh.Cmd c, int x, int y, int w,
                         int mouseX, int mouseY, float t) {
        boolean hover = mouseX >= x && mouseX <= x + w
                && mouseY >= y && mouseY <= y + ROW_H - 3;
        Glass.row(g, x, y + 1, w, ROW_H - 4, accent(), hover, t);
        String head = "/" + c.name();
        g.text(font, head, x + 11, y + 5, Paint.withAlpha(hover ? accent() : Theme.ink(), fade()), false);
        int zhX = x + 11 + font.width(head) + 8;
        if (zhX < x + w - 8) {
            g.text(font, c.zh(), zhX, y + 5, Paint.withAlpha(Theme.inkSoft(), fade()), false);
        }
        g.text(font, c.example(), x + 11, y + 21, Paint.withAlpha(Theme.inkMuted(), fade()), false);
    }

    private final ScrollBar bar = new ScrollBar();

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        scroll -= scrollY * 24;
        scroll = Math.max(0, Math.min(maxScroll(), scroll));
        return true;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        if (Clicks.isLeft(event) && bar.press(event.x(), event.y())) {
            scroll = bar.dragTo(event.y(), maxScroll());
            return true;
        }
        if (Clicks.isLeft(event)) {
            int mx = (int) event.x();
            int my = (int) event.y();
            if (mx >= contentX() && mx <= contentX() + contentW()
                    && my >= listTop() && my <= listBottom()) {
                int index = (int) ((my - listTop() + scroll) / ROW_H);
                if (index >= 0 && index < cmds.size()) {
                    String text = cmds.get(index).example();
                    copy(text);
                    notice = "已复制 " + text;
                    noticeAt = Util.getMillis();
                    return true;
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (bar.dragging()) {
            scroll = bar.dragTo(event.y(), maxScroll());
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (bar.dragging()) {
            bar.release();
            return true;
        }
        return super.mouseReleased(event);
    }

    private static void copy(String text) {
        try {
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new java.awt.datatransfer.StringSelection(text), null);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == 264) {
            scroll += 64;
            return true;
        }
        if (event.key() == 265) {
            scroll -= 64;
            return true;
        }
        return super.keyPressed(event);
    }
}


