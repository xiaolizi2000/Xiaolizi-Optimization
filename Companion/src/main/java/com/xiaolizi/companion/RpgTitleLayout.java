package com.xiaolizi.companion;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.LogoRenderer;
import net.minecraft.client.gui.components.SplashRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

/** Reflows the original title-screen actions into a compact, three-row RPG menu. */
public final class RpgTitleLayout {

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("xiaolizi-title-layout");

    private record Layout(int x, int y, int width, int panelHeight, int rowStep,
                          int logoCenter, int logoY, float logoScale, int footerY) {
    }

    private static final Map<Screen, Layout> LAYOUTS = new WeakHashMap<>();
    private static final Map<Screen, Long> SIGNATURES = new WeakHashMap<>();
    private static final Map<Screen, Integer> REARRANGE_COUNT = new WeakHashMap<>();
    private static final Map<AbstractWidget, Component> ORIGINAL_LABELS = new WeakHashMap<>();
    private static final Map<AbstractWidget, Integer> ORIGINAL_WIDTHS = new WeakHashMap<>();
    private static final Map<AbstractWidget, Integer> ORIGINAL_HEIGHTS = new WeakHashMap<>();
    /** 第三方 proxy 按钮：我们把槽位写回它自己的 Elementa 约束，抵消它每帧的自动回位。 */
    private static final Map<Screen, List<AbstractWidget>> PROXY_WORKERS = new WeakHashMap<>();
    private static final Map<AbstractWidget, int[]> PROXY_SLOTS = new WeakHashMap<>();
    private static final Map<AbstractWidget, Boolean> PROXY_PINNED = new WeakHashMap<>();
    private static boolean pinChecked;
    private static boolean pinReady;
    private static Class<?> elementaComponent;
    private static java.lang.reflect.Constructor<?> pixelCtor;
    private static java.lang.reflect.Method setXMethod;
    private static java.lang.reflect.Method setYMethod;
    private static java.lang.reflect.Method setWidthMethod;
    private static java.lang.reflect.Method setHeightMethod;
    private static boolean pinFailureLogged;
    private static boolean titleScreenActive;

    private RpgTitleLayout() {
    }

    public static void setTitleScreenActive(boolean active) {
        titleScreenActive = active;
    }

    public static boolean isTitleScreenActive() {
        return titleScreenActive;
    }

    /**
     * 第三方模组（Essential 一类）会把原版按钮包成自己的 proxy 组件：绘制位置以它自己的
     * Elementa 约束为准，我们只改 Minecraft 按钮坐标会被它每帧拉回去。
     * 所以这里不再回避，而是照常接管排版，并把我们算出来的槽位写回它的 Elementa 约束，
     * 让「它画的位置」和「我们排的位置」变成同一个。
     */
    public static boolean shouldTakeOver(Screen screen) {
        if (!(screen instanceof TitleScreen)) return false;
        if (isProxied(screen)) {
            LOG.info("[xl-title] 主菜单被第三方托管（{}），尝试兼容它的按钮", screen.getClass().getSimpleName());
        }
        return true;
    }

