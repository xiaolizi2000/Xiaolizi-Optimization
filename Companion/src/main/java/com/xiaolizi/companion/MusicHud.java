package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2fStack;

import java.util.List;

/**
 * 音乐的界面部分：游戏内把原版经验条原地染成彩虹，标题屏右下角一张唱片卡 + 一条扁平播放条。
 *
 * <p>歌词按时间连续插值上移，不是一句一跳：句尾前 0.45 秒开始滚，
 * 当前句 1.0 倍、下一句 0.72 倍、再下一句 0.62 倍，越远越小越淡。</p>
 *
 * <p>标题屏那张卡占地方，停 {@code music.cardSeconds} 秒后整体向右滑出屏幕，
 * 换成一条和播放器一样的扁平条；鼠标压在上面时不计时。</p>
 */
public final class MusicHud {

    private static final int BAR_W = 182;
    private static final int BAR_H = 5;
    private static final int TAG_BG = 0xC0101416;
    private static final int TAG_EDGE = 0x2EFFFFFF;

    /** 一句歌词滚过去用的时间（秒）。 */
    private static final double SLIDE = 0.55;

    private MusicHud() {
    }

    private static int inkA(int a) {
        return Paint.withAlpha(Theme.ink(), a);
    }

    private static int softA(int a) {
        return Paint.withAlpha(Theme.inkSoft(), a);
    }

    private static int mutedA(int a) {
        return Paint.withAlpha(Theme.inkMuted(), a);
    }

    private static int cardFill(float alpha01) {
        float t = Math.max(0f, Math.min(1f, alpha01));
        return Paint.withAlpha(Theme.surfaceSoft(), Math.round(Theme.mixAlpha(215, 238) * t));
    }

    // ------------------------------------------------------------ 游戏内

    /** 游戏内：原版经验条位置，彩虹进度 + 两侧时间（灰底）+ 右下歌名。 */
    public static void renderInGame(GuiGraphicsExtractor g, Minecraft mc) {
        if (!MusicPlayer.enabled()) return;
        MusicPlayer.Track track = MusicPlayer.current();
        if (track == null) {
            // 本机没放歌：原版正在放音乐就把曲名也报一下
            String v = VanillaMusic.title();
            if (v != null) nativeTag(g, mc.font, mc, v);
            return;
        }
        Font font = mc.font;
        int w = mc.getWindow().getGuiScaledWidth();
        int h = mc.getWindow().getGuiScaledHeight();
        int x = (w - BAR_W) / 2;
        // 原版经验条：screenWidth/2-91 与 screenHeight-32+3，一个像素都不偏
        int y = h - 29;
        double p = MusicPlayer.progress();

        // 原版那层：外面 1px 深色描边，里面半透明黑底
        g.fill(x - 1, y - 1, x + BAR_W + 1, y + BAR_H + 1, Theme.pick(0x0E1213, 0xCBD7D2));
        g.fill(x, y, x + BAR_W, y + BAR_H, Paint.withAlpha(Theme.pick(0x000000, 0xFFFFFF), Theme.mixAlpha(140, 118)));

        int filled = (int) Math.round(BAR_W * p);
        if (filled > 0) {
            // 逐像素列取色：色相沿 x 连续插值，整条刚好一个色环，没有色块台阶
            float phase = (float) ((MusicPlayer.currentSeconds() % 20.0) / 20.0);
            for (int i = 0; i < filled; i++) {
                g.fill(x + i, y, x + i + 1, y + BAR_H,
                        rainbow(i / (float) (BAR_W - 1) + phase));
            }
            // 原版进度条顶上那一条更亮的高光
            g.fill(x, y, x + filled, y + 1, 0x4DFFFFFF);
        }

        String now = MusicPlayer.timeText(MusicPlayer.currentSeconds());
        String all = MusicPlayer.timeText(MusicPlayer.totalSeconds());
        tag(g, font, now, x - 4, y - 2, false);
        tag(g, font, all, x + BAR_W + 4, y - 2, true);

        corner(g, font, mc, track);
    }

    /**
     * F1 隐藏 GUI 时只留下桌面歌词：进度条、歌名卡、时间、操作按钮都不画。
     */
    public static void renderDesktopOnly(GuiGraphicsExtractor g, Minecraft mc) {
        if (!MusicPlayer.enabled() || !MusicPlayer.playing()) return;
        MusicPlayer.Track track = MusicPlayer.current();
        if (track == null || track.lyrics().isEmpty()) return;
        int w = mc.getWindow().getGuiScaledWidth();
        int h = mc.getWindow().getGuiScaledHeight();
        desktopLyric(g, mc.font, track, MusicPlayer.smoothSeconds(), w / 2,
                Math.round(h * hudLyricY() / 100f), Math.round(w * 0.62f), 235, 0xFFC4D2CB);
    }

    /**
     * 歌名 + 歌词挪到右下角成一组：经验条上面是血条和物品名、左下是聊天、正中是物品栏，
     * 只有右下这一块是空的，放这里谁都不压。
     */
    private static void corner(GuiGraphicsExtractor g, Font font, Minecraft mc, MusicPlayer.Track track) {
        int w = mc.getWindow().getGuiScaledWidth();
        int h = mc.getWindow().getGuiScaledHeight();

        // 歌名太长就折行，最多三行；书名号的后半截永远贴在最末一行，免得单独占一行
        int maxW = Math.max(120, Math.min(240, w * 2 / 5));
        List<String> lines = wrapText(font, "【" + track.title(), maxW, 3);
        lines.set(lines.size() - 1, lines.get(lines.size() - 1) + "】");
        int widest = 9;
        for (String l : lines) widest = Math.max(widest, font.width(l));

        // 模组自己的隐藏式字幕：一句歌词，接在歌名下面，样式照原版字幕（白字 + 阴影，不描边）
        List<String> caps = List.of();
        if (captionOn() && MusicPlayer.playing()) {
            MusicPlayer.Lyric cur = MusicPlayer.lyricAt(MusicPlayer.smoothSeconds());
            if (cur != null && cur.text() != null && !cur.text().isBlank()) {
                caps = wrapText(font, cur.text().trim(), maxW, 2);
                for (String c : caps) widest = Math.max(widest, font.width(c));
            }
        }

        int right = w - 6;
        // 灰底只包住字本身，不再撑满半个屏
        int boxW = widest + 10;
        int capH = caps.isEmpty() ? 0 : caps.size() * 11 + 2;
        int boxH = 10 + lines.size() * 11 + capH;
        int boxTop = h - 46 - boxH;
        Paint.roundRect(g, right - boxW, boxTop, boxW + 4, boxH, 4,
                Paint.withAlpha(Theme.pick(0x000000, 0xFFFFFF), Theme.mixAlpha(0x40, 0xA8)));

        // 「正在播放」后面留一个空格再换行，跟歌名之间空一格，不贴着边
        String head = "正在播放 ";
        g.text(font, head, right - 4 - font.width(head), boxTop + 3, Theme.inkSoft(), true);

        int color = MusicPlayer.playing()
                ? rainbow((float) ((MusicPlayer.currentSeconds() % 20.0) / 20.0))
                : Theme.inkSoft();
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            g.text(font, l, right - 4 - font.width(l), boxTop + 13 + i * 11, color, true);
        }

