package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** One local page for recovery, discoveries, underground trails and camp preparation. */
public final class ExpeditionScreen extends GlassScreen {

    private static final int ACTION_COUNT = 2;
    private List<ExpeditionJournal.Entry> entries = List.of();
    private List<String> checklistLabels = ExpeditionJournal.checklistLabels();
    private String error = "";

    public ExpeditionScreen(Screen parent) {
        super(Component.literal("远征工具"), parent);
    }

    @Override
    protected void init() {
        refresh();
    }

    private void refresh() {
        try {
            ExpeditionJournal.load();
            entries = new ArrayList<>(ExpeditionJournal.entries());
            Collections.reverse(entries);
            error = "";
        } catch (IOException e) {
            error = e.getMessage();
        }
    }

    private int rowCount() {
        return ACTION_COUNT + checklistLabels.size() + entries.size();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        drawFrame(g);
        Minecraft mc = Minecraft.getInstance();
        int count = rowCount();
        int rh = rowH(count);
        drawHeader(g, "远征工具", "死亡恢复，发现记录，地下路线，营地准备",
                ExpeditionJournal.recordingRoute() ? "记录中" : null);
        beginListClip(g);
        Map<String, Boolean> checklist = ExpeditionJournal.checklist();
        for (int i = 0; i < count; i++) {
            int y = rowTop(i, count);
            if (!rowVisible(y, count)) continue;
            boolean hover = mouseX >= contentX() && mouseX <= contentX() + contentW()
                    && mouseY >= y && mouseY < y + rh - 2;
            Glass.row(g, contentX(), y, contentW(), rh - 2, accent(), hover, anim());
            String title;
            String detail = "";
            if (i == 0) {
                title = "记录当前发现点";
                detail = "优先记录准星指向的方块坐标";
            } else if (i == 1) {
                title = ExpeditionJournal.recordingRoute() ? "停止路线并导航回起点" : "开始地下路线记录";
                detail = ExpeditionJournal.recordingRoute()
                        ? "沿途足迹已保存，停止后 HUD 指向入口"
                        : "每移动 24 格自动保存一个返程足迹";
            } else if (i < ACTION_COUNT + checklistLabels.size()) {
                String label = checklistLabels.get(i - ACTION_COUNT);
                boolean ready = checklist.getOrDefault(label, false);
                title = (ready ? "✓  " : "○  ") + label;
                detail = "点击切换准备状态";
            } else {
                ExpeditionJournal.Entry entry = entries.get(i - ACTION_COUNT - checklistLabels.size());
                title = entry.label() + " ， " + ExpeditionJournal.formatTime(entry.time());
                detail = String.format("%s  X %.0f  Y %.0f  Z %.0f",
                        entry.dimension(), entry.x(), entry.y(), entry.z());
            }
            title = fit(title, contentW() - 20);
            detail = fit(detail, contentW() - 20);
            int color = i >= ACTION_COUNT && i < ACTION_COUNT + checklistLabels.size()
                    && checklist.getOrDefault(checklistLabels.get(i - ACTION_COUNT), false)
                    ? Theme.pick(0xFF8EE0B0, 0x147A52) : Theme.ink();
            g.text(font, title, contentX() + 10, y + 3, Paint.withAlpha(color, fade()), false);
            if (rh >= 24 && !detail.isEmpty()) {
                g.text(font, detail, contentX() + 10, y + 14, Paint.withAlpha(Theme.inkMuted(), fade()), false);
            } else if (!detail.isEmpty() && i < ACTION_COUNT) {
                int detailX = contentX() + 10 + font.width(title) + 10;
                g.text(font, fit(detail, contentX() + contentW() - 8 - detailX), detailX, y + 3,
                        Paint.withAlpha(Theme.inkMuted(), fade()), false);
            }
        }
        endListClip(g);
        drawScrollbar(g, count);
        String foot = error.isEmpty() ? ExpeditionJournal.status() : "档案错误：" + error;
        drawFooter(g, fit(foot, contentW() - 6), "选择记录可设为导航目标");
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        if (Clicks.isLeft(event)) {
            int count = rowCount();
            int rh = rowH(count);
            for (int i = 0; i < count; i++) {
                int y = rowTop(i, count);
                if (event.x() < contentX() || event.x() > contentX() + contentW()
                        || event.y() < y || event.y() >= y + rh - 2) continue;
                try {
                    if (i == 0) {
                        ExpeditionJournal.markDiscovery();
                    } else if (i == 1) {
                        ExpeditionJournal.toggleRoute();
                    } else if (i < ACTION_COUNT + checklistLabels.size()) {
                        ExpeditionJournal.toggleChecklist(checklistLabels.get(i - ACTION_COUNT));
                    } else {
                        ExpeditionJournal.navigate(entries.get(i - ACTION_COUNT - checklistLabels.size()));
                    }
                    refresh();
                } catch (IOException e) {
                    error = e.getMessage();
                }
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    private String fit(String text, int maxWidth) {
        if (font.width(text) <= maxWidth) return text;
        String clipped = text;
        while (!clipped.isEmpty() && font.width(clipped + "…") > maxWidth) {
            clipped = clipped.substring(0, clipped.length() - 1);
        }
        return clipped + "…";
    }
}
