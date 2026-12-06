package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

import java.util.ArrayList;
import java.util.List;

/**
 * 在线音乐页：一个搜索框 + 一列结果，点一行就放。
 *
 * <p>跟上其它界面一样贴左侧抽屉，右边留出看世界的地方。搜索、取直链、取歌词全在后台线程，
 * 界面只负责显示状态（"搜索中…" / "取流中…" / "这首没有公开试听"），不会卡住游戏。</p>
 *
 * <p>来源是网易云的公开试听：不用登录、不保存账号，只放它对外开放的那些歌；
 * 要会员的会标一个"会员"，点了会提示放不了。也可以直接粘贴 mp3 直链当网络电台放。</p>
 */
public final class OnlineMusicScreen extends GlassScreen {

    private static final int ROW_H = 26;
    /** 搜索框那一条占的高度（含和列表之间的空隙）。 */
    private static final int BAND_H = 34;

    private final List<OnlineMusic.Song> songs = new ArrayList<>();
    private EditBox box;
    private double scroll;
    private boolean busy;
    private String status = "输入关键词后回车搜索";
    private String notice = "";
    private long noticeAt;
    private long playingId = -1;
    private final ScrollBar bar = new ScrollBar();

    /** 自检用：debug.screen=online:关键词 打开后自动搜一次。 */
    static String autoQuery;
    /** 自检用：onlineplay:关键词 搜完直接放第一首（验取流和解码）。 */
    static boolean autoPlayFirst;

    public OnlineMusicScreen(Screen parent) {
        super(Component.literal("在线音乐"), parent);
    }

    private int rowsTop() {
        return listTop() + BAND_H;
    }

    private int viewH() {
        return Math.max(10, listBottom() - rowsTop());
    }

    private double maxScroll() {
        return Math.max(0, songs.size() * ROW_H - viewH());
    }

