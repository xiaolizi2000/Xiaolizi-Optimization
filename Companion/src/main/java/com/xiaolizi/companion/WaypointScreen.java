package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.util.List;

/** Save local coordinates and navigate to saved waypoints without issuing game commands. */
public final class WaypointScreen extends GlassScreen {

    private static final int ROW_H = 30;
    private String status = "左键路标开始导航，右键删除";
    private boolean storageReady;

    public WaypointScreen(Screen parent) {
        super(Component.literal("路标导航"), parent);
    }

    @Override
    protected void init() {
        try {
            WaypointManager.load();
            storageReady = true;
        } catch (IOException e) {
            status = "读取路标失败：" + e.getMessage();
            storageReady = false;
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        drawFrame(g);
        Minecraft mc = Minecraft.getInstance();
        List<WaypointManager.Waypoint> points = WaypointManager.all();
        int count = points.size() + 2;
        int totalHeight = count * ROW_H;
        int available = Math.max(1, listBottom() - listTop() - 6);
        listScroll = Math.max(0, Math.min(listScroll, Math.max(0, totalHeight - available)));
        drawHeader(g, "路标与方向导航", "本地保存，不执行传送命令", null);

        for (int i = 0; i < count; i++) {
            int y = listTop() + 3 + i * ROW_H - (int) listScroll;
            if (y + ROW_H < listTop() || y > listBottom()) continue;
            boolean hover = mouseX >= contentX() && mouseX <= contentX() + contentW()
                    && mouseY >= y && mouseY < y + ROW_H - 2;
            Glass.row(g, contentX(), y, contentW(), ROW_H - 2, accent(), hover, anim());
            String title;
            String detail;
            if (i == 0) {
                title = "＋ 保存当前位置";
                detail = mc.player == null ? "进入世界后可用" : "点击创建新路标";
            } else if (i == count - 1) {
                title = "停止导航";
                detail = WaypointManager.active() == null ? "当前没有活动路标" : "清除 HUD 方向提示";
            } else {
                int idx = i - 1;
                WaypointManager.Waypoint point = points.get(idx);
                boolean active = idx == WaypointManager.activeIndex();
                title = (active ? "▶ " : "") + point.name();
                detail = String.format("X %.0f Y %.0f Z %.0f，%s", point.x(), point.y(), point.z(),
                        navigation(point, mc));
            }
            g.text(font, title, contentX() + 12, y + 4,
                    Paint.withAlpha(hover ? Theme.ink() : Theme.ink(), fade()), false);
            g.text(font, fit(detail, contentW() - 24), contentX() + 12, y + 16,
                    Paint.withAlpha(Theme.inkMuted(), fade()), false);
        }
        drawFooter(g, status, points.size() + "/32，左键导航 / 双击复制 / 右键删除");
    }

    private String navigation(WaypointManager.Waypoint point, Minecraft mc) {
        if (mc.player == null || mc.level == null) return "未进入世界";
        String dimension = mc.level.dimension().toString();
        if (!dimension.equals(point.dimension())) return "位于 " + point.dimension();
        double dx = point.x() - mc.player.getX();
        double dz = point.z() - mc.player.getZ();
        return String.format("%s，%.0f 格", WaypointManager.bearing(dx, dz), Math.hypot(dx, dz));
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

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        if (Clicks.isLeft(event) || Clicks.isRight(event)) {
            List<WaypointManager.Waypoint> points = WaypointManager.all();
            int count = points.size() + 2;
            int idx = (int) ((event.y() - listTop() - 3 + listScroll) / ROW_H);
            if (event.x() >= contentX() && event.x() <= contentX() + contentW()
                    && event.y() >= listTop() && event.y() <= listBottom()
                    && idx >= 0 && idx < count) {
                act(idx, points, event, doubleClick);
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    private void act(int row, List<WaypointManager.Waypoint> points, MouseButtonEvent event, boolean doubleClick) {
        if (!storageReady) {
            status = "路标文件不可用，未执行操作";
            return;
        }
        try {
            if (row == 0) {
                String name = "路标 " + (points.size() + 1);
                WaypointManager.addCurrent(name);
                WaypointManager.Waypoint saved = WaypointManager.active();
                status = "已保存并开始导航：" + (saved == null ? name : saved.name());
            } else if (row == points.size() + 1) {
                WaypointManager.clearActive();
                status = "已停止导航";
            } else {
                int index = row - 1;
                WaypointManager.Waypoint point = points.get(index);
                if (Clicks.isRight(event)) {
                    WaypointManager.remove(index);
                    status = "已删除路标：" + point.name();
                } else if (doubleClick) {
                    Minecraft mc = Minecraft.getInstance();
                    if (mc.keyboardHandler != null) {
                        mc.keyboardHandler.setClipboard(String.format("X %.0f Y %.0f Z %.0f",
                                point.x(), point.y(), point.z()));
                    }
                    status = "坐标已复制：" + point.name();
                } else {
                    WaypointManager.activate(index);
                    status = "导航目标已切换：" + point.name();
                }
            }
        } catch (IOException e) {
            status = "路标操作失败：" + e.getMessage();
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int count = WaypointManager.all().size() + 2;
        double max = Math.max(0, count * ROW_H - Math.max(1, listBottom() - listTop() - 6));
        listScroll = Math.max(0, Math.min(max, listScroll - scrollY * ROW_H));
        return true;
    }
}
