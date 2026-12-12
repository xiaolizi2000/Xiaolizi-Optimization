package com.xiaolizi.companion;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * 内置浏览器：上面是标签与地址栏，下面是页面。
 *
 * <p>「指南」页是本地原生渲染，不走网络；其余标签用本机 Chromium 内核，
 * 通过 CdpBrowser 投帧，所以登录、视频、JS 都是真的。</p>
 */
public final class ChromeBrowserScreen extends Screen implements ImeGate.TextInputOwner {

    private static final int TAB_H = 26;
    private static final int TOOL_H = 30;
    private static final int PAGE_TOP = TAB_H + TOOL_H + 8;
    private static final int CLOSE_W = 12;
    private static final int TAB_W = 132;
    private static final String HOME_ALIAS = "xiaolizi://home";
    private static final String START_RESOURCE = "/assets/xiaolizicompanion/browser/start.html";
    private static final String START_WORDMARK_RESOURCE = "/assets/xiaolizicompanion/browser/start-wordmark.png";
    private static final String START_BG_RESOURCE = "/assets/xiaolizicompanion/browser/start-bg.jpg";
    private static final String FONT_SEVEN_RESOURCE = "/assets/xiaolizicompanion/browser/fonts/MinecraftSeven.woff2";
    private static final String FONT_UNIFONT_RESOURCE = "/assets/xiaolizicompanion/browser/fonts/Unifont.woff2";
    private static final String START_BUTTON_RESOURCE = "/assets/xiaolizicompanion/browser/start-button.png";
    private static final String START_BUTTON_ACTIVE_RESOURCE = "/assets/xiaolizicompanion/browser/start-button-active.png";

    private final Screen parent;
    private boolean guideActive = true;
    private CdpBrowser.Tab tab;
    private String address = "xiaolizi://guide";
    private String addressEdit = "";
    private boolean editingAddress;
    private boolean addressAll;
    private String debugUrl;
    private boolean editingSearch;
    private String search = "";
    private int guideScroll;
    private int guideMaxScroll;
    private String pendingUrl;
    private String notice = "";
    private long noticeAt;
    private boolean opened;
    private boolean initialised;
    private long spaceKeyAt;

    private Identifier textureId;
    private DynamicTexture texture;
    private static int textureSeq;

    private int pageX;
    private int pageY;
    private int pageW;
    private int pageH;
    private int drawX;
    private int drawY;
    private int drawW;
    private int drawH;

    private int[] guideTabRect = new int[4];
    private int[] plusRect = new int[4];
    private int[] backRect = new int[4];
    private int[] homeRect = new int[4];
    private int[] fwdRect = new int[4];
    private int[] reloadRect = new int[4];
    private int[] starRect = new int[4];
    private int[] addressRect = new int[4];
    private int[] guideBtnRect = new int[4];
    private final List<int[]> webTabRects = new ArrayList<>();
    private final List<int[]> webCloseRects = new ArrayList<>();

