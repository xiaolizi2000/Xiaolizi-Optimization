package com.xiaolizi.companion;

/**
 * 竖直滚动条的小工具：只负责命中、拖动换算，具体画什么样由各界面自己决定。
 *
 * <p>以前滚轮是唯一入口，条子画得又只有 3 像素，鼠标按上去等于按在空气里。
 * 现在统一按"看得见就按得着"来：命中区给到 20 像素宽，按在轨道空白处会先跳过去再跟着手走。</p>
 */
final class ScrollBar {

    private boolean dragging;
    private double grabDy;
    private int x;
    private int y;
    private int h;
    private int barY;
    private int barH;
    private boolean visible;

    /** 每帧画之前先报一次几何：轨道 x/y/高，滑块 y/高。 */
    void update(int trackX, int trackY, int trackH, int thumbY, int thumbH) {
        this.x = trackX;
        this.y = trackY;
        this.h = trackH;
        this.barY = thumbY;
        this.barH = thumbH;
        this.visible = true;
    }

    /** 这一帧没有滚动条（内容装得下）。 */
    void hide() {
        this.visible = false;
        this.dragging = false;
    }

    boolean visible() {
        return visible;
    }

    boolean dragging() {
        return dragging;
    }

    boolean hit(double mx, double my) {
        return visible
                && mx >= x - 11 && mx <= x + 9
                && my >= y - 2 && my <= y + h + 2;
    }

    /**
     * 按下：点在条子上就接管，返回 true。
     * 点在滑块上就记住抓的是滑块哪一段；点在轨道空白就把抓手放到滑块中心，
     * 调用方随后用 dragTo() 立刻跳过去。
     */
    boolean press(double mx, double my) {
        if (!hit(mx, my)) return false;
        dragging = true;
        grabDy = (my >= barY && my <= barY + barH) ? (my - barY) : barH / 2.0;
        return true;
    }

    void release() {
        dragging = false;
    }

    /** 手的位置 → 该滚到哪。 */
    double dragTo(double my, double maxScroll) {
        double span = h - barH;
        if (span <= 0.5) return 0;
        double rel = (my - grabDy - y) / span;
        rel = Math.max(0, Math.min(1, rel));
        return rel * Math.max(0, maxScroll);
    }
}
