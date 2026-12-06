package com.xiaolizi.companion;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.LogoRenderer;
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
                          int logoCenter, int logoY, int footerY) {
    }

    private static final Map<Screen, Layout> LAYOUTS = new WeakHashMap<>();
    private static final Map<AbstractWidget, Component> ORIGINAL_LABELS = new WeakHashMap<>();
    private static final Map<AbstractWidget, Integer> ORIGINAL_WIDTHS = new WeakHashMap<>();
    private static final Map<AbstractWidget, Integer> ORIGINAL_HEIGHTS = new WeakHashMap<>();
    private static boolean titleScreenActive;

    private RpgTitleLayout() {
    }

    public static void setTitleScreenActive(boolean active) {
        titleScreenActive = active;
    }

    public static boolean isTitleScreenActive() {
        return titleScreenActive;
    }

    public static void arrange(Screen screen) {
        titleScreenActive = true;
        List<AbstractWidget> single = new ArrayList<>();
        List<AbstractWidget> multi = new ArrayList<>();
        List<AbstractWidget> realms = new ArrayList<>();
        List<AbstractWidget> options = new ArrayList<>();
        List<AbstractWidget> quit = new ArrayList<>();
        List<AbstractWidget> icons = new ArrayList<>();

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
            }
        }

        if (single.isEmpty() || multi.isEmpty() || realms.isEmpty() || options.isEmpty() || quit.isEmpty()) {
            LAYOUTS.remove(screen);
            LOG.warn(
                    "[xl-title] 菜单按钮识别不完整：single={} multi={} realms={} options={} quit={} icons={}",
                    single.size(), multi.size(), realms.size(), options.size(), quit.size(), icons.size());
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
        // 三行按钮 + 上下留白
        int panelHeight = buttonHeight + 5 + row2Height + 5 + buttonHeight + 18;

        // Minecraft 标题 + 菜单卡作为一整块上下居中；两块一起向下移，
        // 保持 Logo 和卡片之间的间距不变。
        float logoScale = Math.min(1.0f, Math.max(0.45f, (screen.width - 16f) / 256f));
        int logoHeight = Math.round(51f * logoScale); // Logo 44 + Java Edition 14 的下沿
        int logoGap = 8;
        int totalHeight = logoHeight + logoGap + panelHeight;
        if (totalHeight > screen.height - 8) {
            logoScale = Math.max(0.45f, (screen.height - 8 - panelHeight - logoGap) / 51f);
            logoHeight = Math.round(51f * logoScale);
            totalHeight = logoHeight + logoGap + panelHeight;
        }
        int logoY = Math.max(2, (screen.height - totalHeight) / 2);
        int panelY = logoY + logoHeight + logoGap;
        int firstY = panelY + 8;
        int row2Y = firstY + rowStep;
        int row3Y = row2Y + row2Step;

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

        compactEnglishLabel(singleButton, "Single");
        compactEnglishLabel(multiButton, "Multi");
        compactEnglishLabel(realmsButton, "Realms");
        compactEnglishLabel(optionsButton, "Options");
        compactEnglishLabel(quitButton, "Quit");

        // 标题回到菜单卡正上方；横向不再额外右移。
        int halfLogo = Math.round(128f * logoScale);
        int logoCenter = x + groupWidth / 2;
        logoCenter = Math.max(halfLogo + 4, Math.min(screen.width - halfLogo - 4, logoCenter));
        int footerY = row3Y + buttonHeight + 1;
        Layout layout = new Layout(x - 8, panelY, groupWidth + 16, panelHeight,
                rowStep, logoCenter, logoY, footerY);
        LAYOUTS.put(screen, layout);
        moveLogo((TitleScreen) screen, logoCenter, logoY, logoScale);
        LOG.info(
                "[xl-title] RPG 排版完成：{}x{} 中按钮宽={} Realms宽={} 小按钮={}（{} 列）logo中心={} 缩放={}",
                screen.width, screen.height, mediumWidth, realmsWidth, icons.size(), iconCols, logoCenter, logoScale);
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

    /** Drawn in Render.Pre so the real buttons and icons remain above the glass panel. */
    public static void render(Screen screen, GuiGraphicsExtractor g, int mouseX, int mouseY) {
        TitleBackground.render(g, screen.width, screen.height);
        Layout layout = LAYOUTS.get(screen);
        if (layout == null) return;

        int accent = LauncherInfo.accentColor();
        int x = layout.x();
        int y = layout.y();
        int w = Math.min(layout.width(), screen.width - x - 12);
        int h = layout.panelHeight();
        if (w <= 0 || h <= 0) return;

        Paint.shadow(g, x, y, w, h, 12, 72);
        Paint.roundRect(g, x, y, w, h, 12, 0x38111718);
        Paint.roundRect(g, x + 1, y + 1, w - 2, h - 2, 11, 0x14FFFFFF);
        Paint.stroke(g, x, y, w, h, 12, 0x45D7E5D9);
    }

    /** The studio credit sits below the options/quit row. */
    public static void renderFooter(Screen screen, GuiGraphicsExtractor g) {
        Layout layout = LAYOUTS.get(screen);
        if (layout == null) return;
        Font font = net.minecraft.client.Minecraft.getInstance().font;
        String text = "MOJANG STUDIOS";
        g.text(font, text, layout.x() + 8, layout.footerY(), 0xFFD8D6C8, false);
    }
}
