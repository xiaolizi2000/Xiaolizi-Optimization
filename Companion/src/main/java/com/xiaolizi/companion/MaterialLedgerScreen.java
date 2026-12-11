package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.List;

/** Crosshair-selected blueprint and build-area material comparison. */
public final class MaterialLedgerScreen extends GlassScreen {

    private static final int ROW_H = 25;

    public MaterialLedgerScreen(Screen parent) {
        super(Component.literal("建造材料账本"), parent);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        drawFrame(g);
        Minecraft mc = Minecraft.getInstance();
        List<MaterialLedger.MaterialCount> counts = MaterialLedger.counts();
        int rows = counts.size() + 4;
        int total = rows * ROW_H;
        int avail = Math.max(1, listBottom() - listTop() - 6);
        listScroll = Math.max(0, Math.min(listScroll, Math.max(0, total - avail)));
        drawHeader(g, "建造材料账本", "准星白框选方块，G 记录角点",
                MaterialLedger.volume() > 0 ? MaterialLedger.volume() + " 格蓝图" : "未采集");

        beginListClip(g);
        for (int i = 0; i < rows; i++) {
            int y = listTop() + 3 + i * ROW_H - (int) listScroll;
            if (y + ROW_H < listTop() || y > listBottom()) continue;
            boolean hover = mouseX >= contentX() && mouseX <= contentX() + contentW()
                    && mouseY >= y && mouseY < y + ROW_H - 2;
            Glass.row(g, contentX(), y, contentW(), ROW_H - 2, accent(), hover, anim());
            String title;
            String value;
            if (i == 0) {
                title = MaterialLedger.selecting() ? "停止当前选取" : "① 采集蓝图区域";
                value = MaterialLedger.selecting() ? "取消" : (MaterialLedger.volume() > 0 ? "重新采集" : "开始");
            } else if (i == 1) {
                title = "② 采集施工区域";
                value = MaterialLedger.volume() > 0 ? "重新采集" : "采集蓝图";
            } else if (i == 2) {
                title = "刷新已放材料数量";
                value = MaterialLedger.counts().isEmpty() ? "—" : "刷新";
            } else if (i == 3) {
                title = MaterialLedger.status();
                value = MaterialLedger.stage() == MaterialLedger.Stage.READY ? "就绪" : " ";
            } else {
                MaterialLedger.MaterialCount count = counts.get(i - 4);
                title = count.name() + "，" + count.id();
                value = count.placed() + "/" + count.required() + " 已放，缺 " + count.missing();
            }
            g.text(font, fit(title, contentW() - 120), contentX() + 10, y + 7,
                    Paint.withAlpha(hover ? Theme.ink() : Theme.ink(), fade()), false);
            g.text(font, fit(value, contentW() / 2), contentX() + contentW() - 10 - font.width(fit(value, contentW() / 2)),
                    y + 7, Paint.withAlpha(hover ? accent() : Theme.inkMuted(), fade()), false);
        }
        endListClip(g);
        drawScrollBar(g, total, avail);
        drawFooter(g, MaterialLedger.selecting()
                ? "选取模式已开：瞄准白框方块，按 G 记录；ESC 可暂时退出界面"
                : "依次选择蓝图和施工区域的两个角点", counts.size() + " 种");
    }

    private String fit(String text, int maxWidth) {
        if (font.width(text) <= maxWidth) return text;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            if (font.width(out.toString() + text.charAt(i) + "…") > maxWidth) break;
            out.append(text.charAt(i));
        }
        return out + "…";
    }

    private void drawScrollBar(GuiGraphicsExtractor g, int total, int available) {
        if (total <= available) return;
        int x = panelX() + panelW() - 9;
        int y = listTop() + 3;
        int barHeight = Math.max(16, available * available / total);
        int barY = y + (int) ((available - barHeight) * (listScroll / Math.max(1, total - available)));
        Paint.roundRect(g, x, y, 4, available, 2, Paint.withAlpha(Theme.pick(0xFFFFFF, 0x17211D), Theme.mixAlpha(22, 40)));
        Paint.roundRect(g, x, barY, 4, barHeight, 3, Paint.withAlpha(accent(), 205));
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        if (Clicks.isLeft(event)) {
            int rows = MaterialLedger.counts().size() + 4;
            int index = (int) ((event.y() - listTop() - 3 + listScroll) / ROW_H);
            if (event.x() >= contentX() && event.x() <= contentX() + contentW()
                    && event.y() >= listTop() && event.y() <= listBottom()
                    && index >= 0 && index < rows) {
                switch (index) {
                    case 0 -> {
                        if (MaterialLedger.selecting()) {
                            MaterialLedger.stopSelection();
                        } else {
                            MaterialLedger.beginBlueprint();
                            Minecraft.getInstance().setScreenAndShow(null);
                        }
                    }
                    case 1 -> {
                        MaterialLedger.beginTarget();
                        if (MaterialLedger.selecting()) Minecraft.getInstance().setScreenAndShow(null);
                    }
                    case 2 -> MaterialLedger.refresh(Minecraft.getInstance());
                    case 3 -> MaterialLedger.stopSelection();
                    default -> { }
                }
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int rows = MaterialLedger.counts().size() + 4;
        double max = Math.max(0, rows * ROW_H - Math.max(1, listBottom() - listTop() - 6));
        listScroll = Math.max(0, Math.min(max, listScroll - scrollY * ROW_H));
        return true;
    }

}
