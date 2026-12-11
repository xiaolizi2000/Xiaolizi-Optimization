package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

/**
 * 所有模组界面的统一骨架：贴左侧的毛玻璃抽屉 + 固定标题区 + 可滚动内容区 + 底部提示区。
 *
 * <p>所有界面共用同一套边距、同一套动画（200ms 淡入）、同一套描边，
 * 所以从工具箱跳到拆解台、从拆解台跳到指令大全，视觉上像同一块面板换了内容。
 * 窗口小 / guiScale 大的时候页头和页脚会自动收窄，列表改成滚轮翻动，不会挤出面板。</p>
 */
public abstract class GlassScreen extends Screen {

    /** 抽屉外边距。 */
    protected static final int MARGIN = 14;
    protected static final int RADIUS = 18;

    /** 面板圆角：在“终极自定义”里可调，0 就是直角。 */
    protected int radius() {
        try {
            return Math.max(0, Math.min(24, CompanionClientConfig.UI_RADIUS.get()));
        } catch (Throwable ignored) {
            return RADIUS;
        }
    }

    protected final Screen parent;
    private final long openedAt = Util.getMillis();
    /** 行式列表的滚动量（像素）。 */
    protected double listScroll = 0;

    protected GlassScreen(Component title, Screen parent) {
        super(title);
        this.parent = parent;
    }