    @Override
    protected void init() {
        scroll = 0;
        box = new EditBox(this.font, contentX() + 12, listTop() + 9, contentW() - 24, 16,
                Component.literal("在线音乐搜索"));
        box.setMaxLength(160);
        box.setBordered(false);
        box.setTextColor(0xE9F2EE);
        box.setHint(Component.literal("输入歌名、歌手，或粘贴歌曲链接"));
        box.setFocused(true);
        String q = autoQuery;
        autoQuery = null;
        if (q != null && !q.isEmpty()) {
            box.setValue(q);
            search(q);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        // 这个框没注册成子控件（注册了会走原版那套，跟自定义抽屉打架），
        // 所以每帧自己把它按成焦点状态，否则 Screen.setInitialFocus 会把焦点清空、一个字符都进不来。
        if (box != null) box.setFocused(true);
        drawFrame(g);
        float t = anim();
        int f = fade();
        int x = contentX();
        int w = contentW();

        drawHeader(g, "在线音乐", "网易云音乐，仅提供公开试听曲目", busy ? "正在解析…" : status);

        // 搜索框：一条深色圆角底，框本身去掉边框，看着像同一个抽屉里的输入行
        Paint.roundRect(g, x, listTop() + 3, w, 26, 8, Paint.withAlpha(0x1B2422, (int) (215 * t)));
        Paint.roundRect(g, x, listTop() + 27, w, 1, 0, Paint.withAlpha(0xFFFFFF, (int) (24 * t)));
        // 26.3 里 EditBox 的文字走 ActiveTextCollector，直接拉它的渲染会把字吞掉，
        // 所以只拿它记输入状态，画面自己画（光标按 500ms 闪）。
        drawBoxText(g, x, w, f);

        clampScroll(songs.size());
        int top = rowsTop();
        int bottom = listBottom();
        int y = top - (int) scroll;
        g.enableScissor(x - 2, top, x + w + 2, bottom + 2);
        try {
            for (int i = 0; i < songs.size(); i++) {
                if (y + ROW_H >= top - 2 && y <= bottom) {
                    drawRow(g, songs.get(i), i, y, x, w, mouseX, mouseY, t);
                }
                y += ROW_H;
            }
        } finally {
            g.disableScissor();
        }

        if (songs.isEmpty() && !busy) {
            g.text(font, "暂无结果，输入关键词后回车搜索", x + 14, top + 10, Paint.withAlpha(0x9CB0A8, f), false);
        }

        if (maxScroll() > 1) {
            int trackX = panelX() + panelW() - 9;
            int trackH = viewH();
            int barH = Math.max(18, (int) (trackH * (double) trackH / (songs.size() * ROW_H)));
            int barY = top + (int) ((trackH - barH) * (scroll / maxScroll()));
            Paint.roundRect(g, trackX, top, 4, trackH, 2, Paint.withAlpha(0xFFFFFF, 22));
            int bw = bar.dragging() ? 6 : 4;
            Paint.roundRect(g, trackX + (4 - bw) / 2, barY, bw, barH, 3,
                    Paint.withAlpha(accent(), bar.dragging() ? 255 : 205));
            bar.update(trackX, top, trackH, barY, barH);
        } else {
            bar.hide();
        }

        String foot = (!notice.isEmpty() && Util.getMillis() - noticeAt < 4000) ? notice : "点击结果播放，滚轮浏览列表";
        drawFooter(g, foot, songs.size() + " 条");
    }

    /** 输入框里的字：空的时候是灰色提示，非空显示内容 + 一根会闪的光标。 */
    private void drawBoxText(GuiGraphicsExtractor g, int x, int w, int f) {
        String value = box == null || box.getValue() == null ? "" : box.getValue();
        int tx = x + 14;
        int ty = listTop() + 11;
        boolean blink = (Util.getMillis() / 500) % 2 == 0;
        if (value.isEmpty()) {
            g.text(font, "输入歌名、歌手，或粘贴歌曲链接", tx, ty, Paint.withAlpha(0x6F837D, f), false);
            if (blink) g.fill(tx, ty - 1, tx + 1, ty + 9, Paint.withAlpha(accent(), f));
            return;
        }
        String shown = fit(value, w - 28);
        g.text(font, shown, tx, ty, Paint.withAlpha(0xE9F2EE, f), false);
        if (blink) {
            int cw = font.width(shown);
            g.fill(tx + cw + 1, ty - 1, tx + cw + 2, ty + 9, Paint.withAlpha(accent(), f));
        }
    }

    private void drawRow(GuiGraphicsExtractor g, OnlineMusic.Song s, int i, int y,
                         int x, int w, int mouseX, int mouseY, float t) {
        boolean hover = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + ROW_H - 3;
        boolean now = s.id() == playingId;
        Glass.row(g, x, y + 1, w, ROW_H - 4, accent(), hover || now, t);

        int f = fade();
        // 左边一个小序号/播放标记
        String mark = now ? "▶" : String.format("%02d", i + 1);
        g.text(font, mark, x + 10, y + 7, Paint.withAlpha(now ? accent() : (hover ? 0xD8E6E0 : 0x6F837D), f), false);

        int durW = font.width(s.clock());
        int rightX = x + w - 12 - durW;
        String tag = s.vip() ? "会员" : "";
        int tagW = tag.isEmpty() ? 0 : font.width(tag) + 8;
        int nameMax = rightX - tagW - (x + 34) - 8;

        g.text(font, fit(s.name(), Math.max(24, nameMax)), x + 32, y + 6,
                Paint.withAlpha(now ? accent() : 0xE9F2EE, f), false);
        String sub = s.artist() + (s.album().isEmpty() ? "" : "，" + s.album());
        g.text(font, fit(sub, Math.max(24, nameMax)), x + 32, y + 15,
                Paint.withAlpha(0x8FA39D, f), false);

        if (!tag.isEmpty()) {
            Paint.roundRect(g, rightX - tagW, y + 6, tagW, 10, 3, Paint.withAlpha(0x6C7F79, (int) (120 * t)));
            g.text(font, tag, rightX - tagW + 4, y + 8, Paint.withAlpha(0xD9E6E1, f), false);
        }
        g.text(font, s.clock(), rightX, y + 8, Paint.withAlpha(0x9BAFA9, f), false);
    }

    /** 按像素宽截断，末尾补省略号。 */
    private String fit(String s, int maxW) {
        if (s == null) return "";
        if (font.width(s) <= maxW) return s;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            if (font.width(b.toString() + s.charAt(i) + "…") > maxW) break;
            b.append(s.charAt(i));
        }
        return b + "…";
    }

    // ------------------------------------------------------------ 搜索 / 播放

    private void submit() {
        if (box == null) return;
        String text = box.getValue() == null ? "" : box.getValue().trim();
        if (text.isEmpty() || busy) return;
        long id = OnlineMusic.songIdOf(text);
        if (id > 0) {
            playSong(new OnlineMusic.Song(id, "网易云 " + id, "", "", 0, false));
            return;
        }
        String low = text.toLowerCase(java.util.Locale.ROOT);
        if (low.startsWith("http://") || low.startsWith("https://")) {
            playUrl(text);
            return;
        }
        search(text);
    }

