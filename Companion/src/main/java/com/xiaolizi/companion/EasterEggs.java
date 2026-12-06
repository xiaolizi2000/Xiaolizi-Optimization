package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

import java.util.Locale;

/**
 * 彩蛋：放到某些歌的时候屏幕上冒点东西。
 *
 * <p>目前埋的：</p>
 * <ul>
 *   <li>歌名带「殷正洋 / 东南苦行山 / 讲解石」→ 屏幕中间放大图 {@code 讲解石.jpg}；</li>
 *   <li>歌名带「Never Gonna Give You Up / Rick Astley / 永不放弃你 / 瑞克 / 瑞克阿斯泰利」→
 *       用浏览器打开那个经典视频，同时屏幕上一行歌词；</li>
 *   <li>顺手加的几个：生日快乐、好运来、孤勇者、晴天、Faded、See You Again。</li>
 * </ul>
 */
public final class EasterEggs {

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("xiaolizi-companion");

    /** 画到屏幕上的大图：走 GUI 精灵图集（{@code textures/gui/sprites/icon/jietanshi.png}）。 */
    private static final Identifier IMAGE_ID =
            Identifier.fromNamespaceAndPath(XiaoliziCompanion.MODID, "icon/jietanshi");
    private static final String IMAGE_RES = "textures/gui/sprites/icon/jietanshi.png";

    private static final String RICK_URL = "https://www.bilibili.com/video/BV1GJ411x7h7";

    private static boolean imageTried;
    private static boolean imageOk;
    private static int imageW = 256;
    private static int imageH = 256;

    private static volatile long lastRickAt;

    private enum Kind { NONE, IMAGE, TEXT, DIM }

    private static volatile Kind kind = Kind.NONE;
    private static volatile String text = "";
    private static volatile int textColor = 0xFFF2F7F4;
    private static volatile long startAt;
    private static volatile long durationMs = 6000L;

    private EasterEggs() {
    }

    /** 一首歌开始放的时候调（title 是歌名，fileName 是原始文件名，两个都查一遍）。 */
    public static void onTrack(String title, String fileName) {
        try {
            String raw = (title == null ? "" : title) + " " + (fileName == null ? "" : fileName);
            String key = raw.toLowerCase(Locale.ROOT).replaceAll("[\\s_\\-，・()（）\\[\\]]", "");
            if (key.isEmpty()) return;

            if (hit(key, "殷正洋", "东南苦行山", "讲解石")) {
                showImage(9000L);
                LOG.info("[xl-egg] 「" + title + "」→ 讲解石大图");
            } else if (hit(key, "nevergonnagiveyouup", "rickastley", "永不放弃你", "瑞克", "瑞克阿斯泰利")) {
                showText("Never gonna give you up", 0xFF6CD3F0, 6000L);
                rickroll();
                LOG.info("[xl-egg] 「" + title + "」→ 打开经典视频");
            } else if (hit(key, "生日快乐", "happybirthday")) {
                showText("生日快乐", 0xFFF2C24A, 7000L);
            } else if (hit(key, "好运来")) {
                showText("好运来，恭喜发财", 0xFFF2C24A, 6000L);
            } else if (hit(key, "孤勇者")) {
                showText("谁说站在光里的才算英雄", 0xFF8FD8C8, 7000L);
            } else if (hit(key, "晴天")) {
                showText("故事的小黄花，从出生那年就飘着", 0xFFA8CCF0, 7000L);
            } else if (hit(key, "faded")) {
                kind = Kind.DIM;
                startAt = System.currentTimeMillis();
                durationMs = 7000L;
                showText("Where are you now?", 0xFFE6E6E6, 7000L);
            } else if (hit(key, "seeyouagain")) {
                showText("It's been a long day without you, my friend", 0xFFEDE7DA, 6500L);
            }
        } catch (Throwable t) {
            LOG.warn("[xl-egg] 判定失败: " + t, t);
        }
    }