    /** 打开本界面的那一页；给快捷键做“回到来源”用。 */
    public Screen parentScreen() {
        return parent;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    protected float anim() {
        return Paint.easeOut((Util.getMillis() - openedAt) / 200f);
    }

    protected int fade() {
        return (int) (255 * anim());
    }

    protected int accent() {
        return LauncherInfo.accentColor();
    }

    /** 抽屉宽度：窗口窄时跟着收，够宽就固定 392，右边永远留出看世界的地方。 */
    protected int panelW() {
        return Math.max(1, Math.min(392, this.width - MARGIN * 2));
    }

    protected int panelX() {
        return Math.min(MARGIN, Math.max(0, (this.width - panelW()) / 2));
    }

    protected int panelY() {
        return Math.min(MARGIN, Math.max(0, (this.height - panelH()) / 2));
    }

    protected int panelH() {
        return Math.max(1, Math.min(this.height, this.height - MARGIN * 2));
    }

    protected int padX() {
        return Math.min(18, Math.max(0, (panelW() - 1) / 2));
    }

    protected int contentX() {
        return panelX() + padX();
    }

    protected int contentW() {
        return panelW() - padX() * 2;
    }

    /** 页头高度：面板矮的时候收窄，给列表让地方。 */
    protected int headerH() {
        int height = panelH();
        return Math.min(height, height < 210 ? 46 : 56);
    }

    protected int footerH() {
        int height = panelH();
        return Math.min(Math.max(0, height - headerH()), height < 210 ? 24 : 30);
    }

    protected int listTop() {
        return Math.min(panelY() + headerH(), listBottom());
    }

    protected int listBottom() {
        return panelY() + panelH() - footerH();
    }

    /** 模糊只做一次：每帧全屏高斯在 1080p 下很贵，界面又不怎么动。 */
    private boolean blurred;

    /** 背景 + 面板，所有界面的第一层。 */
    protected void drawFrame(GuiGraphicsExtractor g) {
        float t = anim();
        if (Theme.vanillaStyle()) {
            drawVanillaFrame(g, t);
            return;
        }
        if (!blurred && !Quality.soft()) {
            blurred = true;
            try {
                g.blurBeforeThisStratum();
            } catch (Throwable ignored) {
            }
        }
        Glass.backdrop(g, this.width, this.height, t);
        Glass.panel(g, panelX(), panelY(), panelW(), panelH(), radius(), accent(), t);
    }

    /** 原版 MC 风格：直角、纯色、不模糊——也是性能最省的一档。 */
    private void drawVanillaFrame(GuiGraphicsExtractor g, float t) {
        g.fill(0, 0, this.width, this.height,
                Paint.withAlpha(Theme.pick(0x000000, 0xE9F0EC), (int) (Theme.mixAlpha(150, 128) * t)));
        int x = panelX();
        int y = panelY();
        int w = panelW();
        int h = panelH();
        g.fill(x, y, x + w, y + h,
                Paint.withAlpha(Theme.pick(0x2B2B2B, 0xF7FAF8), (int) (248 * t)));
        int edge = Theme.mixAlpha(255, 90);
        g.fill(x, y, x + w, y + 2, Paint.withAlpha(Theme.pick(0x000000, 0x17211D), (int) (edge * t)));
        g.fill(x, y, x + 2, y + h, Paint.withAlpha(Theme.pick(0x000000, 0x17211D), (int) (edge * t)));
        g.fill(x + w - 2, y, x + w, y + h,
                Paint.withAlpha(Theme.pick(0x5A5A5A, 0xFFFFFF), fade()));
        g.fill(x, y + h - 2, x + w, y + h,
                Paint.withAlpha(Theme.pick(0x5A5A5A, 0xFFFFFF), fade()));
        g.fill(x + 2, y + 2, x + 3, y + h - 2, Paint.withAlpha(accent(), (int) (200 * t)));
    }

    /** 标题区。 */
    protected void drawHeader(GuiGraphicsExtractor g, String title, String subtitle, String rightNote) {
        int f = fade();
        Glass.header(g, this.font, contentX(), panelY() + 15, contentW(), title, subtitle, rightNote,
                accent(), f, headerH() >= 50 ? 2 : 1);
        Glass.divider(g, contentX(), panelY() + headerH() - 8, contentW(), f);
    }

    /** 底部提示 + 右侧补充信息。 */
    protected void drawFooter(GuiGraphicsExtractor g, String hint, String right) {
        int f = fade();
        int y = panelY() + panelH() - footerH();
        Glass.divider(g, contentX(), y, contentW(), f);
        String hintText = I18n.tr(hint);
        String rightText = right == null ? "" : I18n.tr(right);
        int rightW = rightText.isEmpty() ? 0 : Math.min(font.width(rightText), Math.max(20, contentW() / 3));
        if (!rightText.isEmpty()) rightText = Glass.fit(this.font, rightText, rightW);
        hintText = Glass.fit(this.font, hintText, Math.max(20, contentW() - (rightW > 0 ? rightW + 14 : 0)));
        g.text(this.font, hintText, contentX(), y + 9, Paint.withAlpha(Theme.inkMuted(), f), false);
        if (!rightText.isEmpty()) {
            g.text(this.font, rightText, contentX() + contentW() - this.font.width(rightText), y + 9,
                    Paint.withAlpha(accent(), f), false);
        }
    }

    // ---------------------------------------------------------------- 行列表

    /** 单行下限：行多的时候宁可滚动，也不把行压到互相叠住。 */
    protected int minRowH() {
        return 12;
    }

    /** 单行高度：可用高度不够就压到 minRowH，再不够才靠滚动。 */
    protected int rowH(int count) {
        int avail = listContentHeight();
        return Math.max(1, Math.min(30, Math.max(minRowH(), avail / Math.max(1, count))));
    }

    protected int listContentHeight() {
        return Math.max(1, listBottom() - listTop() - 6);
    }

    protected int rowTop(int index, int count) {
        return listTop() + 3 + index * rowH(count) - (int) listScroll;
    }

    /** 记录列表内容的总高，多出来的部分靠滚轮。 */
    protected void clampScroll(int count) {
        int total = count * rowH(count);
        int avail = listContentHeight();
        double max = Math.max(0, total - avail);
        if (listScroll < 0) listScroll = 0;
        if (listScroll > max) listScroll = max;
    }

    protected boolean scrollable(int count) {
        return count * rowH(count) > listContentHeight();
    }

    protected void drawScrollbar(GuiGraphicsExtractor g, int count) {
        if (!scrollable(count)) {
            barCount = 0;
            return;
        }
        int rh = rowH(count);
        int total = count * rh;
        int avail = listContentHeight();
        int trackX = panelX() + panelW() - 9;
        int trackY = listTop() + 3;
        barTrackX = trackX;
        barTrackY = trackY;
        barTrackH = avail;
        barCount = count;
        Paint.roundRect(g, trackX, trackY, 4, avail, 2,
                Paint.withAlpha(Theme.pick(0xFFFFFF, 0x17211D), Theme.mixAlpha(22, 40)));
        int barH = Math.min(avail, Math.max(Math.min(16, avail), (int) ((double) avail * avail / total)));
        int barY = trackY + (int) ((avail - barH) * (listScroll / Math.max(1, total - avail)));
        barBarY = barY;
        barBarH = barH;
        // 拖动中给足反馈：条子变亮变宽一点，手上有回应
        int a = barDragging ? 255 : 205;
        int w = barDragging ? 6 : 4;
        Paint.roundRect(g, trackX + (4 - w) / 2, barY, w, barH, 3, Paint.withAlpha(accent(), a));
    }

    // ------------------------------------------------------------ 滚动条拖动

    private boolean barDragging;
    private double barGrabDy;
    private int barTrackX;
    private int barTrackY;
    private int barTrackH;
    private int barBarY;
    private int barBarH;
    private int barCount;

    /** 命中区比画出来的宽得多：3、4 像素的条子按不准，手上给到 16 像素。 */
    private boolean overBar(double mx, double my) {
        return barCount > 0
                && mx >= barTrackX - 11 && mx <= barTrackX + 9
                && my >= barTrackY - 2 && my <= barTrackY + barTrackH + 2;
    }

    private void barDragTo(double my) {
        double span = barTrackH - barBarH;
        if (span <= 0.5 || barCount <= 0) return;
        double rel = (my - barGrabDy - barTrackY) / span;
        rel = Math.max(0, Math.min(1, rel));
        int total = barCount * rowH(barCount);
        int avail = listContentHeight();
        listScroll = rel * Math.max(0, total - avail);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        if (Clicks.isLeft(event) && overBar(event.x(), event.y())) {
            if (event.y() >= barBarY && event.y() <= barBarY + barBarH) {
                barDragging = true;
                barGrabDy = event.y() - barBarY;
            } else {
                // 点在轨道空白：滑块跳到手的位置，然后继续跟着手走
                barDragging = true;
                barGrabDy = barBarH / 2.0;
                barDragTo(event.y());
            }
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (barDragging) {
            barDragTo(event.y());
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (barDragging) {
            barDragging = false;
            return true;
        }
        return super.mouseReleased(event);
    }

    protected void beginListClip(GuiGraphicsExtractor g) {
        g.enableScissor(contentX() - 2, listTop(), contentX() + contentW() + 2, listBottom());
    }

    protected void endListClip(GuiGraphicsExtractor g) {
        g.disableScissor();
    }

    /** 这一行是否需要画（滚出视野的跳过）。 */
    protected boolean rowVisible(int y, int count) {
        return y + rowH(count) - 2 >= listTop() - 2 && y <= listBottom();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        listScroll -= scrollY * 18;
        if (barCount > 0) clampScroll(barCount);
        return true;
    }

    /** 键盘兜底：滚轮和拖动都不顺手的时候，上下键 / PgUp / PgDn 也能翻。 */
    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        int step = switch (event.key()) {
            case 264 -> 24;
            case 265 -> -24;
            case 266 -> -listBottom() + listTop() + 40;
            case 267 -> listBottom() - listTop() - 40;
            default -> 0;
        };
        if (step != 0) {
            listScroll += step;
            if (barCount > 0) clampScroll(barCount);
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreenAndShow(parent);
    }
}