        if (!caps.isEmpty()) {
            int cy = boxTop + 13 + lines.size() * 11 + 2;
            // 原版隐藏式字幕就是这个味：纯白带阴影，没有描边也没有彩色
            for (int i = 0; i < caps.size(); i++) {
                String c = caps.get(i);
                g.text(font, c, right - 4 - font.width(c), cy + i * 11, Theme.ink(), true);
            }
        }

        if (MusicPlayer.playing()) {
            // 世界内：下一句比上一句灰一档，安静但不糊
            desktopLyric(g, font, track, MusicPlayer.smoothSeconds(), w / 2,
                    Math.round(h * hudLyricY() / 100f), Math.round(w * 0.62f), 235, 0xFFC4D2CB);
        }
    }

    private static boolean captionOn() {
        try {
            return CompanionClientConfig.MOD_CAPTION.get();
        } catch (Throwable ignored) {
            return true;
        }
    }

    /** 我们画字幕的时候把原版隐藏式字幕藏起来，停了（或关了开关）再原样还回去。 */
    private static Boolean vanillaSubsHidden;
    private static boolean subsHookAdded;

    public static void tickCaptions(Minecraft mc) {
        if (mc == null) return;
        try {
            boolean hide = captionOn() && MusicPlayer.enabled() && MusicPlayer.playing();
            if (hide) {
                if (mc.options.showSubtitles().get()) {
                    vanillaSubsHidden = Boolean.TRUE;
                    mc.options.showSubtitles().set(false);
                    addSubsHook();
                }
            } else if (Boolean.TRUE.equals(vanillaSubsHidden)) {
                mc.options.showSubtitles().set(true);
                vanillaSubsHidden = null;
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 关游戏时如果正放着歌，原版字幕还压着「关」；MC 可能顺手把 options.txt 存成关，
     * 所以再挂个关机钩子把它改回来并存盘，下次进来字幕还是开着。
     */
    private static void addSubsHook() {
        if (subsHookAdded) return;
        subsHookAdded = true;
        try {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                if (!Boolean.TRUE.equals(vanillaSubsHidden)) return;
                try {
                    Minecraft mc = Minecraft.getInstance();
                    if (mc == null) return;
                    mc.options.showSubtitles().set(true);
                    mc.options.save();
                } catch (Throwable ignored) {
                }
            }, "xl-subs-restore"));
        } catch (Throwable ignored) {
        }
    }

    /** 退出游戏前一定把原版字幕设置还回去，别让它跟着 options.txt 一起存成关。 */
    public static void restoreSubtitles(Minecraft mc) {
        if (!Boolean.TRUE.equals(vanillaSubsHidden) || mc == null) return;
        try {
            mc.options.showSubtitles().set(true);
        } catch (Throwable ignored) {
        }
        vanillaSubsHidden = null;
    }

    /** 按宽度硬折行，最多 maxLines 行，最后一行超长时补省略号。 */
    private static List<String> wrapText(Font font, String s, int maxW, int maxLines) {
        List<String> out = new java.util.ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            cur.append(c);
            if (font.width(cur.toString()) > maxW && cur.length() > 1) {
                // 折到下一行：把刚吃进来的这个字还回去
                cur.setLength(cur.length() - 1);
                if (out.size() + 1 >= maxLines) {
                    while (cur.length() > 1 && font.width(cur + "…") > maxW) {
                        cur.setLength(cur.length() - 1);
                    }
                    out.add(cur + "…");
                    return out;
                }
                out.add(cur.toString());
                cur.setLength(0);
                cur.append(c);
            }
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    /** 原版音乐在放的时候，右下角只报一句曲名，不给进度和按钮。 */
    private static void nativeTag(GuiGraphicsExtractor g, Font font, Minecraft mc, String name) {
        int w = mc.getWindow().getGuiScaledWidth();
        int h = mc.getWindow().getGuiScaledHeight();
        String s = "♪ " + name;
        s = fit(font, s, Math.max(90, w / 3));
        int tw = font.width(s);
        int right = w - 6;
        int y = h - 40;
        Paint.roundRect(g, right - tw - 8, y - 3, tw + 12, 13, 4, 0x50000000);
        g.text(font, s, right - tw - 2, y, 0xFFA9C3BA, true);
    }

    /**
     * 歌词堆叠：当前句最大最亮，下一句小一号，再往后只剩个影子。
     *
     * <p>位移走 smoothstep（起手和收尾速度都是 0），字号按"离当前句多远"连续衰减，
     * 所有行按字底对齐，所以字号变了基线也不动，整组是慢慢推上去的。</p>
     */
    private static void lyricStack(GuiGraphicsExtractor g, Font font, MusicPlayer.Track track,
                                   double now, int right, int baseY, float rowGap, int maxW) {
        List<MusicPlayer.Lyric> all = track.lyrics();
        if (all.isEmpty()) return;
        int cur = currentIndex(all, now);
        float slide = ease((float) slideProgress(all, cur, now));

        for (int k = -1; k <= 2; k++) {
            int idx = cur + k;
            if (idx < 0 || idx >= all.size()) continue;
            float d = k - slide;
            if (d < -1.2f || d > 2.2f) continue;
            float u = Math.min(1f, Math.abs(d) / 2.6f);
            float scale = 0.50f + 0.80f * (float) Math.pow(1f - u, 3.4);   // 1.30 → 0.50
            int alpha = (int) (255 * Math.pow(1f - u, 1.7));
            int argb = Paint.withAlpha(mixColor(0xFFEAF3EE, 0xFF9FB4AE,
                    Math.min(1f, Math.abs(d) / 0.9f)), alpha);
            int rowY = baseY + Math.round(d * rowGap);
            int y = rowY + Math.round(9f * (1f - scale));
            String s = fit(font, all.get(idx).text(), (int) (maxW / Math.max(0.5f, scale)));
            float sw = font.width(s) * scale;
            scaledText(g, font, s, right - Math.round(sw), y, scale, argb);
        }
    }

    /** 起止都停一下的缓动，避免位移突然起步、突然刹车。 */
    private static float ease(float t) {
        float x = Math.max(0f, Math.min(1f, t));
        return x * x * (3f - 2f * x);
    }

    /**
     * 仿网易云桌面歌词：两行字居中，当前句大而亮，下一句小一号。
     * 标题屏卡片收起后和世界内共用这一份。
     */
    private static void desktopLyric(GuiGraphicsExtractor g, Font font, MusicPlayer.Track track,
                                     double now, int centerX, int y, int maxW, int alpha, int nextColor) {
        List<MusicPlayer.Lyric> all = track.lyrics();
        lyricBoxW = 0;
        if (all.isEmpty() || alpha <= 4) return;
        float sc = lyricScale();
        int cur = currentIndex(all, now);
        if (cur < 0) {
            // 前奏还没到第一句：把第一句当预告，压小放
            float ps = sc * 0.72f;
            List<String> pre = wrapAll(font, all.get(0).text(), Math.max(60, (int) (maxW / ps)));
            int ph = Math.round(11 * ps);
            int py = y + 4 - (ph * (pre.size() - 1)) / 2;
            for (int i = 0; i < pre.size(); i++) {
                drawOutlined(g, font, pre.get(i), centerX, py + i * ph, ps,
                        Paint.withAlpha(0xFFD6E5DF, (int) (alpha * 0.75f)));
            }
            return;
        }
        if (cur != lyricLine) {
            lyricLine = cur;
            lyricLineAt = System.currentTimeMillis();
        }
        float fade = Math.min(1f, (System.currentTimeMillis() - lyricLineAt) / 260f);
        int a = (int) (alpha * (0.5f + 0.5f * fade));
        // 太长的句子按窗口宽度折行，整句一个字都不丢
        int charW = Math.max(60, (int) (maxW / sc));
        List<String> lines = wrapAll(font, all.get(cur).text(), charW);
        if (lines.isEmpty()) return;
        int lineH = Math.round(11 * sc);
        int mainH = Math.round(9 * sc);
        int blockH = lineH * (lines.size() - 1) + mainH;

        float ns = sc * 0.72f;
        int nh = Math.round(11 * ns);
        List<String> next = cur + 1 < all.size()
                ? wrapAll(font, all.get(cur + 1).text(), Math.max(60, (int) (maxW / ns)))
                : List.of();
        int nextH = next.isEmpty() ? 0 : nh * (next.size() - 1) + Math.round(9 * ns) + 5;

        // 多行时整块以设置里的高度为中心，再保证不压到底部的播放卡
        int sy = y - (blockH - mainH) / 2 + Math.round((1f - fade) * 6f);
        int bottomLimit = net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScaledHeight() - 84;
        if (sy + blockH + nextH > bottomLimit) sy -= (sy + blockH + nextH - bottomLimit);
        if (sy < 4) sy = 4;

        int widest = 0;
        for (int i = 0; i < lines.size(); i++) {
            drawOutlined(g, font, lines.get(i), centerX, sy + i * lineH, sc,
                    Paint.withAlpha(0xFFFDFFFF, a));
            widest = Math.max(widest, Math.round(font.width(lines.get(i)) * sc));
        }

        int textX = centerX - widest / 2;
        // 热区跟着这整块字走，不把整行空白都算进去
        lyricBoxX = textX;
        lyricBoxY = sy;
        lyricBoxW = Math.max(1, widest);
        lyricBoxH = blockH;
        if (dragging) {
            // 拖动时只给当前这句镶一圈贴字的细边
            Paint.stroke(g, textX - 1, sy - 1, widest + 2, blockH + 2, 2,
                    Paint.withAlpha(0xFF4FE0A0, 150));
        }

        if (!next.isEmpty()) {
            int ny = sy + blockH + 5;
            // 双语时下一句常是译文，颜色比当前句灰一档，但不至于糊进背景
            for (int i = 0; i < next.size(); i++) {
                drawOutlined(g, font, next.get(i), centerX, ny + i * nh, ns,
                        Paint.withAlpha(nextColor, (int) (alpha * 0.98f)));
            }
        }
    }

    /** 按宽度折行，不省略、不限行数：一句多长就铺几行。 */
    private static List<String> wrapAll(Font font, String s, int maxW) {
        List<String> out = new java.util.ArrayList<>();
        if (s == null) return out;
        String rest = s.trim();
        int guard = 0;
        while (!rest.isEmpty() && guard++ < 64) {
            if (font.width(rest) <= maxW) {
                out.add(rest);
                break;
            }
            int n = rest.length();
            while (n > 1 && font.width(rest.substring(0, n)) > maxW) n--;
            int sp = rest.lastIndexOf(' ', n);
            if (sp > 0 && sp >= n / 2) n = sp;
            String head = rest.substring(0, n).trim();
            if (!head.isEmpty()) out.add(head);
            rest = rest.substring(n).trim();
        }
        return out;
    }

    /** 带 1px 四向暗边的一段字，压在主菜单那种花背景上也读得清。 */
    private static void drawOutlined(GuiGraphicsExtractor g, Font font, String s, int centerX,
                                     int y, float scale, int argb) {
        int w = Math.round(font.width(s) * scale);
        int x = centerX - w / 2;
        int sa = (int) (((argb >>> 24) & 255) * 0.82f);
        int shadow = (sa << 24) | 0x0A100F;
        scaledText(g, font, s, x - 1, y, scale, shadow);
        scaledText(g, font, s, x + 1, y, scale, shadow);
        scaledText(g, font, s, x, y - 1, scale, shadow);
        scaledText(g, font, s, x, y + 1, scale, shadow);
        scaledText(g, font, s, x, y, scale, argb);
    }

    private static int lyricX() {
        try {
            return CompanionClientConfig.LYRIC_X.get();
        } catch (Throwable ignored) {
            return 76;
        }
    }

    private static int lyricY() {
        try {
            return CompanionClientConfig.LYRIC_Y.get();
        } catch (Throwable ignored) {
            return 54;
        }
    }

    public static int hudLyricY() {
        try {
            return CompanionClientConfig.HUD_LYRIC_Y.get();
        } catch (Throwable ignored) {
            return 66;
        }
    }

    private static float lyricScale() {
        try {
            return (float) (double) CompanionClientConfig.LYRIC_SCALE.get();
        } catch (Throwable ignored) {
            return 1.45f;
        }
    }

    /** 标题屏：按住歌词能不能开始拖。 */
    public static boolean lyricDragStart(double mx, double my) {
        if (lyricBoxW <= 0) return false;
        if (mx < lyricBoxX - 6 || mx > lyricBoxX + lyricBoxW + 6) return false;
        if (my < lyricBoxY - 6 || my > lyricBoxY + lyricBoxH + 6) return false;
        dragDX = mx - (lyricBoxX + lyricBoxW / 2.0);
        dragDY = my - lyricBoxY;
        dragging = true;
        return true;
    }

    public static boolean dragging() {
        return dragging;
    }

    public static void lyricDrag(double mx, double my, int w, int h) {
        if (!dragging || w <= 0 || h <= 0) return;
        int px = (int) Math.round(Math.max(5, Math.min(95, (mx - dragDX) / w * 100)));
        int py = (int) Math.round(Math.max(10, Math.min(95, (my - dragDY) / h * 100)));
        try {
            CompanionClientConfig.LYRIC_X.set(px);
            CompanionClientConfig.LYRIC_Y.set(py);
        } catch (Throwable ignored) {
        }
    }

    public static void lyricDragEnd() {
        if (!dragging) return;
        dragging = false;
        try {
            CompanionClientConfig.SPEC.save();
        } catch (Throwable ignored) {
        }
    }

    private static void drawCentered(GuiGraphicsExtractor g, Font font, String s, int centerX,
                                     int y, float scale, int argb) {
        int w = Math.round(font.width(s) * scale);
        scaledText(g, font, s, centerX - w / 2, y, scale, argb);
    }

    private static int mixColor(int c1, int c2, float t) {
        float k = Math.max(0f, Math.min(1f, t));
        int a = (int) (((c1 >>> 24) & 255) * (1f - k) + ((c2 >>> 24) & 255) * k);
        int r = (int) (((c1 >>> 16) & 255) * (1f - k) + ((c2 >>> 16) & 255) * k);
        int gg = (int) (((c1 >>> 8) & 255) * (1f - k) + ((c2 >>> 8) & 255) * k);
        int b = (int) ((c1 & 255) * (1f - k) + (c2 & 255) * k);
        return (a << 24) | (r << 16) | (gg << 8) | b;
    }

    /** 当前句下标；还没到第一句就是 -1。 */
    private static int currentIndex(List<MusicPlayer.Lyric> all, double now) {
        int idx = -1;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).time() <= now) idx = i;
            else break;
        }
        return idx;
    }

    /** 距离下一句还有 SLIDE 秒时开始滑，返回 0..1。 */
    private static double slideProgress(List<MusicPlayer.Lyric> all, int cur, double now) {
        if (cur < 0 || cur + 1 >= all.size()) return 0;
        double next = all.get(cur + 1).time();
        double span = Math.min(SLIDE, Math.max(0.12, next - all.get(cur).time()));
        double start = next - span;
        if (now <= start) return 0;
        return Math.min(1, (now - start) / span);
    }

    private static MusicPlayer.Lyric lyricAt(MusicPlayer.Track t, int i) {
        int cur = currentIndex(t.lyrics(), MusicPlayer.currentSeconds());
        int idx = cur + i + 1;
        return idx >= 0 && idx < t.lyrics().size() ? t.lyrics().get(idx) : null;
    }

    /** 带缩放的一段字；缩放从左上角起算，所以先把原点挪到这段字的左上角。 */
    private static void scaledText(GuiGraphicsExtractor g, Font font, String s, int x, int y,
                                   float scale, int argb) {
        if (scale > 0.995f && scale < 1.005f) {
            g.text(font, s, x, y, argb, true);
            return;
        }
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(scale, scale);
        g.text(font, s, 0, 0, argb, true);
        pose.popMatrix();
    }

    /** 基岩版那种灰底：文字后面垫一块小圆角，右/左按 anchor 决定。 */
    private static void tag(GuiGraphicsExtractor g, Font font, String text,
                            int anchorX, int y, boolean anchorIsLeft) {
        int tw = font.width(text);
        int x0 = anchorIsLeft ? anchorX : anchorX - tw;
        Paint.roundRect(g, x0 - 3, y - 2, tw + 6, 11, 3,
                Paint.withAlpha(Theme.pick(0x101416, 0xFFFFFF), Theme.mixAlpha(0xC0, 0xD8)));
        Paint.roundRect(g, x0 - 3, y + 8, tw + 6, 1, 1,
                Paint.withAlpha(Theme.line(), Theme.mixAlpha(0x2E, 0x30)));
        g.text(font, text, x0, y, inkA(255), true);
    }

    // ------------------------------------------------------------ 标题屏

    /** 卡片第一次出现的时刻，用于"N 秒后收起"。 */
    private static long cardShownAt;
    /** 上一次画标题屏时放的是第几首，换歌才重新亮大卡片。 */
    private static int lastCardTrack = Integer.MIN_VALUE;
    private static boolean showingEmptyLibraryCard;
    /** 桌面歌词上一次换句的时刻，用来做淡入。 */
    private static int lyricLine = Integer.MIN_VALUE;
    private static long lyricLineAt;
    /** 标题屏歌词的可拖区域（上一次绘制时算出来的）。 */
    private static int lyricBoxX;
    private static int lyricBoxY;
    private static int lyricBoxW;
    private static int lyricBoxH;
    private static boolean dragging;
    /** 扁平小条是否已经露过面；露过就一直留着，切歌时和大卡片一起显示。 */
    private static boolean flatShown;
    private static double dragDX;
    private static double dragDY;
    /** 卡片滑出的完成度 0..1，供别处判断。 */
    private static float cardSlide;

    /** 扁平条上每个可点区：{x, y, w, h, action}。 */
    private static final int[][] flatHit = new int[16][5];
    private static int flatHitCount;
    private static int flatX;
    private static int flatY;
    private static int flatW;
    private static int flatH;

    public static final int ACT_NONE = 0;
    public static final int ACT_PREV = 1;
    public static final int ACT_TOGGLE = 2;
    public static final int ACT_NEXT = 3;
    public static final int ACT_LYRICS = 4;
    public static final int ACT_FOLDER = 5;
    public static final int ACT_CARD = 6;

    /** 音量按钮和向上的垂直滑块。 */
    private static boolean volumeOpen;
    private static boolean volumeDragging;
    private static boolean volumeVisible;
    private static int volumeButtonX;
    private static int volumeButtonY;
    private static int volumePopupX;
    private static int volumePopupY;
    private static final int VOLUME_BUTTON_W = 18;
    private static final int VOLUME_BUTTON_H = 18;
    private static final int VOLUME_POPUP_W = 28;
    private static final int VOLUME_POPUP_H = 84;

    /** 标题屏：大卡片（N 秒后右滑收起）+ 扁平播放条。 */
    public static void renderTitle(GuiGraphicsExtractor g, Minecraft mc, int mouseX, int mouseY) {
        if (!MusicPlayer.enabled()) return;
        MusicPlayer.Track track = MusicPlayer.current();
        boolean emptyLibrary = track == null && MusicPlayer.count() == 0;
        // 换歌才把大卡片请回来：同一首里就一直停在下面那条小条上
        int playing = track == null ? (emptyLibrary ? Integer.MIN_VALUE + 1 : Integer.MIN_VALUE + 2)
                : MusicPlayer.index();
        if (playing != lastCardTrack || emptyLibrary != showingEmptyLibraryCard) {
            boolean firstEver = lastCardTrack == Integer.MIN_VALUE;
            lastCardTrack = playing;
            showingEmptyLibraryCard = emptyLibrary;
            if (!firstEver) reopenCard();
        }
        Font font = mc.font;
        int w = mc.getWindow().getGuiScaledWidth();
        int h = mc.getWindow().getGuiScaledHeight();
        int accent = LauncherInfo.accentColor();
        boolean flatOnly = flatBarOn();

        int cardW = 200;
        // 有歌在放时留够四行字（歌名/歌手/时间/歌词/下一句）+ 左下「音乐文件夹」，别让按钮压住下一句
        int cardH = emptyLibrary ? 104 : track == null ? 64 : 96;
        int x = Math.max(10, w - cardW - 10);
        int y = h - cardH - 46;

        if (cardShownAt == 0) cardShownAt = System.currentTimeMillis();
        int keep = emptyLibrary ? 10 : cardSeconds();
        float anim = cardAnimSeconds();
        double elapsed = (System.currentTimeMillis() - cardShownAt) / 1000.0;
        // 入场：从右边 46 像素外滑回来，透明度一起爬，用同样的动画时长
        float enter = Paint.easeOut((float) Math.max(0f, Math.min(1f, elapsed / anim)));
        float slide = 0f;
        if (keep > 0) {
            double past = elapsed - keep;
            slide = (float) Math.max(0, Math.min(1, past / anim));
        }
        cardSlide = Paint.easeOut(slide);
        float cardAlpha = enter * (1f - cardSlide);
        int cardDx = Math.round((1f - enter) * 46f) + Math.round(cardSlide * (cardW + 30));

        // 收起完成后不再画卡片（扁平条顶上）
        flatHitCount = 0;
        volumeVisible = false;
        if (cardAlpha > 0.004f) {
            volumeOpen = false;
            volumeDragging = false;
            if (emptyLibrary) {
                drawEmptyLibraryCard(g, font, x + cardDx, y, cardW, cardH, accent,
                        mouseX, mouseY, cardAlpha);
            } else {
                drawCard(g, font, mc, track, x + cardDx, y, cardW, cardH,
                        accent, mouseX, mouseY, cardAlpha);
            }
        }

        if (flatOnly && !emptyLibrary) {
            // 小条跟着大卡片一起走：等卡片开始收了再从下往上滑，滑升的时长同样由「卡片动画」控制
            float in = Paint.easeOut(Math.max(0f, Math.min(1f, slide * 1.62f - 0.24f)));
            // 小条出场过一次就一直留着：点它的「下一曲」让大卡片回来时也不消失
            if (in > 0.985f) flatShown = true;
            float show = flatShown ? 1f : in;
            if (show > 0f) {
                drawFlatBar(g, font, track, accent, show, mouseX, mouseY);
            }
        }

        // 卡片收走以后，歌词以桌面歌词的样子留在这里（位置可拖，存在配置里）
        if (!emptyLibrary && track != null && cardSlide > 0.28f) {
            int la = (int) (255 * Math.min(1f, (cardSlide - 0.28f) / 0.45f));
            desktopLyric(g, font, track, MusicPlayer.smoothSeconds(),
                    Math.round(w * lyricX() / 100f), Math.round(h * lyricY() / 100f),
                    Math.round(w * 0.40f), la, 0xFFEAF5F0);
        }

        if (volumeOpen && volumeVisible) {
            drawVolumePopup(g, font, accent);
        }
    }

    private static void drawEmptyLibraryCard(GuiGraphicsExtractor g, Font font, int x, int y, int cardW,
                                             int cardH, int accent, int mouseX, int mouseY, float alpha) {
        int a = (int) (255 * Math.max(0f, Math.min(1f, alpha)));
        if (a <= 2) return;
        addHit(x, y, cardW, cardH, ACT_CARD);
        if (Theme.vanillaStyle()) {
            g.fill(x, y, x + cardW, y + cardH,
                    Paint.withAlpha(Theme.pick(0x202020, 0xF2F6F4), (int) (238 * (a / 255f))));
            g.fill(x, y, x + cardW, y + 1, Paint.withAlpha(Theme.pick(0x000000, 0x17211D), a));
        } else {
            Paint.roundRect(g, x, y, cardW, cardH, 12, cardFill(alpha));
            Paint.roundRect(g, x + 5, y + 10, 2, cardH - 20, 1, Paint.withAlpha(accent, (int) (200 * (a / 255f))));
        }
        g.text(font, "♪", x + 15, y + 13, Paint.withAlpha(accent, a), false);
        g.text(font, "本地曲库暂无音乐", x + 34, y + 13, inkA(a), false);
        g.text(font, "请将音乐放入游戏目录", x + 14, y + 31, softA(a), false);
        g.text(font, "Music 文件夹", x + 14, y + 44, inkA(a), false);
        g.text(font, "歌词请保存为同名 .lrc 文件", x + 14, y + 58, softA(a), false);
        g.text(font, "按 F12 扫描并播放", x + 14, y + 72, mutedA(a), false);
        chip(g, font, x + 14, y + cardH - 17, accent, mouseX, mouseY, a);
    }

    private static int cardSeconds() {
        try {
            return Math.max(0, Math.min(120, CompanionClientConfig.MUSIC_CARD_SECONDS.get()));
        } catch (Throwable ignored) {
            return 10;
        }
    }

    /** 卡片进出场动画时长（秒），设置里可调。 */
    public static float cardAnimSeconds() {
        try {
            double v = CompanionClientConfig.MUSIC_CARD_ANIM.get();
            return (float) Math.max(0.2, Math.min(6.0, v));
        } catch (Throwable ignored) {
            return 0.9f;
        }
    }

    private static boolean flatBarOn() {
        try {
            return CompanionClientConfig.MUSIC_FLAT.get();
        } catch (Throwable ignored) {
            return true;
        }
    }

    /** 卡片本体。 */
    private static void drawCard(GuiGraphicsExtractor g, Font font, Minecraft mc, MusicPlayer.Track track,
                                 int x, int y, int cardW, int cardH, int accent,
                                 int mouseX, int mouseY, float alpha) {
        int a = (int) (255 * Math.max(0f, Math.min(1f, alpha)));
        if (a <= 2) return;
        // 整张卡先占坑：卡身上的空白处也吃点击，别漏到底下的原版按钮
        addHit(x, y, cardW, cardH, ACT_CARD);
        if (Theme.vanillaStyle()) {
            g.fill(x, y, x + cardW, y + cardH,
                    Paint.withAlpha(Theme.pick(0x202020, 0xF2F6F4), (int) (238 * (a / 255f))));
            g.fill(x, y, x + cardW, y + 1, Paint.withAlpha(Theme.pick(0x000000, 0x17211D), a));
        } else {
            Paint.roundRect(g, x, y, cardW, cardH, 12, cardFill(alpha));
            Paint.roundRect(g, x + 5, y + 10, 2, cardH - 20, 1, Paint.withAlpha(accent, (int) (200 * (a / 255f))));
        }

        if (track == null) {
            String v = VanillaMusic.title();
            if (v != null) {
                // 原版音乐：只报曲名，不开走带键
                g.text(font, "♪", x + 18, y + 18, Paint.withAlpha(accent, a), false);
                g.text(font, fit(font, v, cardW - 52), x + 36, y + 14, inkA(a), false);
                g.text(font, "原版音乐", x + 36, y + 26, mutedA(a), false);
                chip(g, font, x + 14, y + cardH - 17, accent, mouseX, mouseY, a);
                return;
            }
            boolean have = MusicPlayer.count() > 0;
            g.text(font, have ? "未播放" : "无曲目", x + 46, y + 22, softA(a), false);
            g.text(font, "F12 播放", x + 46, y + 34, mutedA(a), false);
            chip(g, font, x + 14, y + cardH - 17, accent, mouseX, mouseY, a);
            return;
        }

        disc(g, x + 14, y + 14, 28, accent, MusicPlayer.playing(), track, a);
        int tx = x + 50;
        int pw = cardW - 62;
        String name = track.title();
        g.text(font, fit(font, name, pw), tx, y + 10,
                Paint.withAlpha(MusicPlayer.playing() ? accent : Theme.inkSoft(), a), false);
        String who = track.artist().isEmpty() ? "本地音乐" : track.artist();
        g.text(font, fit(font, who, pw), tx, y + 22, mutedA(a), false);

        int py = y + 34;
        g.fill(tx, py, tx + pw, py + 3,
                Paint.withAlpha(Theme.pick(0xFFFFFF, 0x17211D), (int) (58 * (a / 255f))));
        int fillW = (int) Math.round(pw * MusicPlayer.progress());
        for (int i = 0; i < fillW; i++) {
            g.fill(tx + i, py, tx + i + 1, py + 3,
                    Paint.withAlpha(rainbow(i / (float) Math.max(1, pw - 1)), a));
        }
        String now = MusicPlayer.timeText(MusicPlayer.currentSeconds());
        String all = MusicPlayer.timeText(MusicPlayer.totalSeconds());
        g.text(font, now, tx, py + 6, softA(a), false);
        g.text(font, all, tx + pw - font.width(all), py + 6, mutedA(a), false);

        MusicPlayer.Lyric cur = MusicPlayer.lyricAt(MusicPlayer.currentSeconds());
        if (cur != null) {
            g.text(font, fit(font, cur.text(), pw), tx, py + 16, inkA(a), false);
        }
        MusicPlayer.Lyric next = lyricAt(track, 0);
        if (next != null) {
            String ns = fit(font, next.text(), (int) (pw / 0.86f));
            scaledText(g, font, ns, tx, py + 27, 0.86f, softA((int) (a * 0.92f)));
        }
        chip(g, font, x + 14, y + cardH - 17, accent, mouseX, mouseY, a);
    }

    // ------------------------------------------------------------ 扁平条

    /** 一条播放器：封面 + 歌名/歌手 + 三个走带键 + 歌词 + 文件夹，底部一条细进度。 */
    private static void drawFlatBar(GuiGraphicsExtractor g, Font font, MusicPlayer.Track track,
                                    int accent, float t, int mouseX, int mouseY) {
        int screenW = mkWidth();
        int flatFull = Math.max(190, Math.min(330, screenW - 28));
        flatW = flatFull;
        flatH = 34;
        int x = Math.max(6, screenW - flatW - 10);
        // 从屏幕下沿升上来，不是从右边滑进来
        int y = mkHeight() - flatH - 12 + Math.round((1f - t) * (flatH + 20));
        flatX = x;
        flatY = y;

        Paint.roundRect(g, x, y, flatW, flatH, 9,
                Paint.withAlpha(Theme.surfaceSoft(), (int) (Theme.mixAlpha(232, 245) * t)));
        Paint.stroke(g, x, y, flatW, flatH, 9, Paint.withAlpha(accent, (int) (56 * t)));
        // 整条先占坑，键与键之间的缝也不放过点击
        addHit(x, y, flatW, flatH, ACT_CARD);

        // 控件整体左移一格，给歌词左边的音量按钮腾位置
        int by = y + (flatH - 18) / 2;
        int bx = x + flatW - 176;
        int lx = x + flatW - 62;
        int volumeX = lx - 24;
        volumeButtonX = volumeX;
        volumeButtonY = by;
        volumeVisible = true;

        int tx = x + 40;
        if (track == null) {
            String v = VanillaMusic.title();
            if (v != null) {
                g.text(font, "♪ " + fit(font, v, 108), tx, y + 7, inkA((int) (255 * t)), false);
                g.text(font, "原版音乐", tx, y + 19, mutedA((int) (255 * t)), false);
            } else {
                boolean have = MusicPlayer.count() > 0;
                g.text(font, have ? "未播放" : "无曲目", tx, y + 8, softA((int) (255 * t)), false);
                g.text(font, "F12 播放", tx, y + 19, mutedA((int) (255 * t)), false);
            }
        } else {
            disc(g, x + 7, y + 7, 20, accent, MusicPlayer.playing(), track, (int) (255 * t));
            int nameW = Math.max(52, Math.min(112, bx - tx - 8));
            g.text(font, fit(font, track.title(), nameW), tx, y + 7,
                    Paint.withAlpha(MusicPlayer.playing() ? accent : Theme.ink(), (int) (255 * t)), false);
            String who = track.artist().isEmpty() ? "本地音乐" : track.artist();
            g.text(font, fit(font, who, nameW), tx, y + 19, mutedA((int) (255 * t)), false);
        }

        // 走带键：上一首 / 播放暂停 / 下一首
        addHit(bx, by, 18, 18, ACT_PREV);
        addHit(bx + 24, by, 18, 18, ACT_TOGGLE);
        addHit(bx + 56, by, 18, 18, ACT_NEXT);
        boolean hovP = inside(mouseX, mouseY, bx, by, 18, 18);
        boolean hovT = inside(mouseX, mouseY, bx + 24, by, 18, 18);
        boolean hovN = inside(mouseX, mouseY, bx + 56, by, 18, 18);
        int ce = inkA((int) (255 * t));
        int ch = Paint.withAlpha(accent, (int) (255 * t));
        prevIcon(g, bx + 2, by + 3, 12, hovP ? ch : ce);
        if (MusicPlayer.playing() && !MusicPlayer.pausePending()) pauseIcon(g, bx + 28, by + 3, 10, hovT ? ch : ce);
        else playIcon(g, bx + 28, by + 3, 10, hovT ? ch : ce);
        nextIcon(g, bx + 58, by + 3, 12, hovN ? ch : ce);

        // 歌词 / 文件夹
        addHit(lx, by, 20, 18, ACT_LYRICS);
        addHit(lx + 26, by, 20, 18, ACT_FOLDER);
        boolean hovL = inside(mouseX, mouseY, lx, by, 20, 18);
        boolean hovF = inside(mouseX, mouseY, lx + 26, by, 20, 18);
        String lyricLabel = "词";
        int lyricW = font.width(lyricLabel);
        g.text(font, lyricLabel, lx + Math.max(2, (20 - lyricW) / 2), by + 5, hovL ? ch : ce, false);
        folderIcon(g, lx + 29, by + 4, hovF ? ch : ce);

        // 音量：按钮在歌词左边，点开向上弹垂直滑块
        boolean hovV = inside(mouseX, mouseY, volumeX, by, VOLUME_BUTTON_W, VOLUME_BUTTON_H);
        Paint.roundRect(g, volumeX, by, VOLUME_BUTTON_W, VOLUME_BUTTON_H, 4,
                hovV ? Paint.withAlpha(accent, (int) (42 * t)) : 0);
        volumeIcon(g, volumeX + 3, by + 3, 12, hovV || volumeOpen ? ch : ce,
                CompanionClientConfig.MUSIC_VOLUME.get() <= 0);

        // 底部细进度
        int pw = flatW - 20;
        int px = x + 10;
        int py = y + flatH - 4;
        g.fill(px, py, px + pw, py + 1,
                Paint.withAlpha(Theme.pick(0xFFFFFF, 0x17211D), (int) (34 * t)));
        int fw = (int) Math.round(pw * MusicPlayer.progress());
        if (fw > 0) {
            g.fill(px, py, px + fw, py + 1, Paint.withAlpha(accent, (int) (230 * t)));
        }
    }

    private static void addHit(int x, int y, int w, int h, int action) {
        if (flatHitCount >= flatHit.length) return;
        flatHit[flatHitCount][0] = x;
        flatHit[flatHitCount][1] = y;
        flatHit[flatHitCount][2] = w;
        flatHit[flatHitCount][3] = h;
        flatHit[flatHitCount][4] = action;
        flatHitCount++;
    }

    private static boolean inside(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    private static int mkWidth() {
        try {
            return Minecraft.getInstance().getWindow().getGuiScaledWidth();
        } catch (Throwable ignored) {
            return 320;
        }
    }

    private static int mkHeight() {
        try {
            return Minecraft.getInstance().getWindow().getGuiScaledHeight();
        } catch (Throwable ignored) {
            return 240;
        }
    }

    private static boolean overFlatBar(int mx, int my) {
        if (flatW <= 0) return false;
        return mx >= flatX && mx <= flatX + flatW && my >= flatY && my <= flatY + flatH;
    }

    /** 标题屏点击：返回 ACT_*，没命中就 ACT_NONE。 */
    public static int hitTitleAction(double mx, double my) {
        for (int i = flatHitCount - 1; i >= 0; i--) {
            int[] r = flatHit[i];
            if (mx >= r[0] && mx <= r[0] + r[2] && my >= r[1] && my <= r[1] + r[3]) return r[4];
        }
        return ACT_NONE;
    }

    // ------------------------------------------------------------ 音量弹层

    private static void updateVolumePopup() {
        volumePopupX = volumeButtonX + VOLUME_BUTTON_W / 2 - VOLUME_POPUP_W / 2;
        volumePopupY = Math.max(4, volumeButtonY - VOLUME_POPUP_H - 6);
    }

    /** 返回 true 表示这次点击被音量按钮/滑块吃掉了。 */
    public static boolean volumeClick(double mx, double my) {
        if (!volumeVisible) return false;
        if (inside((int) mx, (int) my, volumeButtonX, volumeButtonY,
                VOLUME_BUTTON_W, VOLUME_BUTTON_H)) {
            volumeOpen = !volumeOpen;
            volumeDragging = false;
            if (volumeOpen) updateVolumePopup();
            return true;
        }
        if (!volumeOpen) return false;
        updateVolumePopup();
        if (inside((int) mx, (int) my, volumePopupX, volumePopupY,
                VOLUME_POPUP_W, VOLUME_POPUP_H)) {
            applyVolumeFromY(my);
            volumeDragging = true;
            return true;
        }
        // 点别处只收起，不抢这次点击
        volumeOpen = false;
        volumeDragging = false;
        return false;
    }

    public static boolean volumeDragging() {
        return volumeDragging;
    }

    public static void volumeDrag(double mx, double my) {
        if (volumeDragging) applyVolumeFromY(my);
    }

    public static void volumeDragEnd() {
        if (!volumeDragging) return;
        volumeDragging = false;
        try {
            CompanionClientConfig.SPEC.save();
        } catch (Throwable ignored) {
        }
    }

    private static void applyVolumeFromY(double my) {
        updateVolumePopup();
        int top = volumePopupY + 24;
        int bottom = volumePopupY + VOLUME_POPUP_H - 9;
        float k = (float) ((bottom - my) / (double) Math.max(1, bottom - top));
        int v = Math.round(Math.max(0f, Math.min(1f, k)) * 100f);
        CompanionClientConfig.MUSIC_VOLUME.set(v);
    }

    private static void drawVolumePopup(GuiGraphicsExtractor g, Font font, int accent) {
        updateVolumePopup();
        int x = volumePopupX;
        int y = volumePopupY;
        int w = VOLUME_POPUP_W;
        int h = VOLUME_POPUP_H;

        Paint.roundRect(g, x - 1, y + 2, w + 2, h + 2, 7, 0x30000000);
        Paint.roundRect(g, x, y, w, h, 6, Paint.withAlpha(Theme.surfaceSoft(), 242));
        Paint.stroke(g, x, y, w, h, 6, Paint.withAlpha(Theme.line(), 90));

        int vol = Math.max(0, Math.min(100, CompanionClientConfig.MUSIC_VOLUME.get()));
        String label = Integer.toString(vol);
        g.text(font, label, x + (w - font.width(label)) / 2, y + 6, inkA(255), false);

        int trackX = x + w / 2 - 1;
        int top = y + 24;
        int bottom = y + h - 9;
        g.fill(trackX, top, trackX + 3, bottom,
                Paint.withAlpha(Theme.pick(0x000000, 0xFFFFFF), 38));
        int knobY = bottom - Math.round((bottom - top) * vol / 100f);
        g.fill(trackX, knobY, trackX + 3, bottom, Paint.withAlpha(accent, 220));
        Paint.roundRect(g, trackX - 3, knobY - 3, 9, 6, 2, accent);

        // 小尖角指向下面的扬声器按钮
        g.fill(x + w / 2 - 2, y + h, x + w / 2 + 2, y + h + 2,
                Paint.withAlpha(Theme.surfaceSoft(), 242));
    }

    /** 小扬声器：方块 + 喇叭口 + 两道声弧；静音时划一道斜线。 */
    private static void volumeIcon(GuiGraphicsExtractor g, int x, int y, int size, int color, boolean muted) {
        int bx = x;
        int by = y + (size - 6) / 2;
        g.fill(bx, by, bx + 3, by + 6, color);
        g.fill(bx + 3, by - 2, bx + 6, by + 8, color);
        g.fill(bx + 6, by - 1, bx + 8, by + 7, color);
        // 声弧用 1px 小段拼，保持像素风
        g.fill(bx + 9, by - 1, bx + 10, by + 1, color);
        g.fill(bx + 10, by + 1, bx + 11, by + 5, color);
        g.fill(bx + 9, by + 5, bx + 10, by + 7, color);
        g.fill(bx + 11, by - 3, bx + 12, by, color);
        g.fill(bx + 12, by, bx + 13, by + 6, color);
        g.fill(bx + 11, by + 6, bx + 12, by + 9, color);
        if (muted) {
            for (int i = 0; i < 9; i++) {
                g.fill(bx + 2 + i, by - 2 + i, bx + 3 + i, by - 1 + i, color);
            }
        }
    }

    /** 点「展开」把大卡片请回来，重新计时。 */
    public static void reopenCard() {
        cardShownAt = System.currentTimeMillis();
        cardSlide = 0f;
    }

    // ------------------------------------------------------------ 图标（纯 fill）

    /** 尖朝右的实心三角，左边一条竖直底边。 */
    private static void triRight(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        int mid = (h - 1) / 2;
        for (int i = 0; i < h; i++) {
            float d = Math.abs(i - mid) / Math.max(0.5f, (float) mid);
            int ww = Math.round(w * (1f - d));
            if (ww > 0) g.fill(x, y + i, x + ww, y + i + 1, color);
        }
    }

    /** 尖朝左。 */
    private static void triLeft(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        int mid = (h - 1) / 2;
        for (int i = 0; i < h; i++) {
            float d = Math.abs(i - mid) / Math.max(0.5f, (float) mid);
            int ww = Math.round(w * (1f - d));
            if (ww > 0) g.fill(x + w - ww, y + i, x + w, y + i + 1, color);
        }
    }

    private static void playIcon(GuiGraphicsExtractor g, int x, int y, int size, int color) {
        triRight(g, x, y, size, size, color);
    }

    private static void pauseIcon(GuiGraphicsExtractor g, int x, int y, int size, int color) {
        int bw = Math.max(2, size / 3);
        g.fill(x, y, x + bw, y + size, color);
        g.fill(x + size - bw, y, x + size, y + size, color);
    }

    private static void prevIcon(GuiGraphicsExtractor g, int x, int y, int size, int color) {
        g.fill(x, y, x + 2, y + size, color);
        triLeft(g, x + 2, y, size - 2, size, color);
    }

    private static void nextIcon(GuiGraphicsExtractor g, int x, int y, int size, int color) {
        triRight(g, x, y, size - 2, size, color);
        g.fill(x + size - 2, y, x + size, y + size, color);
    }

    private static void folderIcon(GuiGraphicsExtractor g, int x, int y, int color) {
        g.fill(x, y + 1, x + 9, y + 3, color);
        g.fill(x, y + 3, x + 11, y + 9, color);
        g.fill(x + 1, y + 4, x + 10, y + 6, Paint.withAlpha(0x000000, 60));
    }

    private static void chip(GuiGraphicsExtractor g, Font font, int x, int y, int accent,
                             int mouseX, int mouseY, int alpha) {
        String text = "音乐文件夹";
        int w = font.width(text) + 12;
        boolean hover = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + 14;
        Paint.roundRect(g, x, y, w, 14, 4,
                Paint.withAlpha(accent, (int) ((hover ? 255 : 210) * (alpha / 255f))));
        g.text(font, text, x + 6, y + 3, Paint.withAlpha(0x08211A, alpha), false);
        addHit(x, y, w, 14, ACT_FOLDER);
    }

    /** 有封面就画成带“头像框”的方形封面，没有就退回黑胶唱片。 */
    private static void disc(GuiGraphicsExtractor g, int x, int y, int size, int accent,
                             boolean spin, MusicPlayer.Track track, int alpha) {
        Identifier cover = track == null ? null : MusicCovers.get(track);
        if (cover != null) {
            int a = Math.max(0, Math.min(255, alpha));
            int radius = Math.max(4, size / 4);
            // 底框 + 封面
            Paint.roundRect(g, x - 1, y - 1, size + 2, size + 2, radius, Paint.withAlpha(0x06100D, (int) (235 * a / 255f)));
            g.blit(cover, x + 1, y + 1, x + size - 1, y + size - 1, 0f, 1f, 0f, 1f);
            // 卡片淡出时 cover 也跟着暗下去
            if (a < 250) g.fill(x + 1, y + 1, x + size - 1, y + size - 1,
                    Paint.withAlpha(0x0B1214, 255 - a));
            // 头像框：外圈强调色 + 内圈浅描边 + 四角括号
            Paint.stroke(g, x, y, size, size, radius, Paint.withAlpha(accent, (int) (255 * a / 255f)));
            Paint.stroke(g, x + 1, y + 1, size - 2, size - 2, Math.max(3, radius - 1),
                    Paint.withAlpha(0xFFFFFF, (int) (72 * a / 255f)));
            int c = Math.max(3, size / 6);
            int bar = Math.max(1, size / 22);
            int fc = Paint.withAlpha(0xF4FFF9, (int) (230 * a / 255f));
            g.fill(x, y, x + c, y + bar, fc);
            g.fill(x, y, x + bar, y + c, fc);
            g.fill(x + size - c, y, x + size, y + bar, fc);
            g.fill(x + size - bar, y, x + size, y + c, fc);
            g.fill(x, y + size - bar, x + c, y + size, fc);
            g.fill(x, y + size - c, x + bar, y + size, fc);
            g.fill(x + size - c, y + size - bar, x + size, y + size, fc);
            g.fill(x + size - bar, y + size - c, x + size, y + size, fc);
            // 顶部的小宝石，像头像框的挂饰
            int gem = Math.max(2, size / 10);
            int gx = x + size / 2 - gem / 2;
            Paint.roundRect(g, gx, y - gem / 2 - 1, gem, gem, gem / 2,
                    Paint.withAlpha(accent, (int) (255 * a / 255f)));
            return;
        }
        int cx = x + size / 2;
        int cy = y + size / 2;
        int r = size / 2;
        g.fill(x, y, x + size, y + size, 0xFF101413);
        Paint.roundRect(g, x + 3, y + 3, size - 6, size - 6, r - 3, 0xFF1B2220);
        Paint.roundRect(g, cx - r / 3, cy - r / 3, (r / 3) * 2, (r / 3) * 2, r / 3,
                Paint.withAlpha(accent, 235));
        g.fill(cx - 1, cy - 1, cx + 1, cy + 1, 0xFF0B0F0E);
        if (spin) {
            g.fill(cx - 1, cy - r + 3, cx, cy - r + 6, 0xAAFFFFFF);
        }
    }

    private static String fit(Font font, String s, int max) {
        if (s == null) return "";
        if (max <= 0) return "";
        if (font.width(s) <= max) return s;
        String cut = s;
        while (cut.length() > 1 && font.width(cut + "…") > max) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut + "…";
    }

    /** HSV → RGB，饱和度和亮度固定，色相跟着走。 */
    private static int rainbow(float t) {
        float h = (t - (float) Math.floor(t)) * 6f;
        int i = (int) h;
        float f = h - i;
        float v = 1f;
        float s = 0.62f;
        float p = v * (1 - s);
        float q = v * (1 - s * f);
        float u = v * (1 - s * (1 - f));
        float r;
        float gg;
        float b;
        switch (i % 6) {
            case 0 -> {
                r = v;
                gg = u;
                b = p;
            }
            case 1 -> {
                r = q;
                gg = v;
                b = p;
            }
            case 2 -> {
                r = p;
                gg = v;
                b = u;
            }
            case 3 -> {
                r = p;
                gg = q;
                b = v;
            }
            case 4 -> {
                r = u;
                gg = p;
                b = v;
            }
            default -> {
                r = v;
                gg = p;
                b = q;
            }
        }
        return 0xFF000000
                | ((int) (r * 255) << 16)
                | ((int) (gg * 255) << 8)
                | (int) (b * 255);
    }
}