    private static boolean isProxied(Screen screen) {
        try {
            for (Class<?> itf : screen.getClass().getInterfaces()) {
                if (itf.getName().toLowerCase(Locale.ROOT).contains("proxy")) return true;
            }
            for (var child : screen.children()) {
                if (child == null) continue;
                if (child.getClass().getName().toLowerCase(Locale.ROOT).contains("proxy")) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    public static void arrange(Screen screen) {
        titleScreenActive = true;
        List<AbstractWidget> single = new ArrayList<>();
        List<AbstractWidget> multi = new ArrayList<>();
        List<AbstractWidget> realms = new ArrayList<>();
        List<AbstractWidget> options = new ArrayList<>();
        List<AbstractWidget> quit = new ArrayList<>();
        List<AbstractWidget> icons = new ArrayList<>();
        List<AbstractWidget> extras = new ArrayList<>();
        List<AbstractWidget> proxies = new ArrayList<>();

        for (var child : screen.children()) {
            if (!(child instanceof AbstractWidget widget)) continue;
            Component originalLabel = ORIGINAL_LABELS.computeIfAbsent(widget, AbstractWidget::getMessage);
            ORIGINAL_WIDTHS.putIfAbsent(widget, widget.getWidth());
            ORIGINAL_HEIGHTS.putIfAbsent(widget, widget.getHeight());
            String label = originalLabel.getString();
            String key = label.toLowerCase(Locale.ROOT);
            if (containsAny(key, "singleplayer", "single player", "单人游戏")) {
                single.add(widget);
            } else if (containsAny(key, "multiplayer", "多人游戏")) {
                multi.add(widget);
            } else if (containsAny(key, "realms", "realm", "领域")) {
                realms.add(widget);
            } else if (containsAny(key, "options", "选项")) {
                options.add(widget);
            } else if (containsAny(key, "quit", "退出游戏")) {
                quit.add(widget);
            } else if (widget.getWidth() <= 24 && widget.getHeight() <= 24) {
                icons.add(widget);
            } else if (isProxyWidget(widget)) {
                // Essential 一类第三方菜单自己排右侧栏位，不能算进我们的面板高度，
                // 否则面板被它们的 6~9 个按钮撑爆，GUI 一放大就整块回退原版。
                proxies.add(widget);
            } else {
                extras.add(widget);
            }
        }

        if (single.isEmpty() || multi.isEmpty() || realms.isEmpty() || options.isEmpty() || quit.isEmpty()) {
            LAYOUTS.remove(screen);
            PROXY_WORKERS.remove(screen);
            titleScreenActive = false;
            LOG.warn(
                    "[xl-title] 菜单按钮识别不完整：single={} multi={} realms={} options={} quit={} icons={} extras={}",
                    single.size(), multi.size(), realms.size(), options.size(), quit.size(),
                    icons.size(), extras.size());
            return;
        }

        icons.sort(Comparator.comparingInt(AbstractWidget::getX));
        AbstractWidget singleButton = single.get(0);
        AbstractWidget multiButton = multi.get(0);
        AbstractWidget realmsButton = realms.get(0);
        AbstractWidget optionsButton = options.get(0);
        AbstractWidget quitButton = quit.get(0);

        int x = Math.max(6, Math.min(24, screen.width / 24));
        boolean narrow = screen.width < 560;
        // 右下角音乐卡固定占 200 宽；窗口太窄时不再给它让位，否则菜单先被挤出屏幕。
        int cardReserve = MusicPlayer.enabled() && screen.width >= 560 ? 214 : 0;
        int rightMargin = narrow ? 8 : 18;
        int groupWidthLimit = Math.max(120, screen.width - x - rightMargin - cardReserve);
        int buttonHeight = Math.min(20, Math.min(ORIGINAL_HEIGHTS.get(singleButton),
                Math.min(ORIGINAL_HEIGHTS.get(multiButton),
                        Math.min(ORIGINAL_HEIGHTS.get(optionsButton), ORIGINAL_HEIGHTS.get(quitButton)))));
        int columnGap = narrow ? 6 : 8;
        int maxMediumWidth = Math.max(56, (groupWidthLimit - columnGap) / 2);
        int mediumWidth = Math.min(ORIGINAL_WIDTHS.get(quitButton), maxMediumWidth);
        int groupWidth = mediumWidth * 2 + columnGap;
        int realmsWidth = mediumWidth;
        int iconGap = narrow ? 2 : 4;
        int iconSize = icons.isEmpty() ? 0
                : Math.min(20, Math.min(icons.get(0).getWidth(), icons.get(0).getHeight()));
        // 图标必须留在 Realms 右边、面板内部；先缩 gap / 尺寸，实在放不下才换行。
        int iconSpan = Math.max(20, groupWidth - realmsWidth - columnGap);
        while (iconSize > 10 && !icons.isEmpty()
                && icons.size() * iconSize + (icons.size() - 1) * iconGap > iconSpan) {
            iconSize--;
            if (iconSize <= 14) iconGap = 2;
        }
        int iconCols = icons.isEmpty() ? 1
                : Math.max(1, (iconSpan + iconGap) / Math.max(1, iconSize + iconGap));
        int iconRows = icons.isEmpty() ? 1 : (icons.size() + iconCols - 1) / iconCols;
        int iconBlockHeight = icons.isEmpty() ? buttonHeight
                : iconRows * iconSize + (iconRows - 1) * iconGap;
        int rowStep = buttonHeight + 5;
        int row2Height = Math.max(buttonHeight, iconBlockHeight);
        int row2Step = row2Height + 5;
        int extraStep = buttonHeight + 5;
        // 第三方按钮（Essential 右侧栏、ModMenu 等）留在原位置，不再塞进我们的面板，
        // 面板只包原版三行菜单，才能在高 GUI 缩放下保持垂直居中。
        int extraRows = 0;
        // 三行原版按钮 + 上下留白 + 别人家的按钮（每个一行）
        int panelHeight = buttonHeight + 5 + row2Height + 5 + buttonHeight
                + (extraRows == 0 ? 0 : 8 + extraRows * extraStep)
                + 18;

        // Minecraft 标题 + 菜单卡作为一整块上下居中；两块一起向下移，
        // 保持 Logo 和卡片之间的间距不变。
        float logoScale = Math.min(1.0f, Math.max(0.45f, (screen.width - 16f) / 256f));
        int logoHeight = Math.round(51f * logoScale); // Logo 44 + Java Edition 14 的下沿
        int logoGap = 8;
        int totalHeight = logoHeight + logoGap + panelHeight;
        if (30 + totalHeight > screen.height - 8) {
            logoScale = Math.max(0.45f, (screen.height - 8 - panelHeight - logoGap - 30) / 51f);
            logoHeight = Math.round(51f * logoScale);
            totalHeight = logoHeight + logoGap + panelHeight;
        }
        if (30 + totalHeight > screen.height - 8) {
            // 塞不下了（别人家按钮太多 / 窗口太矮）：整块交还原版布局，别画一半。
            LAYOUTS.remove(screen);
            PROXY_WORKERS.remove(screen);
            titleScreenActive = false;
            LOG.info("[xl-title] 面板放不下（外来按钮 {} 个），本次交还原版布局", extraRows);
            return;
        }
        // Minecraft 标题固定在原版高度；菜单面板单独做屏幕垂直居中。
        int logoY = 30;
        int panelY = Math.max(logoY + logoHeight + logoGap, (screen.height - panelHeight) / 2);
        int firstY = panelY + 8;
        int row2Y = firstY + rowStep;
        int row3Y = row2Y + row2Step;
        int extrasY = row3Y + buttonHeight + 8;

        position(singleButton, x, firstY, mediumWidth, buttonHeight);
        position(multiButton, x + mediumWidth + columnGap, firstY, mediumWidth, buttonHeight);
        position(realmsButton, x, row2Y, realmsWidth, buttonHeight);
        for (int i = 0; i < icons.size(); i++) {
            int col = i % iconCols;
            int row = i / iconCols;
            position(icons.get(i), x + realmsWidth + columnGap + col * (iconSize + iconGap),
                    row2Y + row * (iconSize + iconGap), iconSize, iconSize);
        }
        position(optionsButton, x, row3Y, mediumWidth, buttonHeight);
        position(quitButton, x + mediumWidth + columnGap, row3Y, mediumWidth, buttonHeight);
        PROXY_WORKERS.put(screen, proxies);

        compactEnglishLabel(singleButton, "Single");
        compactEnglishLabel(multiButton, "Multi");
        compactEnglishLabel(realmsButton, "Realms");
        compactEnglishLabel(optionsButton, "Options");
        compactEnglishLabel(quitButton, "Quit");

        // 标题回到菜单卡正上方；横向不再额外右移。
        int halfLogo = Math.round(128f * logoScale);
        int logoCenter = x + groupWidth / 2;
        logoCenter = Math.max(halfLogo + 4, Math.min(screen.width - halfLogo - 4, logoCenter));
        int footerY = (extraRows == 0 ? row3Y + buttonHeight
                : extrasY + (extraRows - 1) * extraStep + buttonHeight) + 1;
        Layout layout = new Layout(x - 8, panelY, groupWidth + 16, panelHeight,
                rowStep, logoCenter, logoY, logoScale, footerY);
        LAYOUTS.put(screen, layout);
        SIGNATURES.put(screen, signature(screen));
        moveLogo((TitleScreen) screen, logoCenter, logoY, logoScale);
        moveSplash((TitleScreen) screen);
        LOG.info(
                "[xl-title] RPG 排版完成：{}x{} 中按钮宽={} Realms宽={} 小按钮={}（{} 列）外来按钮={} logo中心={} 缩放={}",
                screen.width, screen.height, mediumWidth, realmsWidth, icons.size(), iconCols,
                extraRows, logoCenter, logoScale);
    }

    private static boolean containsAny(String text, String... fragments) {
        for (String fragment : fragments) {
            if (text.contains(fragment)) return true;
        }
        return false;
    }

    private static void position(AbstractWidget widget, int x, int y, int width, int height) {
        widget.setSize(width, height);
        widget.setPosition(x, y);
    }

    private static boolean isProxyWidget(AbstractWidget widget) {
        return widget.getClass().getName().toLowerCase(Locale.ROOT).contains("proxy");
    }

    /**
     * 把槽位写回代理按钮自己的 Elementa 约束。
     * Essential 的 proxy 按钮在 render 时会用 Elementa 组件算出的位置覆盖 Minecraft 坐标，
     * 只改 widget 位置会每帧被拉回去；改约束才是同一个源头。
     * 全程反射，没装 Essential 时整段不生效，不引入编译依赖。
     */
    private static synchronized void pinProxy(AbstractWidget widget, int x, int y, int width, int height) {
        if (PROXY_PINNED.containsKey(widget)) return;
        try {
            Object component = widget.getClass().getMethod("getEssentialComponent").invoke(widget);
            if (component == null) return;
            ClassLoader loader = component.getClass().getClassLoader();
            if (!pinChecked) {
                pinChecked = true;
                String base = "gg.essential.elementa.";
                pixelCtor = Class.forName(base + "constraints.PixelConstraint", false, loader)
                        .getConstructor(float.class, boolean.class, boolean.class);
                elementaComponent = Class.forName(base + "UIComponent", false, loader);
                setXMethod = elementaComponent.getMethod("setX", Class.forName(base + "constraints.XConstraint", false, loader));
                setYMethod = elementaComponent.getMethod("setY", Class.forName(base + "constraints.YConstraint", false, loader));
                setWidthMethod = elementaComponent.getMethod("setWidth", Class.forName(base + "constraints.WidthConstraint", false, loader));
                setHeightMethod = elementaComponent.getMethod("setHeight", Class.forName(base + "constraints.HeightConstraint", false, loader));
                pinReady = true;
                LOG.info("[xl-title] 已接上 Essential 的 Elementa 约束通道");
            }
            if (!pinReady) return;
            setXMethod.invoke(component, pixelCtor.newInstance((float) x, Boolean.FALSE, Boolean.FALSE));
            setYMethod.invoke(component, pixelCtor.newInstance((float) y, Boolean.FALSE, Boolean.FALSE));
            setWidthMethod.invoke(component, pixelCtor.newInstance((float) width, Boolean.FALSE, Boolean.FALSE));
            setHeightMethod.invoke(component, pixelCtor.newInstance((float) height, Boolean.FALSE, Boolean.FALSE));
            PROXY_PINNED.put(widget, Boolean.TRUE);
            LOG.info("[xl-title] 代理按钮「{}」已钉到 {},{},{}x{}",
                    widget.getMessage().getString(), x, y, width, height);
        } catch (Throwable t) {
            if (!pinFailureLogged) {
                pinFailureLogged = true;
                LOG.warn("[xl-title] 接管代理按钮位置失败，只能移动控件本身", t);
            }
        }
    }

    /** 组件可能比 Init 事件更晚挂上 Elementa 容器，这里逐帧补钉，成功后不再重复。 */
    private static void retryPins(Screen screen) {
        List<AbstractWidget> proxies = PROXY_WORKERS.get(screen);
        if (proxies == null || proxies.isEmpty()) return;
        for (AbstractWidget widget : proxies) {
            int[] slot = PROXY_SLOTS.get(widget);
            if (slot == null) continue;
            pinProxy(widget, slot[0], slot[1], slot[2], slot[3]);
        }
    }

    private static long signature(Screen screen) {
        long h = 17;
        for (var child : screen.children()) {
            h = h * 31 + (child == null ? 0 : System.identityHashCode(child));
        }
        return h;
    }

    /**
     * 有些模组在我们 Init 之后才往主菜单加按钮（Essential 的 InitMainMenuEvent 就是后到的）。
     * 组件列表变了就重排一次，最多三次，防止别人每帧加东西时来回抖。
     */
    public static void refreshIfNeeded(Screen screen) {
        if (!titleScreenActive) return;
        long now = signature(screen);
        Long prev = SIGNATURES.get(screen);
        if (prev != null && prev == now) return;
        SIGNATURES.put(screen, now);
        int count = REARRANGE_COUNT.getOrDefault(screen, 0);
        if (count >= 3) return;
        REARRANGE_COUNT.put(screen, count + 1);
        LOG.info("[xl-title] 主菜单组件有变动，重排第 {} 次", count + 1);
        arrange(screen);
    }

    private static void compactEnglishLabel(AbstractWidget widget, String compactText) {
        Component original = ORIGINAL_LABELS.getOrDefault(widget, widget.getMessage());
        String text = original.getString();
        if (!text.matches("[\\x00-\\x7F]+") || text.length() <= compactText.length()) return;
        widget.setTooltip(net.minecraft.client.gui.components.Tooltip.create(original));
        widget.setMessage(Component.literal(compactText));
    }

    private static void moveLogo(TitleScreen screen, int centerX, int y, float scale) {
        try {
            Field field = TitleScreen.class.getDeclaredField("logoRenderer");
            field.setAccessible(true);
            Object current = field.get(screen);
            if (!(current instanceof LogoRenderer original)) return;
            field.set(screen, new LogoRenderer(original.keepLogoThroughFade()) {
                @Override
                public void extractRenderState(GuiGraphicsExtractor graphics, int screenWidth, float alpha, int yOffset) {
                    var pose = graphics.pose();
                    pose.pushMatrix();
                    pose.translate(centerX, y);
                    pose.scale(scale, scale);
                    pose.translate(-screenWidth / 2f, -yOffset);
                    super.extractRenderState(graphics, screenWidth, alpha, yOffset);
                    pose.popMatrix();
                }
            });
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOG.warn("[xl-title] 无法移动原版 Minecraft 标题 Logo", e);
        }
    }

    /**
     * 原版 splash 跟随 LogoRenderer 的固定屏幕坐标。Logo 被挪到左侧后，
     * 把 splash 也套进同一套位移/缩放，否则它会停在屏幕正中间。
     */
    private static void moveSplash(TitleScreen screen) {
        try {
            Field field = TitleScreen.class.getDeclaredField("splash");
            field.setAccessible(true);
            Object current = field.get(screen);
            if (current instanceof SplashFollower || !(current instanceof SplashRenderer base)) return;
            field.set(screen, new SplashFollower(screen, base));
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOG.warn("[xl-title] 无法移动 splash 标语", e);
        }
    }

    private static final class SplashFollower extends SplashRenderer {
        private final Screen screen;
        private final SplashRenderer delegate;

        private SplashFollower(Screen screen, SplashRenderer delegate) {
            super(Component.empty());
            this.screen = screen;
            this.delegate = delegate;
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor graphics, int screenWidth, Font font, float alpha) {
            Layout layout = LAYOUTS.get(screen);
            if (layout == null) {
                delegate.extractRenderState(graphics, screenWidth, font, alpha);
                return;
            }
            var pose = graphics.pose();
            pose.pushMatrix();
            pose.translate(layout.logoCenter(), layout.logoY());
            pose.scale(layout.logoScale(), layout.logoScale());
            pose.translate(-screenWidth / 2f, -30f);
            delegate.extractRenderState(graphics, screenWidth, font, alpha);
            pose.popMatrix();
        }
    }

    /** Drawn in Render.Pre so the real buttons and icons remain above the glass panel. */
    public static void render(Screen screen, GuiGraphicsExtractor g, int mouseX, int mouseY) {
        // 交还原版布局时连背景一起收手，免得盖掉第三方主菜单自己的画面。
        if (!titleScreenActive) return;
        refreshIfNeeded(screen);
        retryPins(screen);
        TitleBackground.render(g, screen.width, screen.height);
        Layout layout = LAYOUTS.get(screen);
        if (layout == null) return;

        int accent = LauncherInfo.accentColor();
        int x = layout.x();
        int y = layout.y();
        int w = Math.min(layout.width(), screen.width - x - 12);
        int h = layout.panelHeight();
        if (w <= 0 || h <= 0) return;

        float m = Theme.morph();
        int shadow = Math.round(72 + (34 - 72) * m);
        Paint.shadow(g, x, y, w, h, 12, shadow);
        Paint.roundRect(g, x, y, w, h, 12,
                Paint.withAlpha(Paint.mix(0x111718, 0xF7FAF8, m), Math.round(0x38 + (0xE2 - 0x38) * m)));
        Paint.roundRect(g, x + 1, y + 1, w - 2, h - 2, 11,
                Paint.withAlpha(0xFFFFFF, Math.round(0x14 * (1f - m))));
        Paint.stroke(g, x, y, w, h, 12,
                Paint.withAlpha(Theme.line(), Math.round(0x45 + (0x55 - 0x45) * m)));
    }

    /** The studio credit sits below the options/quit row. */
    public static void renderFooter(Screen screen, GuiGraphicsExtractor g) {
        Layout layout = LAYOUTS.get(screen);
        if (layout == null) return;
        Font font = net.minecraft.client.Minecraft.getInstance().font;
        String text = "MOJANG STUDIOS";
        g.text(font, text, layout.x() + 8, layout.footerY(), Theme.inkSoft(), false);
    }
}
