package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * 要塞定位：两掷求交的引导页。
 *
 * <p>先把两个整百坐标点摆出来（第二个点会按第一条投掷线自动放到垂直方向），
 * 玩家走到提示点附近各扔一颗末影珍珠，这里实时显示两次投掷的方向和交点。</p>
 */
public final class StrongholdScreen extends GlassScreen {

    private static final int ROW_H = 30;
    private String notice;
    private long noticeAt;

    public StrongholdScreen(Screen parent) {
        super(Component.literal("要塞定位"), parent);
    }

    private int rowY(int i) {
        return listTop() + 3 + i * ROW_H - (int) listScroll;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        drawFrame(g);
        Minecraft mc = Minecraft.getInstance();
        StrongholdLocator.plan(mc);
        int w = contentW();
        float t = anim();
        int f = fade();
        clampScroll(6);

        String status = System.currentTimeMillis() - noticeAt < 2500 && notice != null
                ? notice
                : StrongholdLocator.hasEstimate() ? "已定位" : "引导中";
        drawHeader(g, "要塞定位", "先确认方向，再在两个整百坐标点投掷末影珍珠求交", status);

        List<StrongholdLocator.Ray> rays = StrongholdLocator.rays();
        beginListClip(g);
        for (int i = 0; i < 6; i++) {
            int ry = rowY(i);
            if (ry + ROW_H - 2 < listTop() - 2 || ry > listBottom()) continue;
            boolean hover = mouseX >= contentX() && mouseX <= contentX() + w
                    && mouseY >= ry && mouseY <= ry + ROW_H - 2;
            Glass.row(g, contentX(), ry, w, ROW_H - 2, accent(), hover, t);
            String title;
            String value;
            String sub;
            switch (i) {
                case 0 -> {
                    StrongholdLocator.Point p = StrongholdLocator.point1();
                    title = "① 第一个点";
                    value = p == null ? "—" : "X " + p.x + "  Z " + p.z;
                    sub = p == null ? "等待取点" : where(mc, p.x, p.z, "16 格内朝要塞方向投掷第一颗");
                }
                case 1 -> {
                    StrongholdLocator.Ray r = rays.isEmpty() ? null : rays.get(0);
                    title = "① 投掷记录";
                    value = r == null ? "未投掷" : r.kind.label + "，" + Math.round(r.yaw()) + "°";
                    sub = r == null ? "只记录你自己投出的末影珍珠" : "记录点 X " + Math.round(r.x) + " Z " + Math.round(r.z);
                }
                case 2 -> {
                    StrongholdLocator.Point p = StrongholdLocator.point2();
                    title = "② 第二个点";
                    value = p == null ? "—" : "X " + p.x + "  Z " + p.z;
                    sub = p == null ? "投完第一颗后自动选点" : where(mc, p.x, p.z, "16 格内朝同一个要塞方向投掷");
                }
                case 3 -> {
                    StrongholdLocator.Ray r = rays.size() < 2 ? null : rays.get(1);
                    title = "② 投掷记录";
                    value = r == null ? "未投掷" : r.kind.label + "，" + Math.round(r.yaw()) + "°";
                    sub = r == null ? "两点要分开；夹角太小会提示误差" : "记录点 X " + Math.round(r.x) + " Z " + Math.round(r.z);
                }
                case 4 -> {
                    title = "定位结果";
                    if (StrongholdLocator.hasEstimate()) {
                        value = String.format("X %.0f  Z %.0f", StrongholdLocator.x(), StrongholdLocator.z());
                        double dist = StrongholdLocator.distanceFrom(mc);
                        sub = String.format("距你 %.0f 格，%s，%s", dist,
                                StrongholdLocator.bearing(mc), StrongholdLocator.note());
                    } else {
                        value = "还没有交点";
                        sub = StrongholdLocator.note().isEmpty() ? "按上面两步走完" : StrongholdLocator.note();
                    }
                }
                default -> {
                    title = "重新选点";
                    value = "点这一行";
                    sub = "清空两次记录，按当前站位重新取整百坐标";
                }
            }
            int ty = ry + 4;
            g.text(font, title, contentX() + 12, ty,
                    Paint.withAlpha(hover ? Theme.ink() : Theme.ink(), f), false);
            int color = i == 4 && StrongholdLocator.hasEstimate() ? accent() : Theme.inkSoft();
            g.text(font, value, contentX() + w - 12 - font.width(value), ty,
                    Paint.withAlpha(hover ? accent() : color, f), false);
            g.text(font, sub, contentX() + 12, ty + 12, Paint.withAlpha(Theme.inkMuted(), f), false);
        }
        endListClip(g);
        drawScrollbar(g, 6);

        drawFooter(g, "点行复制坐标 · 最后一行重新选点 · Esc 返回", null);
    }

    private String where(Minecraft mc, int x, int z, String tail) {
        if (mc.player == null) return tail;
        double dist = Math.sqrt(Math.pow(x - mc.player.getX(), 2) + Math.pow(z - mc.player.getZ(), 2));
        return String.format("距你 %.0f 格，%s，%s", dist,
                StrongholdLocator.bearing(x, z, mc), tail);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        if (Clicks.isLeft(event)) {
            int mx = (int) event.x();
            int my = (int) event.y();
            if (mx >= contentX() && mx <= contentX() + contentW()) {
                for (int i = 0; i < 6; i++) {
                    int ry = rowY(i);
                    if (my >= ry && my <= ry + ROW_H - 2 && ry >= listTop() - 2 && ry <= listBottom()) {
                        click(i);
                        return true;
                    }
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    private void click(int index) {
        Minecraft mc = Minecraft.getInstance();
        List<StrongholdLocator.Ray> rays = StrongholdLocator.rays();
        switch (index) {
            case 0, 2 -> {
                StrongholdLocator.Point p = index == 0 ? StrongholdLocator.point1() : StrongholdLocator.point2();
                if (p == null) {
                    notice("还没有这个点");
                    return;
                }
                copy(mc, "X " + p.x + " Z " + p.z);
                notice("已复制坐标");
            }
            case 1, 3 -> {
                StrongholdLocator.Ray r = index == 1 ? (rays.isEmpty() ? null : rays.get(0))
                        : (rays.size() < 2 ? null : rays.get(1));
                if (r == null) {
                    notice("还没有这条投掷记录");
                    return;
                }
                copy(mc, String.format("X %.0f Z %.0f 偏航 %.0f°",
                        r.x, r.z, r.yaw()));
                notice("已复制投掷记录");
            }
            case 4 -> {
                if (!StrongholdLocator.hasEstimate()) {
                    notice("还没有交点");
                    return;
                }
                copy(mc, String.format("X %.0f Z %.0f", StrongholdLocator.x(), StrongholdLocator.z()));
                notice("已复制定位结果");
            }
            case 5 -> {
                StrongholdLocator.replan(mc);
                notice("已重新选点");
            }
            default -> {
            }
        }
    }

    private static void copy(Minecraft mc, String text) {
        if (mc.keyboardHandler != null) mc.keyboardHandler.setClipboard(text);
    }

    private void notice(String text) {
        notice = text;
        noticeAt = System.currentTimeMillis();
    }
}