    public ChromeBrowserScreen(Screen parent) {
        super(Component.literal("内置浏览器"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        this.pageX = 8;
        this.pageY = PAGE_TOP;
        this.pageW = Math.max(1, this.width - 16);
        this.pageH = Math.max(1, this.height - PAGE_TOP - 8);
        if (initialised) return; // 窗口缩放会再次 init，不要把已经打开的页面打回起始页。
        initialised = true;
        this.opened = false;
        this.guideActive = true;
        this.tab = null;
        this.address = "xiaolizi://guide";
        this.addressEdit = address;
        if (debugUrl != null) {
            this.guideActive = false;
            this.address = prettyUrl(debugUrl);
            this.addressEdit = this.address;
            this.pendingUrl = debugUrl;
        }
    }

    public static void open(Screen parent) {
        openWeb(parent, startPageUrl());
    }

    /** 把 jar 里的简洁起始页释放到 config，用户输入统一走 Bing 搜索。 */
    private static String startPageUrl() {
        try {
            Path base = Minecraft.getInstance().gameDirectory.toPath()
                    .resolve("config").resolve("xiaolizi-browser");
            Files.createDirectories(base);
            Path html = base.resolve("start.html");
            try (InputStream in = ChromeBrowserScreen.class.getResourceAsStream(START_RESOURCE)) {
                if (in != null) Files.copy(in, html, StandardCopyOption.REPLACE_EXISTING);
            }
            Path wordmark = base.resolve("start-wordmark.png");
            try (InputStream in = ChromeBrowserScreen.class.getResourceAsStream(START_WORDMARK_RESOURCE)) {
                if (in != null) Files.copy(in, wordmark, StandardCopyOption.REPLACE_EXISTING);
            }
            Path bg = base.resolve("start-bg.jpg");
            try (InputStream in = ChromeBrowserScreen.class.getResourceAsStream(START_BG_RESOURCE)) {
                if (in != null) Files.copy(in, bg, StandardCopyOption.REPLACE_EXISTING);
            }
            Path fonts = base.resolve("fonts");
            Files.createDirectories(fonts);
            try (InputStream in = ChromeBrowserScreen.class.getResourceAsStream(FONT_SEVEN_RESOURCE)) {
                if (in != null) Files.copy(in, fonts.resolve("MinecraftSeven.woff2"), StandardCopyOption.REPLACE_EXISTING);
            }
            try (InputStream in = ChromeBrowserScreen.class.getResourceAsStream(FONT_UNIFONT_RESOURCE)) {
                if (in != null) Files.copy(in, fonts.resolve("Unifont.woff2"), StandardCopyOption.REPLACE_EXISTING);
            }
            Path button = base.resolve("start-button.png");
            try (InputStream in = ChromeBrowserScreen.class.getResourceAsStream(START_BUTTON_RESOURCE)) {
                if (in != null) Files.copy(in, button, StandardCopyOption.REPLACE_EXISTING);
            }
            Path buttonActive = base.resolve("start-button-active.png");
            try (InputStream in = ChromeBrowserScreen.class.getResourceAsStream(START_BUTTON_ACTIVE_RESOURCE)) {
                if (in != null) Files.copy(in, buttonActive, StandardCopyOption.REPLACE_EXISTING);
            }
            if (Files.exists(html)) return html.toUri().toString();
        } catch (Throwable ignored) {
        }
        return "https://cn.bing.com/";
    }

    private static boolean isStartPage(String url) {
        return url != null && url.startsWith("file:") && url.replace('\\', '/').endsWith("/start.html");
    }

    private static String prettyUrl(String url) {
        return isStartPage(url) ? HOME_ALIAS : url;
    }

    /** 直接带着网址开浏览器；指南仍是顶部的第一个标签，随时能切回去。 */
    public static void openWeb(Screen parent, String url) {
        // 进界面就开始拉 Chromium，等用户点 + / 输网址时通常已经热好了。
        CdpBrowser.startAsync();
        ChromeBrowserScreen screen = new ChromeBrowserScreen(parent);
        screen.debugUrl = url == null || url.isBlank() ? "https://www.bing.com/" : url;
        Minecraft.getInstance().setScreenAndShow(screen);
    }

    /** 开发自测入口：带地址直接开浏览器，只在 -Dxl.browser.test 下调用。 */
    public static void openDebug(String url) {
        ChromeBrowserScreen screen = new ChromeBrowserScreen(null);
        screen.debugUrl = url;
        Minecraft.getInstance().setScreenAndShow(screen);
        CdpBrowser.startAsync();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        if (!opened) {
            opened = true;
        }
        if (CdpBrowser.ready() && pendingUrl != null) {
            String url = pendingUrl;
            pendingUrl = null;
            CdpBrowser.openTab(url, t -> {
                if (t == null) {
                    notice("这个标签没打开，换个网址再试");
                } else {
                    tab = t;
                    guideActive = false;
                    CdpBrowser.activate(t);
                }
            });
        }
        if (!guideActive && tab != null) {
            if (!editingAddress) address = prettyUrl(tab.url() == null ? "" : tab.url());
            if (!glassReady()) return;
            NativeImage frame = tab.takeFrame();
            if (frame != null) {
                try {
                    if (texture == null) {
                        textureSeq++;
                        textureId = Identifier.fromNamespaceAndPath(XiaoliziCompanion.MODID, "browser_" + textureSeq);
                        texture = new DynamicTexture(textureId.toString(), CdpBrowser.VIEW_W, CdpBrowser.VIEW_H, false);
                        Minecraft.getInstance().getTextureManager().register(textureId, texture);
                    }
                    texture.setPixels(frame);
                    texture.upload();
                } catch (Throwable t) {
                    frame.close();
                }
            }
        }
    }

    private boolean glassReady() {
        return Minecraft.getInstance().getTextureManager() != null;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        int accent = LauncherInfo.accentColor();
        boolean light = Theme.light();
        g.fill(0, 0, this.width, this.height, light ? 0xF2F6F4 : 0xEE0A1013);
        layoutTabs(mouseX, mouseY, accent, g);

        // 页面区
        pageX = 8;
        pageY = PAGE_TOP;
        pageW = Math.max(1, this.width - 16);
        pageH = Math.max(1, this.height - PAGE_TOP - 8);
        Paint.roundRect(g, pageX - 2, pageY - 2, pageW + 4, pageH + 4, 10, light ? 0xE2EAE6 : 0xFF0E161A);
        if (guideActive) {
            guideMaxScroll = GuidePage.render(g, this.font, pageX, pageY, pageW, pageH,
                    guideScroll, accent, search, editingSearch, 255);
            guideScroll = Math.max(0, Math.min(guideScroll, guideMaxScroll));
        } else if (!CdpBrowser.ready()) {
            drawStatus(g, CdpBrowser.starting() ? "正在启动 Chromium 内核…" : (CdpBrowser.error().isEmpty()
                    ? "正在准备浏览器…" : CdpBrowser.error()), CdpBrowser.error());
        } else if (tab == null) {
            drawStatus(g, "输入网址，或点上面的 + 新建标签", "");
        } else {
            drawWeb(g, mouseX, mouseY);
        }

        if (!notice.isEmpty() && Util.getMillis() - noticeAt < 3000) {
            int w = font.width(notice) + 20;
            Paint.roundRect(g, (width - w) / 2, height - 34, w, 20, 8, light ? 0xF2F7F4 : 0xDD1A2428);
            if (light) Paint.stroke(g, (width - w) / 2, height - 34, w, 20, 8, Paint.withAlpha(Theme.line(), 30));
            g.text(font, notice, (width - w) / 2 + 10, height - 28,
                    light ? 0x8A5A00 : 0xFFFFCF78, false);
        }
    }

    private void drawWeb(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        float scale = Math.min(pageW / (float) CdpBrowser.VIEW_W, pageH / (float) CdpBrowser.VIEW_H);
        drawW = Math.round(CdpBrowser.VIEW_W * scale);
        drawH = Math.round(CdpBrowser.VIEW_H * scale);
        drawX = pageX + (pageW - drawW) / 2;
        drawY = pageY + (pageH - drawH) / 2;
        g.fill(drawX, drawY, drawX + drawW, drawY + drawH, 0xFF000000);
        if (texture != null && textureId != null) {
            g.blit(textureId, drawX, drawY, drawX + drawW, drawY + drawH, 0f, 1f, 0f, 1f);
        } else {
            g.text(font, "加载页面中…", drawX + 16, drawY + 16, 0xFF8FA79E, false);
        }
        // 加载中的细绿线
        if (texture == null) {
            int w = (int) (drawW * 0.35f);
            int off = (int) ((System.currentTimeMillis() / 6) % (drawW + w)) - w;
            g.fill(drawX + Math.max(0, off), drawY + drawH - 2,
                    drawX + Math.min(drawW, off + w), drawY + drawH, 0xFF64D39A);
        }
        if (mouseX >= pageX && mouseX <= pageX + pageW && mouseY >= pageY && mouseY <= pageY + pageH) {
            Paint.stroke(g, drawX, drawY, drawW, drawH, 2, 0x33FFFFFF);
        }
    }

    private void drawStatus(GuiGraphicsExtractor g, String line, String sub) {
        boolean light = Theme.light();
        int cx = pageX + pageW / 2;
        int cy = pageY + pageH / 2 - 10;
        int w1 = font.width(line);
        g.text(font, line, cx - w1 / 2, cy, light ? Theme.ink() : 0xFFDDE8E2, false);
        if (sub != null && !sub.isEmpty()) {
            g.text(font, sub, cx - font.width(sub) / 2, cy + 16, light ? 0x9C3A2A : 0xFFFF8A75, false);
            String hint = "配置里可填 browser.path，或直接改用轻量视图";
            g.text(font, hint, cx - font.width(hint) / 2, cy + 32, Theme.inkMuted(), false);
            String lite = "按 L 打开轻量网页视图";
            g.text(font, lite, cx - font.width(lite) / 2, cy + 48, light ? 0x1E6FA8 : 0xFF79C7FF, false);
        }
    }

    private void layoutTabs(int mouseX, int mouseY, int accent, GuiGraphicsExtractor g) {
        boolean light = Theme.light();
        g.fill(0, 0, width, TAB_H, light ? 0xF7FAF8 : 0xFF10181C);
        if (light) g.fill(0, TAB_H - 1, width, TAB_H, 0x2217211D);
        int x = 6;
        int y = 4;
        int h = TAB_H - 7;
        guideTabRect = new int[]{x, y, 74, h};
        drawTab(g, guideTabRect, "指南", guideActive, accent, mouseX, mouseY, false);
        x += 74 + 4;

        webTabRects.clear();
        webCloseRects.clear();
        List<CdpBrowser.Tab> tabs = CdpBrowser.tabs();
        for (CdpBrowser.Tab t : tabs) {
            if (x + TAB_W > width - 44) break;
            int[] r = new int[]{x, y, TAB_W, h};
            webTabRects.add(r);
            boolean active = !guideActive && t == tab;
            drawTab(g, r, shortTitle(t.title(), TAB_W - 22), active, accent, mouseX, mouseY, true);
            int[] c = new int[]{x + TAB_W - 16, y + 2, CLOSE_W, h - 4};
            webCloseRects.add(c);
            g.text(font, "×", c[0] + 3, c[1] + (c[3] - 8) / 2, Theme.inkMuted(), false);
            x += TAB_W + 4;
        }
        plusRect = new int[]{x, y, 24, h};
        Paint.roundRect(g, x, y, 24, h, 6, light ? 0xE6EFEA : 0xFF1A2529);
        if (light) Paint.stroke(g, x, y, 24, h, 6, Paint.withAlpha(Theme.line(), 24));
        g.text(font, "+", x + 8, y + 4, Theme.inkSoft(), false);

        // 第二行
        int ty = TAB_H + 3;
        int th = TOOL_H - 6;
        int bx = 6;
        homeRect = new int[]{bx, ty, 24, th};
        backRect = new int[]{bx + 26, ty, 24, th};
        fwdRect = new int[]{bx + 52, ty, 24, th};
        reloadRect = new int[]{bx + 78, ty, 24, th};
        drawTool(g, homeRect, "⌂", mouseX, mouseY, accent);
        drawTool(g, backRect, "←", mouseX, mouseY, accent);
        drawTool(g, fwdRect, "→", mouseX, mouseY, accent);
        drawTool(g, reloadRect, "⟳", mouseX, mouseY, accent);

        int addrX = bx + 108;
        int addrW = Math.max(60, width - addrX - 96);
        addressRect = new int[]{addrX, ty, addrW, th};
        Paint.roundRect(g, addrX, ty, addrW, th, 7,
                light ? (editingAddress ? 0xFFFFFF : 0xEDF3EF) : (editingAddress ? 0xFF223035 : 0xFF1A2428));
        if (light) Paint.stroke(g, addrX, ty, addrW, th, 7, Paint.withAlpha(Theme.line(), 28));
        if (editingAddress) Paint.stroke(g, addrX, ty, addrW, th, 7, accent);
        String shown = editingAddress ? addressEdit : address;
        if (shown == null || shown.isEmpty()) shown = "输入网址或关键词";
        g.text(font, trim(shown, addrW - 16), addrX + 8, ty + 4,
                light ? (editingAddress ? Theme.ink() : Theme.inkMuted())
                        : (editingAddress ? 0xFFEAF3EE : 0xFF8FA79E), false);
        if (editingAddress && (System.currentTimeMillis() / 500) % 2 == 0) {
            int cx = addrX + 8 + Math.min(addrW - 18, font.width(addressEdit));
            g.fill(cx, ty + 4, cx + 1, ty + th - 4, accent);
        }
        starRect = new int[]{addrX + addrW + 2, ty, 24, th};
        drawTool(g, starRect, "★", mouseX, mouseY, accent);
        guideBtnRect = new int[]{addrX + addrW + 28, ty, 50, th};
        Paint.roundRect(g, guideBtnRect[0], ty, 50, th, 7, light ? 0xE6EFEA : 0xFF1A2428);
        if (light) Paint.stroke(g, guideBtnRect[0], ty, 50, th, 7, Paint.withAlpha(Theme.line(), 24));
        g.text(font, "指南", guideBtnRect[0] + 11, ty + 4, light ? 0x147A52 : 0xFF7ED0A6, false);
    }

    private void drawTab(GuiGraphicsExtractor g, int[] r, String title, boolean active,
                         int accent, int mouseX, int mouseY, boolean close) {
        boolean light = Theme.light();
        boolean hover = inside(r, mouseX, mouseY);
        Paint.roundRect(g, r[0], r[1], r[2], r[3], 7,
                light ? (active ? 0xFFFFFF : (hover ? 0xF1F5F3 : 0xEAF0ED))
                        : (active ? 0xFF223035 : (hover ? 0xFF1E2A2E : 0xFF162125)));
        if (light) Paint.stroke(g, r[0], r[1], r[2], r[3], 7, Paint.withAlpha(Theme.line(), 18));
        if (active) Paint.roundRect(g, r[0] + 6, r[1] + r[3] - 2, r[2] - 12, 2, 1, accent);
        g.text(font, title, r[0] + 8, r[1] + (r[3] - 8) / 2,
                active ? Theme.ink() : Theme.inkSoft(), false);
    }

    private void drawTool(GuiGraphicsExtractor g, int[] r, String glyph, int mouseX, int mouseY, int accent) {
        boolean light = Theme.light();
        boolean hover = inside(r, mouseX, mouseY);
        Paint.roundRect(g, r[0], r[1], r[2], r[3], 6, light
                ? (hover ? 0xE1EBE6 : 0xEAF0ED) : (hover ? 0xFF223035 : 0xFF1A2428));
        if (light) Paint.stroke(g, r[0], r[1], r[2], r[3], 6, Paint.withAlpha(Theme.line(), 20));
        g.text(font, glyph, r[0] + (r[2] - font.width(glyph)) / 2, r[1] + 3,
                hover ? (light ? Paint.mix(accent & 0xFFFFFF, 0x000000, 0.3f) : accent)
                        : Theme.inkSoft(), false);
    }

    private String shortTitle(String title, int max) {
        return trim(title == null || title.isBlank() ? "新标签页" : title, max);
    }

    private String trim(String text, int maxWidth) {
        if (font.width(text) <= maxWidth) return text;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            if (font.width(out.toString() + text.charAt(i) + "…") > maxWidth) break;
            out.append(text.charAt(i));
        }
        return out + "…";
    }

    private boolean inside(int[] r, double x, double y) {
        return r != null && x >= r[0] && x <= r[0] + r[2] && y >= r[1] && y <= r[1] + r[3];
    }

    private void navigate() {
        String raw = addressEdit == null ? "" : addressEdit.trim();
        if (raw.isEmpty()) return;
        if (raw.equals("xiaolizi://guide")) {
            guideActive = true;
            editingAddress = false;
            address = "xiaolizi://guide";
            CdpBrowser.activate(null);
            return;
        }
        if (raw.equals(HOME_ALIAS) || raw.equals("xiaolizi://start")) raw = startPageUrl();
        String url = normalize(raw);
        editingAddress = false;
        address = prettyUrl(url);
        if (!CdpBrowser.ready()) {
            pendingUrl = url;
            guideActive = false;
            tab = null;
            CdpBrowser.activate(null);
            CdpBrowser.startAsync();
            notice(CdpBrowser.starting() ? "正在启动 Chromium，首次会慢一点" : "浏览器没有启动");
            return;
        }
        if (guideActive || tab == null) {
            CdpBrowser.openTab(url, t -> {
                if (t != null) {
                    tab = t;
                    guideActive = false;
                    CdpBrowser.activate(t);
                }
            });
        } else {
            tab.navigate(url);
        }
    }

    private static String normalize(String raw) {
        String s = raw;
        if (s.startsWith("//")) s = "https:" + s;
        if (!s.matches("^[a-zA-Z][a-zA-Z0-9+.-]*://.*")) {
            if (s.matches("^[a-zA-Z0-9.-]+\\.[a-zA-Z0-9].*")) s = "https://" + s;
            else s = "https://www.bing.com/search?q=" + java.net.URLEncoder.encode(s, java.nio.charset.StandardCharsets.UTF_8);
        }
        return s;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        double mx = event.x();
        double my = event.y();
        if (Clicks.isLeft(event)) {
            if (inside(guideTabRect, mx, my)) {
                switchGuide();
                return true;
            }
            List<CdpBrowser.Tab> tabs = CdpBrowser.tabs();
            for (int i = 0; i < webTabRects.size() && i < tabs.size(); i++) {
                if (inside(webCloseRects.get(i), mx, my)) {
                    CdpBrowser.Tab t = tabs.get(i);
                    CdpBrowser.closeTab(t);
                    if (t == tab) {
                        tab = null;
                        guideActive = true;
                        address = "xiaolizi://guide";
                    }
                    return true;
                }
                if (inside(webTabRects.get(i), mx, my)) {
                    tab = tabs.get(i);
                    guideActive = false;
                    CdpBrowser.activate(tab);
                    address = tab.url();
                    return true;
                }
            }
            if (inside(plusRect, mx, my)) {
                if (!CdpBrowser.ready()) {
                    CdpBrowser.startAsync();
                    notice("正在启动 Chromium，启动后再点 +");
                } else {
                    CdpBrowser.openTab("about:blank", t -> {
                        if (t != null) {
                            tab = t;
                            guideActive = false;
                            CdpBrowser.activate(t);
                            editingAddress = true;
                            addressEdit = "";
                        }
                    });
                }
                return true;
            }
            if (inside(homeRect, mx, my)) { goHome(); return true; }
            if (inside(backRect, mx, my)) { if (!guideActive && tab != null) tab.back(); return true; }
            if (inside(fwdRect, mx, my)) { if (!guideActive && tab != null) tab.forward(); return true; }
            if (inside(reloadRect, mx, my)) { if (!guideActive && tab != null) tab.reload(); return true; }
            if (inside(starRect, mx, my)) {
                if (!guideActive && tab != null) {
                    notice("已收藏：" + tab.title());
                    // 收藏落盘留给下一版的书签栏
                }
                return true;
            }
            if (inside(guideBtnRect, mx, my)) {
                switchGuide();
                return true;
            }
            if (inside(addressRect, mx, my)) {
                editingAddress = true;
                editingSearch = false;
                addressEdit = guideActive ? "" : (address == null ? "" : address);
                addressAll = true;
                return true;
            }
            if (mx >= pageX && mx <= pageX + pageW && my >= pageY && my <= pageY + pageH) {
                if (guideActive) {
                    if (my <= pageY + 38) {
                        editingSearch = true;
                        editingAddress = false;
                    }
                } else if (tab != null && CdpBrowser.ready()) {
                    editingAddress = false;
                    editingSearch = false;
                    double vx = (mx - drawX) / Math.max(1e-6, drawW / (double) CdpBrowser.VIEW_W);
                    double vy = (my - drawY) / Math.max(1e-6, drawH / (double) CdpBrowser.VIEW_H);
                    tab.click(vx, vy);
                    return true;
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    private void goHome() {
        editingAddress = false;
        editingSearch = false;
        address = HOME_ALIAS;
        addressEdit = HOME_ALIAS;
        navigate();
    }

    private void switchGuide() {
        guideActive = true;
        tab = null;
        CdpBrowser.activate(null);
        address = "xiaolizi://guide";
        editingAddress = false;
        editingSearch = false;
    }

    @Override
    public boolean wantsTextInput() {
        return editingAddress || editingSearch || (!guideActive && tab != null);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        String c = event.codepoint() == 0 ? "" : String.valueOf((char) event.codepoint());
        // 空格已经由 keyPressed 直接写入了，避免同一次按键被 charTyped 再加一遍。
        if (c.equals(" ") && consumeRecentSpace()) return true;
        if (editingAddress) {
            if (addressAll) {
                addressEdit = "";
                addressAll = false;
            }
            addressEdit += c;
            return true;
        }
        if (editingSearch) {
            search += c;
            guideScroll = 0;
            return true;
        }
        if (!guideActive && tab != null && !c.isEmpty()) {
            tab.insertText(c);
            return true;
        }
        return super.charTyped(event);
    }

    private boolean consumeRecentSpace() {
        if (System.currentTimeMillis() - spaceKeyAt < 150L) {
            spaceKeyAt = 0L;
            return true;
        }
        return false;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        boolean composing = ImeCandidates.isComposing(ImeFix.hwnd(Minecraft.getInstance().getWindow()));
        // 正在拼音选词时，空格/回车归输入法，别当成网页空格或地址栏跳转。
        if (composing && (key == 32 || key == 257 || key == 335)) return true;
        if (key == 76 && CdpBrowser.error() != null && !CdpBrowser.error().isEmpty()) {
            LiteBrowserScreen.open(parent, address);
            return true;
        }
        if (key == 256) {
            if (editingAddress || editingSearch) {
                editingAddress = false;
                editingSearch = false;
                return true;
            }
            onClose();
            return true;
        }
        if (key == 294) { // F5 刷新当前网页，和桌面浏览器一致
            if (!guideActive && tab != null) tab.reload();
            return true;
        }
        if (editingAddress) {
            if (key == 65 && (event.modifiers() & 2) != 0) {
                addressAll = true;
                return true;
            }
            if (key == 32) {
                spaceKeyAt = System.currentTimeMillis();
                if (addressAll) {
                    addressEdit = "";
                    addressAll = false;
                }
                addressEdit += " ";
                return true;
            }
            if (key == 259) {
                if (addressAll) {
                    addressEdit = "";
                    addressAll = false;
                    return true;
                }
                if (addressEdit.isEmpty()) return true;
                addressEdit = addressEdit.substring(0, addressEdit.length() - 1);
                return true;
            }
            if (key == 257 || key == 335) {
                navigate();
                return true;
            }
            if (key == 86) {
                // 有些环境下 Ctrl 修饰位取不到；只有剪贴板里确实像网址时才按 V 粘贴，避免吞掉普通字母。
                String clip = Minecraft.getInstance().keyboardHandler.getClipboard();
                String low = clip == null ? "" : clip.trim().toLowerCase(java.util.Locale.ROOT);
                if (low.startsWith("http") || low.startsWith("www.") || low.contains("://")) {
                    if (addressAll) { addressEdit = ""; addressAll = false; }
                    addressEdit += clip.trim();
                    return true;
                }
            }
            return true;
        }
        if (editingSearch) {
            if (key == 32) {
                spaceKeyAt = System.currentTimeMillis();
                search += " ";
                guideScroll = 0;
                return true;
            }
            if (key == 259 && !search.isEmpty()) {
                search = search.substring(0, search.length() - 1);
                return true;
            }
            if (key == 257 || key == 335) {
                editingSearch = false;
                return true;
            }
            return true;
        }
        if (guideActive) {
            if (key == 264) guideScroll += 18;
            if (key == 265) guideScroll -= 18;
            if (key == 266) guideScroll += Math.max(60, pageH - 60);
            if (key == 267) guideScroll -= Math.max(60, pageH - 60);
            return true;
        }
        if (tab != null) {
            switch (key) {
                case 32 -> {
                    spaceKeyAt = System.currentTimeMillis();
                    tab.key(32, " ", "Space", " ");
                }
                case 257, 335 -> tab.key(13, "Enter", "Enter", "\r");
                case 259 -> tab.key(8, "Backspace", "Backspace");
                case 261 -> tab.key(46, "Delete", "Delete");
                case 258 -> tab.key(9, "Tab", "Tab");
                case 262 -> tab.key(39, "ArrowRight", "ArrowRight");
                case 263 -> tab.key(37, "ArrowLeft", "ArrowLeft");
                case 264 -> tab.key(40, "ArrowDown", "ArrowDown");
                case 265 -> tab.key(38, "ArrowUp", "ArrowUp");
                case 268 -> tab.key(36, "Home", "Home");
                case 269 -> tab.key(35, "End", "End");
                case 266 -> tab.key(33, "PageUp", "PageUp");
                case 267 -> tab.key(34, "PageDown", "PageDown");
                default -> { }
            }
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (guideActive) {
            guideScroll = Math.max(0, Math.min(guideMaxScroll, guideScroll - (int) (scrollY * 28)));
            return true;
        }
        if (tab != null && mouseX >= pageX && mouseX <= pageX + pageW && mouseY >= pageY && mouseY <= pageY + pageH) {
            double vx = (mouseX - drawX) / Math.max(1e-6, drawW / (double) CdpBrowser.VIEW_W);
            double vy = (mouseY - drawY) / Math.max(1e-6, drawH / (double) CdpBrowser.VIEW_H);
            tab.wheel(vx, vy, scrollY * 90);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (!guideActive && tab != null && event.x() >= pageX && event.x() <= pageX + pageW
                && event.y() >= pageY && event.y() <= pageY + pageH) {
            double vx = (event.x() - drawX) / Math.max(1e-6, drawW / (double) CdpBrowser.VIEW_W);
            double vy = (event.y() - drawY) / Math.max(1e-6, drawH / (double) CdpBrowser.VIEW_H);
            tab.mouse("mouseMoved", vx, vy, "left", 0);
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (!guideActive && tab != null && event.x() >= pageX && event.x() <= pageX + pageW
                && event.y() >= pageY && event.y() <= pageY + pageH) {
            double vx = (event.x() - drawX) / Math.max(1e-6, drawW / (double) CdpBrowser.VIEW_W);
            double vy = (event.y() - drawY) / Math.max(1e-6, drawH / (double) CdpBrowser.VIEW_H);
            tab.mouse("mouseReleased", vx, vy, "left", 1);
            return true;
        }
        return super.mouseReleased(event);
    }

    private void notice(String text) {
        this.notice = text;
        this.noticeAt = Util.getMillis();
    }

    @Override
    public void onClose() {
        CdpBrowser.activate(null);
        if (textureId != null) {
            try {
                Minecraft.getInstance().getTextureManager().release(textureId);
            } catch (Throwable ignored) {
            }
            textureId = null;
            texture = null;
        }
        Minecraft.getInstance().setScreenAndShow(parent);
    }
}
