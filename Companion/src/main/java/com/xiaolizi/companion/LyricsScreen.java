package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * 全部歌词：整首排成竖列，当前句跟随播放进度，点击任意一行即从该句开始播放。
 *
 * <p>打开时自动定位到正在播放的句子；停止操作 2.5 秒后恢复跟随，
 * 滚轮 / 上下键 / 拖动滚动条视为手动浏览，跟随暂停。</p>
 */
public final class LyricsScreen extends GlassScreen {

    private static final int ROW = 20;
    /** 最后一次手动翻动的时间；超过 2.5 秒恢复自动跟随。 */
    private long lastTouch;
    private double follow = -1;

    public LyricsScreen(Screen parent) {
        super(Component.literal("歌词"), parent);
    }

    private List<MusicPlayer.Lyric> lines() {
        MusicPlayer.Track t = MusicPlayer.current();
        return t == null ? List.of() : t.lyrics();
    }

    @Override
    protected int rowH(int count) {
        return ROW;
    }

    @Override
    protected int minRowH() {
        return ROW;
    }

    private int rowY(int index) {
        return rowTop(index, Math.max(1, lines().size()));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        drawFrame(g);
        float t = anim();
        int w = contentW();
        MusicPlayer.Track track = MusicPlayer.current();
        List<MusicPlayer.Lyric> all = lines();

        drawHeader(g, "歌词",
                track == null ? "无曲目" : (track.artist().isEmpty() ? track.title() : track.title() + "，" + track.artist()),
                all.isEmpty() ? null : all.size() + " 句");

        if (all.isEmpty()) {
            g.text(font, "无歌词", contentX() + 2, listTop() + 10, Paint.withAlpha(Theme.inkMuted(), fade()), false);
            g.text(font, "需在同目录放置同名 .lrc 文件", contentX() + 2, listTop() + 24, Paint.withAlpha(Theme.inkMuted(), fade()), false);
            drawFooter(g, "ESC 返回", null);
            return;
        }

        autoFollow(all);
        clampScroll(all.size());
        int rh = ROW;
        int cur = currentIndex(all);

        beginListClip(g);
        for (int i = 0; i < all.size(); i++) {
            int ry = rowY(i);
            if (!rowVisible(ry, all.size())) continue;
            boolean hover = mouseX >= contentX() && mouseX <= contentX() + w
                    && mouseY >= ry && mouseY <= ry + rh - 2;
            boolean active = i == cur;
            if (active) {
                Paint.roundRect(g, contentX(), ry + 1, w, rh - 3, 7,
                        Paint.withAlpha(accent(), (int) (40 * t)));
                Paint.roundRect(g, contentX() + 1, ry + 4, 2, rh - 9, 1,
                        Paint.withAlpha(accent(), fade()));
            } else {
                Glass.row(g, contentX(), ry, w, rh - 2, accent(), hover, t);
            }
            String stamp = MusicPlayer.timeText(all.get(i).time());
            int ty = ry + Math.max(0, (rh - 2 - 9) / 2);
            g.text(font, stamp, contentX() + 12, ty,
                    Paint.withAlpha(active ? accent() : Theme.inkMuted(), fade()), false);
            int tx = contentX() + 12 + font.width("00:00") + 10;
            String text = fit(all.get(i).text(), contentX() + w - 12 - tx);
            g.text(font, text, tx, ty,
                    Paint.withAlpha(active ? Theme.ink() : (hover ? Theme.inkSoft() : Theme.inkSoft()), fade()), false);
        }
        endListClip(g);
        drawScrollbar(g, all.size());

        drawFooter(g, "单击跳转，滚轮翻动，ESC 返回",
                MusicPlayer.playing() ? MusicPlayer.timeText(MusicPlayer.currentSeconds()) : null);
    }

    /** 把当前句拉回视野中间；刚手动翻动过时暂不接管。 */
    private void autoFollow(List<MusicPlayer.Lyric> all) {
        if (System.currentTimeMillis() - lastTouch < 2500) return;
        int cur = currentIndex(all);
        if (cur < 0) return;
        int avail = listBottom() - listTop() - 6;
        double target = cur * ROW - avail / 2.0 + ROW / 2.0;
        target = Math.max(0, Math.min(target, Math.max(0, all.size() * ROW - avail)));
        if (follow < 0 || Math.abs(follow - target) > ROW * 1.5) {
            follow = listScroll;
        }
        follow += (target - follow) * 0.18;
        listScroll = follow;
    }

    private int currentIndex(List<MusicPlayer.Lyric> all) {
        double now = MusicPlayer.currentSeconds();
        int idx = -1;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).time() <= now) idx = i;
            else break;
        }
        return idx;
    }

    private String fit(String s, int max) {
        if (s == null) return "";
        if (max <= 0) return "";
        if (font.width(s) <= max) return s;
        String cut = s;
        while (cut.length() > 1 && font.width(cut + "…") > max) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut + "…";
    }

    private int hitRow(int mx, int my) {
        if (mx < contentX() || mx > contentX() + contentW()) return -1;
        List<MusicPlayer.Lyric> all = lines();
        for (int i = 0; i < all.size(); i++) {
            int ry = rowY(i);
            if (my >= ry && my <= ry + ROW - 2) return i;
        }
        return -1;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        if (Clicks.isLeft(event)) {
            int hit = hitRow((int) event.x(), (int) event.y());
            if (hit >= 0) {
                MusicPlayer.seek(lines().get(hit).time());
                lastTouch = System.currentTimeMillis();
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        lastTouch = System.currentTimeMillis();
        follow = -1;
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        lastTouch = System.currentTimeMillis();
        follow = -1;
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == 264 || event.key() == 265 || event.key() == 266 || event.key() == 267) {
            lastTouch = System.currentTimeMillis();
            follow = -1;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreenAndShow(parent);
    }
}