    private static boolean hit(String key, String... words) {
        for (String w : words) {
            if (key.contains(w.toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    private static void showText(String s, int color, long ms) {
        if (kind == Kind.DIM) return;   // Faded 那种压暗优先
        text = s;
        textColor = color;
        kind = Kind.TEXT;
        startAt = System.currentTimeMillis();
        durationMs = ms;
    }

    private static void showImage(long ms) {
        text = "";
        kind = Kind.IMAGE;
        startAt = System.currentTimeMillis();
        durationMs = ms;
    }

    /** 弹浏览器；同一段时间只开一次，免得循环播放时一直弹。 */
    private static void rickroll() {
        long now = System.currentTimeMillis();
        if (now - lastRickAt < 120_000L) return;
        lastRickAt = now;
        Thread t = new Thread(() -> {
            try {
                if (java.awt.Desktop.isDesktopSupported()
                        && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE)) {
                    java.awt.Desktop.getDesktop().browse(java.net.URI.create(RICK_URL));
                    LOG.info("[xl-egg] 浏览器已打开（Desktop.browse）");
                    return;
                }
            } catch (Throwable e) {
                LOG.warn("[xl-egg] Desktop.browse 不行：" + e);
            }
            try {
                new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", RICK_URL).start();
                LOG.info("[xl-egg] 浏览器已打开（rundll32 兜底）");
            } catch (Throwable e) {
                LOG.warn("[xl-egg] 开浏览器失败：" + e);
            }
        }, "xl-egg-browser");
        t.setDaemon(true);
        t.start();
    }

    /** 自检口用：手动触发某个彩蛋。 */
    public static void debugShowImage() {
        LOG.info("[xl-egg] 自检：手动放讲解石大图");
        showImage(600_000L);
    }

    public static void debugShowText() {
        showText("彩蛋自检，讲解石", 0xFFF2C24A, 600_000L);
    }

    // ------------------------------------------------------------ 画

    /** 画在屏幕上（游戏里和标题屏都调）。 */
    public static void render(GuiGraphicsExtractor g) {
        Kind k = kind;
        if (k == Kind.NONE) return;
        long el = System.currentTimeMillis() - startAt;
        if (el > durationMs) {
            kind = Kind.NONE;
            return;
        }
        float a = fade(el, durationMs);
        if (a <= 0.01f) return;
        try {
            if (k == Kind.IMAGE && ensureImage()) {
                drawImage(g, a);
            } else if (k == Kind.TEXT) {
                drawText(g, text, textColor, a);
            } else if (k == Kind.DIM) {
                int w = g.guiWidth();
                int h = g.guiHeight();
                g.fill(0, 0, w, h, Paint.withAlpha(0x000000, (int) (0x5A * a)));
                drawText(g, text, textColor, a);
            }
        } catch (Throwable t) {
            kind = Kind.NONE;
            LOG.warn("[xl-egg] 画彩蛋失败: " + t, t);
        }
    }

    /** 0.4 秒淡入，最后 0.8 秒淡出。 */
    private static float fade(long el, long dur) {
        float in = Math.min(1f, el / 400f);
        float out = Math.min(1f, (dur - el) / 800f);
        return Math.max(0f, Math.min(in, out));
    }

    private static void drawText(GuiGraphicsExtractor g, String s, int color, float a) {
        if (s == null || s.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        Font font = mc == null ? null : mc.font;
        if (font == null) return;
        int alpha = (int) (((color >>> 24) & 0xFF) * a);
        int c = (alpha << 24) | (color & 0xFFFFFF);
        int cx = g.guiWidth() / 2;
        int tw = font.width(s);
        int x = cx - tw / 2;
        int y = (int) (g.guiHeight() * 0.84);
        // 一条窄底牌 + 左侧竖光，跟 HUD 一个调子，别让字飘在方块上
        Paint.roundRect(g, x - 12, y - 7, tw + 24, 23, 7, Paint.withAlpha(0x0C1216, (int) (0xC8 * a)));
        g.fill(x - 12, y - 7, x - 10, y + 16, Paint.withAlpha(0x6CD3C0, (int) (190 * a)));
        g.text(font, s, x + 1, y + 1, Paint.withAlpha(0x000000, (int) (150 * a)), false);
        g.text(font, s, x, y, c, false);
    }

    private static void drawImage(GuiGraphicsExtractor g, float a) {
        int sw = g.guiWidth();
        int sh = g.guiHeight();
        int maxW = (int) (sw * 0.42);
        int maxH = (int) (sh * 0.40);
        float scale = Math.min(1f, Math.min((float) maxW / imageW, (float) maxH / imageH));
        int w = Math.max(16, Math.round(imageW * scale));
        int h = Math.max(16, Math.round(imageH * scale));
        int x = (sw - w) / 2;
        int y = (sh - h) / 2 - Math.round(sh * 0.04f);

        // 底板：深色玻璃 + 一圈薄光，和 HUD 一个调子
        Paint.roundRect(g, x - 8, y - 8, w + 16, h + 16, 12, Paint.withAlpha(0x0C1216, (int) (0xE0 * a)));
        Paint.roundRect(g, x - 8, y - 8, w + 16, 2, 0, Paint.withAlpha(0x6CD3C0, (int) (170 * a)));
        g.blitSprite(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, IMAGE_ID, x, y, w, h);
        // 图边一圈细线，白底照片贴在深色界面上不至于太生硬
        int edge = Paint.withAlpha(0x6CD3C0, (int) (110 * a));
        g.fill(x - 1, y - 1, x + w + 1, y, edge);
        g.fill(x - 1, y + h, x + w + 1, y + h + 1, edge);
        g.fill(x - 1, y - 1, x, y + h + 1, edge);
        g.fill(x + w, y - 1, x + w + 1, y + h + 1, edge);
        // 没有 shader 着色参数，就用一层同尺寸的黑纱做淡入淡出
        int veil = (int) (255 * (1f - a));
        if (veil > 2) g.fill(x, y, x + w, y + h, Paint.withAlpha(0x000000, veil));
    }

    private static boolean ensureImage() {
        if (imageTried) return imageOk;
        imageTried = true;
        try {
            Minecraft mc = Minecraft.getInstance();
            var opt = mc.getResourceManager().getResource(
                    Identifier.fromNamespaceAndPath(XiaoliziCompanion.MODID, IMAGE_RES));
            if (opt == null || opt.isEmpty()) {
                LOG.warn("[xl-egg] 找不到 " + IMAGE_RES);
                return false;
            }
            com.mojang.blaze3d.platform.NativeImage img;
            try (var in = opt.get().open()) {
                img = com.mojang.blaze3d.platform.NativeImage.read(in);
            }
            imageW = Math.max(1, img.getWidth());
            imageH = Math.max(1, img.getHeight());
            img.close();
            imageOk = true;
            LOG.info("[xl-egg] 讲解石图已加载 " + imageW + "x" + imageH);
        } catch (Throwable t) {
            LOG.warn("[xl-egg] 讲解石图加载失败: " + t, t);
        }
        return imageOk;
    }
}