    private void search(String keyword) {
        busy = true;
        status = "搜索中…";
        Thread t = new Thread(() -> {
            List<OnlineMusic.Song> got = List.of();
            String err = null;
            String used = keyword;
            try {
                got = OnlineMusic.search(keyword, 24);
                if (got.isEmpty()) {
                    // 冷门歌经常只能按歌名搜到：原词没结果就拆关键词再试。
                    for (String alt : OnlineMusic.keywordVariants(keyword)) {
                        List<OnlineMusic.Song> retry = OnlineMusic.search(alt, 24);
                        if (!retry.isEmpty()) {
                            got = retry;
                            used = alt;
                            break;
                        }
                    }
                }
            } catch (Throwable e) {
                err = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            List<OnlineMusic.Song> list = got;
            String error = err;
            String hitKeyword = used;
            Minecraft mc = Minecraft.getInstance();
            if (mc != null) mc.execute(() -> {
                busy = false;
                if (error != null) {
                    status = "搜索失败：" + error;
                    return;
                }
                songs.clear();
                songs.addAll(list);
                scroll = 0;
                if (list.isEmpty()) {
                    status = "无匹配结果";
                } else if (!hitKeyword.equalsIgnoreCase(keyword)) {
                    status = "原词无结果，按「" + hitKeyword + "」找到 " + list.size() + " 条";
                } else {
                    status = "共 " + list.size() + " 条结果";
                }
                if (autoPlayFirst && !list.isEmpty()) {
                    autoPlayFirst = false;
                    playSong(list.get(0));
                }
            });
        }, "xl-online-search");
        t.setDaemon(true);
        t.start();
    }

    private void playSong(OnlineMusic.Song s) {
        if (busy) return;
        busy = true;
        status = "正在解析音频…";
        Thread t = new Thread(() -> {
            MusicPlayer.Track track = null;
            String err = null;
            try {
                track = OnlineMusic.toTrack(s);
            } catch (Throwable e) {
                err = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            MusicPlayer.Track ready = track;
            String error = err;
            Minecraft mc = Minecraft.getInstance();
            if (mc != null) mc.execute(() -> {
                busy = false;
                if (ready == null) {
                    status = "无法播放：" + error;
                    notice = status;
                    noticeAt = Util.getMillis();
                    return;
                }
                MusicPlayer.playOnline(ready);
                playingId = s.id();
                status = "正在播放";
                notice = "正在播放：" + s.name();
                noticeAt = Util.getMillis();
            });
        }, "xl-online-play");
        t.setDaemon(true);
        t.start();
    }

    private void playUrl(String url) {
        if (busy) return;
        busy = true;
        status = "正在连接…";
        Thread t = new Thread(() -> {
            MusicPlayer.Track track = null;
            String err = null;
            try {
                track = OnlineMusic.trackFromUrl(url, "");
            } catch (Throwable e) {
                err = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            MusicPlayer.Track ready = track;
            String error = err;
            Minecraft mc = Minecraft.getInstance();
            if (mc != null) mc.execute(() -> {
                busy = false;
                if (ready == null) {
                    status = "无法播放该地址：" + error;
                    return;
                }
                MusicPlayer.playOnline(ready);
                playingId = -1;
                status = "正在播放网络音频";
                notice = "正在播放：" + ready.title();
                noticeAt = Util.getMillis();
            });
        }, "xl-online-url");
        t.setDaemon(true);
        t.start();
    }

    // ------------------------------------------------------------ 输入

    @Override
    public boolean keyPressed(KeyEvent event) {
        // 搜索框一直占着焦点，ESC 要先在这里接住，否则退不出这一页
        if (event.key() == 256) {
            onClose();
            return true;
        }
        if (event.key() == 257) {
            submit();
            return true;
        }
        if (box != null && box.isFocused() && box.keyPressed(event)) {
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        return box != null && box.isFocused() && box.charTyped(event);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        if (box != null && box.mouseClicked(event, doubleClick)) {
            return true;
        }
        if (Clicks.isLeft(event) && bar.press(event.x(), event.y())) {
            scroll = bar.dragTo(event.y(), maxScroll());
            return true;
        }
        if (Clicks.isLeft(event)) {
            int mx = (int) event.x();
            int my = (int) event.y();
            if (mx >= contentX() && mx <= contentX() + contentW() && my >= rowsTop() && my <= listBottom()) {
                int idx = (int) ((my - rowsTop() + scroll) / ROW_H);
                if (idx >= 0 && idx < songs.size()) {
                    OnlineMusic.Song s = songs.get(idx);
                    if (s.vip()) {
                        notice = s.name() + " 需会员，将尝试公开试听";
                        noticeAt = Util.getMillis();
                    }
                    playSong(s);
                    return true;
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        scroll -= scrollY * 24;
        scroll = Math.max(0, Math.min(maxScroll(), scroll));
        return true;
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
}
