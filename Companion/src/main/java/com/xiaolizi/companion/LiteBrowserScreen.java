package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * 轻量网页视图：不启动 Chromium，只抓 HTML 正文和标题，纯本地绘制。
 *
 * <p>给没有 Edge/Chrome 的环境、或不想为了看一段 Wiki 开一整个内核的版本用。
 * 不跑脚本、不播视频，但稳定、内存小。</p>
 */
public final class LiteBrowserScreen extends Screen implements ImeGate.TextInputOwner {

    private final Screen parent;
    private String url;
    private String address;
    private boolean editing;
    private boolean addressAll;
    private boolean loading;
    private long spaceKeyAt;
    private String title = "轻量网页视图";
    private String error = "";
    private String raw = "";
    private final List<String> lines = new ArrayList<>();
    private int scroll;
    private int maxScroll;
    private int pageX;
    private int pageY;
    private int pageW;
    private int pageH;
    private int[] addressRect = new int[4];
    private int[] openChromeRect = new int[4];

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8)).followRedirects(HttpClient.Redirect.NORMAL).build();

    public LiteBrowserScreen(Screen parent) {
        super(Component.literal("轻量网页视图"));
        this.parent = parent;
        this.url = "https://zh.minecraft.wiki/";
        this.address = url;
    }

    public static void open(Screen parent, String url) {
        LiteBrowserScreen screen = new LiteBrowserScreen(parent);
        if (url != null && !url.isBlank()) {
            screen.url = url;
            screen.address = url;
            screen.load(url);
        }
        Minecraft.getInstance().setScreenAndShow(screen);
    }

    @Override
    protected void init() {
        if (lines.isEmpty() && !loading) load(url);
    }

    private void load(String target) {
        loading = true;
        error = "";
        title = "正在读取…";
        String u = normalize(target);
        this.url = u;
        Thread t = new Thread(() -> {
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(u))
                        .timeout(Duration.ofSeconds(15))
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36")
                        .GET().build();
                HttpResponse<String> r = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (r.statusCode() / 100 != 2) throw new IOException("HTTP " + r.statusCode());
                String html = r.body();
                String pageTitle = between(html, "<title", "</title>");
                if (pageTitle != null) pageTitle = strip(pageTitle).trim();
                String text = toText(html);
                final String ft = pageTitle == null || pageTitle.isEmpty() ? u : pageTitle;
                Minecraft.getInstance().execute(() -> {
                    title = ft;
                    raw = text;
                    loading = false;
                    rewrap();
                    scroll = 0;
                });
            } catch (Throwable e) {
                Minecraft.getInstance().execute(() -> {
                    loading = false;
                    error = "读取失败：" + e.getMessage();
                });
            }
        }, "xl-lite-browser");
        t.setDaemon(true);
        t.start();
    }

    private void rewrap() {
        lines.clear();
        int width = Math.max(40, pageW - 28);
        Font font = this.font;
        for (String para : raw.split("\n")) {
            String p = para.trim();
            if (p.isEmpty()) {
                if (!lines.isEmpty() && !lines.get(lines.size() - 1).isEmpty()) lines.add("");
                continue;
            }
            StringBuilder line = new StringBuilder();
            for (int i = 0; i < p.length(); i++) {
                char c = p.charAt(i);
                String next = line.toString() + c;
                if (font.width(next) > width && line.length() > 0) {
                    lines.add(line.toString());
                    line.setLength(0);
                }
                line.append(c);
            }
            if (line.length() > 0) lines.add(line.toString());
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        int accent = LauncherInfo.accentColor();
        boolean light = Theme.light();
        g.fill(0, 0, width, height, light ? 0xF2F6F4 : 0xEE0A1013);
        pageX = 8;
        pageY = 46;
        pageW = Math.max(1, width - 16);
        pageH = Math.max(1, height - pageY - 8);
        if (lines.isEmpty() && !raw.isEmpty()) rewrap();

        Paint.roundRect(g, 6, 6, width - 12, 32, 8, light ? 0xF7FAF8 : 0xFF10181C);
        addressRect = new int[]{64, 10, width - 148, 24};
        Paint.roundRect(g, addressRect[0], addressRect[1], addressRect[2], addressRect[3], 6,
                light ? (editing ? 0xFFFFFF : 0xEDF3EF) : (editing ? 0xFF223035 : 0xFF1A2428));
        if (light) Paint.stroke(g, addressRect[0], addressRect[1], addressRect[2], addressRect[3], 6, Paint.withAlpha(Theme.line(), 30));
        String shown = editing ? address : (url == null ? "" : url);
        g.text(font, shown, addressRect[0] + 8, addressRect[1] + 7,
                light ? (editing ? Theme.ink() : Theme.inkMuted()) : (editing ? 0xFFEAF3EE : 0xFF8FA79E), false);
        if (editing) Paint.stroke(g, addressRect[0], addressRect[1], addressRect[2], addressRect[3], 6, accent);
        g.text(font, "←", 18, 16, light ? Theme.inkSoft() : 0xFFB9C9C3, false);
        openChromeRect = new int[]{width - 78, 10, 70, 24};
        Paint.roundRect(g, openChromeRect[0], 10, 70, 24, 6, light ? 0xE5EDE8 : 0xFF1B2629);
        g.text(font, "完整内核", openChromeRect[0] + 8, 16, light ? 0x147A52 : 0xFF7ED0A6, false);

        Paint.roundRect(g, pageX - 2, pageY - 2, pageW + 4, pageH + 4, 10, light ? 0xE2EAE6 : 0xFF0E161A);
        g.fill(pageX, pageY, pageX + pageW, pageY + pageH, light ? 0xFFFFFFFF : 0xFF12191C);
        int top = pageY + 10;
        g.text(font, title, pageX + 14, top, light ? Theme.ink() : 0xFFF0F7F3, false);
        g.fill(pageX + 14, top + 14, pageX + pageW - 14, top + 15, light ? 0x2217211D : 0x33FFFFFF);
        int textTop = top + 24;
        int textBottom = pageY + pageH - 8;
        int avail = Math.max(1, textBottom - textTop);
        maxScroll = Math.max(0, lines.size() * 12 - avail);
        scroll = Math.max(0, Math.min(scroll, maxScroll));
        if (error.isEmpty()) {
            g.enableScissor(pageX + 8, textTop, pageX + pageW - 8, textBottom);
            int y = textTop - scroll;
            for (String line : lines) {
                if (y + 12 >= textTop && y <= textBottom) {
                    g.text(font, line, pageX + 14, y, line.isEmpty() ? 0 : (light ? Theme.inkSoft() : 0xFFB9C9C3), false);
                }
                y += 12;
            }
            g.disableScissor();
        } else {
            g.text(font, error, pageX + 14, textTop, light ? 0x9C3A2A : 0xFFFF8A75, false);
            g.text(font, "按 B 回到完整浏览器，或检查网络后重试", pageX + 14, textTop + 16,
                    light ? Theme.inkMuted() : 0xFF8FA79E, false);
        }
        if (loading) {
            g.text(font, "读取中…", pageX + pageW - 70, pageY + pageH - 20,
                    light ? Paint.mix(accent & 0xFFFFFF, 0x000000, 0.3f) : accent, false);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        if (!Clicks.isLeft(event)) return super.mouseClicked(event, doubleClick);
        if (inside(addressRect, event.x(), event.y())) {
            editing = true;
            address = url;
            addressAll = true;
            return true;
        }
        if (inside(openChromeRect, event.x(), event.y())) {
            ChromeBrowserScreen.open(parent);
            return true;
        }
        if (event.x() >= pageX && event.x() <= pageX + pageW && event.y() >= pageY && event.y() <= pageY + pageH) {
            editing = false;
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean wantsTextInput() {
        return editing;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (editing) {
            if (event.codepoint() == 32 && System.currentTimeMillis() - spaceKeyAt < 150L) {
                spaceKeyAt = 0L;
                return true;
            }
            if (addressAll) {
                address = "";
                addressAll = false;
            }
            address += event.codepointAsString();
            return true;
        }
        return super.charTyped(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        boolean composing = ImeCandidates.isComposing(ImeFix.hwnd(Minecraft.getInstance().getWindow()));
        if (composing && (event.key() == 32 || event.key() == 257 || event.key() == 335)) return true;
        if (event.key() == 256) {
            if (editing) {
                editing = false;
                return true;
            }
            Minecraft.getInstance().setScreenAndShow(parent);
            return true;
        }
        if (editing) {
            if (event.key() == 32) {
                spaceKeyAt = System.currentTimeMillis();
                if (addressAll) { address = ""; addressAll = false; }
                address += " ";
                return true;
            }
            if (event.key() == 259) {
                addressAll = false;
                if (!address.isEmpty()) address = address.substring(0, address.length() - 1);
                return true;
            }
            if (event.key() == 257 || event.key() == 335) {
                editing = false;
                lines.clear();
                raw = "";
                load(address);
                return true;
            }
            if (event.key() == 86 && ((event.modifiers() & 2) != 0 || Clicks.ctrlHeld())) {
                if (addressAll) { address = ""; addressAll = false; }
                address += Minecraft.getInstance().keyboardHandler.getClipboard();
                return true;
            }
            return true;
        }
        if (event.key() == 264) scroll += 18;
        if (event.key() == 265) scroll -= 18;
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        scroll = Math.max(0, Math.min(maxScroll, scroll - (int) (scrollY * 30)));
        return true;
    }

    private static boolean inside(int[] r, double x, double y) {
        return r != null && x >= r[0] && x <= r[0] + r[2] && y >= r[1] && y <= r[1] + r[3];
    }

    private static String normalize(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) return "https://zh.minecraft.wiki/";
        if (s.startsWith("//")) s = "https:" + s;
        if (!s.matches("^[a-zA-Z][a-zA-Z0-9+.-]*://.*")) {
            if (s.matches("^[a-zA-Z0-9.-]+\\.[a-zA-Z0-9].*")) s = "https://" + s;
            else s = "https://www.bing.com/search?q=" + URLEncoder.encode(s, StandardCharsets.UTF_8);
        }
        return s;
    }

    private static String between(String html, String start, String end) {
        int a = html.indexOf(start);
        if (a < 0) return null;
        int b = html.indexOf('>', a);
        int c = html.indexOf(end, b < 0 ? a : b);
        if (b < 0 || c < 0) return null;
        return html.substring(b + 1, c);
    }

    private static String toText(String html) {
        String s = html.replaceAll("(?is)<script.*?</script>", " ")
                .replaceAll("(?is)<style.*?</style>", " ")
                .replaceAll("(?is)<!--.*?-->", " ");
        s = s.replaceAll("(?i)<br\\s*/?>", "\n")
                .replaceAll("(?i)</p>|</div>|</h[1-6]>|</li>|</tr>", "\n")
                .replaceAll("(?s)<[^>]+>", " ");
        s = s.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
                .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&apos;", "'");
        s = s.replaceAll("[\\t\\x0B\\f\\r ]+", " ");
        s = s.replaceAll("\\n\\s*\\n+", "\n\n");
        if (s.length() > 120000) s = s.substring(0, 120000);
        return s.trim();
    }

    private static String strip(String html) {
        return html.replaceAll("<[^>]+>", " ");
    }
}
