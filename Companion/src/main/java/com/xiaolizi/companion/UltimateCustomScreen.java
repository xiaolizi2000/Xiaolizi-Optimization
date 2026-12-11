package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;

/**
 * 终极自定义：把模组所有能调的项收进一页。
 *
 * <p>外观、HUD、纸娃娃、标题、歌词、音乐、性能、工具全部在这里循环修改；
 * 所有值仍然写回原来的两份配置（NeoForge TOML / properties），所以和普通设置页、
 * 模组配置界面实时同步。这里只负责“集中”和“多几个隐藏项”，不另存一份数据。</p>
 */
public final class UltimateCustomScreen extends GlassScreen {

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("xiaolizi-ultimate");

    /** 行高固定，项目多时靠滚动，避免把 60 行压成一条线。 */
    private static final int ROW_H = 22;

    private static final int[] GLASS_STEPS = {38, 50, 64, 75, 84, 100};
    private static final int[] RADIUS_STEPS = {0, 6, 10, 14, 18, 24};
    private static final int[] DIM_STEPS = {0, 24, 48, 72, 96};
    private static final int[] OFFSET_STEPS = {-48, -32, -16, 0, 16, 32, 48};
    private static final int[] TITLE_GLASS_STEPS = {38, 52, 64, 78, 90};
    private static final int[] LYRIC_X_STEPS = {20, 40, 60, 76, 88};
    private static final int[] LYRIC_Y_STEPS = {18, 30, 42, 54, 66, 78};
    private static final int[] MUSIC_VOLUME_STEPS = {20, 40, 55, 70, 85, 100};
    private static final int[] CARD_STEPS = {5, 8, 10, 12, 20, 0};
    private static final double[] CARD_ANIM_STEPS = {0.6, 0.9, 1.2, 1.6, 2.2, 3.0};
    private static final int[] CHAIN_LIMITS = {27, 54, 108, 200};
    private static final int[] PERF_TARGET_STEPS = {60, 90, 120, 144, 165};
    private static final int[] MIN_RENDER_STEPS = {2, 4, 6, 8, 12};
    private static final String[] TONES = {"cool", "forest", "violet", "warm"};

    private record Item(String label, Supplier<String> value, Runnable action, boolean header) {
    }

    private final List<Item> items = new ArrayList<>();
    private int settingCount;
    private int pressedRow = -1;
    private String notice;
    private long noticeAt;

    private void notice(String text) {
        notice = text;
        noticeAt = System.currentTimeMillis();
    }

    private String noticeText() {
        return notice != null && System.currentTimeMillis() - noticeAt < 2600 ? notice : "改完立即生效";
    }

    public UltimateCustomScreen() {
        this(null);
    }

    public UltimateCustomScreen(Screen parent) {
        super(Component.literal("终极自定义"), parent);
        buildItems();
    }

    private void buildItems() {
        section("外观");
        add("浅色模式", Theme::lightLabel, Theme::toggleLight);
        add("简洁模式", Theme::simpleLabel, Theme::toggleSimple);
        add("语言", I18n::langName, I18n::cycle);
        add("主题", Theme::label, Theme::cycle);
        add("界面风格", Theme::styleLabel, Theme::toggleStyle);
        add("强调色", CompanionConfig::accentLabel, UltimateCustomScreen::cycleAccent);
        add("面板底色", UltimateCustomScreen::toneLabel, UltimateCustomScreen::cycleTone);
        add("毛玻璃浓度", () -> Theme.glass() + "%", UltimateCustomScreen::cycleGlass);
        add("界面圆角", () -> radius() + " px", UltimateCustomScreen::cycleRadius);
        add("标题遮罩", UltimateCustomScreen::titleDimLabel, UltimateCustomScreen::cycleTitleDim);

        section("HUD");
        add("游戏内 HUD", () -> onOff(CompanionConfig.hudEnabled()),
                () -> CompanionConfig.setHud(!CompanionConfig.hudEnabled()));
        add("HUD 位置", () -> "right".equals(CompanionConfig.hudPos()) ? "右上" : "左上",
                () -> CompanionConfig.setHudPos("right".equals(CompanionConfig.hudPos()) ? "left" : "right"));
        add("HUD 横向偏移", () -> signed(CompanionConfig.hudOffsetX()),
                () -> CompanionConfig.setHudOffsetX(nextOffset(CompanionConfig.hudOffsetX())));
        add("HUD 纵向偏移", () -> signed(CompanionConfig.hudOffsetY()),
                () -> CompanionConfig.setHudOffsetY(nextOffset(CompanionConfig.hudOffsetY())));
        add("坐标与朝向", () -> onOff(CompanionConfig.hudCoords()),
                () -> CompanionConfig.setHudCoords(!CompanionConfig.hudCoords()));
        add("时钟", () -> onOff(CompanionConfig.hudClock()),
                () -> CompanionConfig.setHudClock(!CompanionConfig.hudClock()));
        add("小地图", () -> onOff(CompanionConfig.minimapEnabled()),
                () -> CompanionConfig.setMinimap(!CompanionConfig.minimapEnabled()));
        add("导航 HUD", () -> onOff(CompanionConfig.navHudEnabled()),
                () -> CompanionConfig.setNavHud(!CompanionConfig.navHudEnabled()));
        add("口渴 HUD", () -> onOff(CompanionConfig.thirstHudEnabled()),
                () -> CompanionConfig.setThirstHud(!CompanionConfig.thirstHudEnabled()));
        add("生存提示", () -> onOff(CompanionConfig.survivalAlerts()),
                () -> CompanionConfig.setSurvivalAlerts(!CompanionConfig.survivalAlerts()));
        add("按键显示", () -> onOff(CompanionConfig.keyBadgeEnabled()),
                () -> CompanionConfig.setKeyBadge(!CompanionConfig.keyBadgeEnabled()));
        add("主菜单徽章", () -> onOff(CompanionConfig.badgeEnabled()),
                () -> CompanionConfig.setBadge(!CompanionConfig.badgeEnabled()));

        section("纸娃娃");
        add("纸娃娃", () -> onOff(CompanionConfig.dollEnabled()),
                () -> CompanionConfig.setDollEnabled(!CompanionConfig.dollEnabled()));
        add("纸娃娃位置", () -> "right".equals(CompanionConfig.dollPos()) ? "右上" : "左上",
                () -> CompanionConfig.setDollPos("right".equals(CompanionConfig.dollPos()) ? "left" : "right"));
        add("纸娃娃大小", CompanionConfig::dollSizeLabel,
                () -> CompanionConfig.setDollSize((CompanionConfig.dollSize() + 1) % 3));
        add("纸娃娃横向偏移", () -> signed(CompanionConfig.dollOffsetX()),
                () -> CompanionConfig.setDollOffsetX(nextOffset(CompanionConfig.dollOffsetX())));
        add("纸娃娃纵向偏移", () -> signed(CompanionConfig.dollOffsetY()),
                () -> CompanionConfig.setDollOffsetY(nextOffset(CompanionConfig.dollOffsetY())));

        section("标题与歌词");
        add("标题背景", this::titleBackgroundText, this::pickTitleBackground);
        add("清除标题背景", () -> "清除", this::clearTitleBackground);
        add("标题毛玻璃按钮", () -> onOff(CompanionClientConfig.TITLE_GLASS_BUTTONS.get()),
                () -> {
                    CompanionClientConfig.TITLE_GLASS_BUTTONS.set(!CompanionClientConfig.TITLE_GLASS_BUTTONS.get());
                    saveTitle();
                });
        add("标题玻璃浓度", () -> CompanionClientConfig.TITLE_GLASS_OPACITY.get() + "%",
                () -> {
                    CompanionClientConfig.TITLE_GLASS_OPACITY.set(next(CompanionClientConfig.TITLE_GLASS_OPACITY.get(),
                            TITLE_GLASS_STEPS));
                    saveTitle();
                });
        add("标题歌词横向", () -> CompanionClientConfig.LYRIC_X.get() + "%",
                () -> setInt(CompanionClientConfig.LYRIC_X, next(CompanionClientConfig.LYRIC_X.get(), LYRIC_X_STEPS)));
        add("标题歌词纵向", () -> CompanionClientConfig.LYRIC_Y.get() + "%",
                () -> setInt(CompanionClientConfig.LYRIC_Y, next(CompanionClientConfig.LYRIC_Y.get(), LYRIC_Y_STEPS)));
        add("世界歌词高度", () -> CompanionClientConfig.HUD_LYRIC_Y.get() + "%",
                () -> setInt(CompanionClientConfig.HUD_LYRIC_Y,
                        next(CompanionClientConfig.HUD_LYRIC_Y.get(), LYRIC_Y_STEPS)));
        add("歌词大小", UltimateCustomScreen::lyricScaleText, UltimateCustomScreen::cycleLyricScale);

        section("音乐");
        add("音乐开关", () -> onOff(CompanionClientConfig.MUSIC.get()), this::toggleMusic);
        add("音量", () -> CompanionClientConfig.MUSIC_VOLUME.get() + "%",
                () -> {
                    setInt(CompanionClientConfig.MUSIC_VOLUME,
                            next(CompanionClientConfig.MUSIC_VOLUME.get(), MUSIC_VOLUME_STEPS));
                    MusicSync.push();
                });
        add("卡片收起", UltimateCustomScreen::cardSecondsText, UltimateCustomScreen::cycleCardSeconds);
        add("卡片动画", UltimateCustomScreen::cardAnimText, UltimateCustomScreen::cycleCardAnim);
        add("扁平播放条", () -> onOff(CompanionClientConfig.MUSIC_FLAT.get()), () -> {
            CompanionClientConfig.MUSIC_FLAT.set(!CompanionClientConfig.MUSIC_FLAT.get());
            saveMusic();
        });
        add("压低原版音乐", () -> onOff(CompanionClientConfig.MUSIC_DUCK.get()), () -> {
            CompanionClientConfig.MUSIC_DUCK.set(!CompanionClientConfig.MUSIC_DUCK.get());
            saveMusic();
        });
        add("播放模式", MusicPlayer::loopLabel, () -> MusicPlayer.setLoopMode(switch (MusicPlayer.loopMode()) {
            case "list" -> "single";
            case "single" -> "off";
            default -> "list";
        }));
        add("子文件夹音乐", () -> onOff(MusicPlayer.deepScan()), this::toggleDeepScan);
        add("隐藏式字幕", () -> onOff(modCaption()), () -> {
            CompanionClientConfig.MOD_CAPTION.set(!modCaption());
            saveMusic();
        });
        add("设置音乐文件夹", this::folderText, this::pickMusicFolder);
        add("文件资源管理器", () -> "打开", () -> {
            File dir = MusicPlayer.folder();
            if (dir != null) FileUtil.openInSystem(dir);
        });

        section("性能与工具");
        add("渲染范围", RenderRange::label, RenderRange::cycle);
        add("自适应降载", () -> onOff(CompanionConfig.perfAuto()),
                () -> {
                    boolean next = !CompanionConfig.perfAuto();
                    CompanionConfig.setPerfAuto(next);
                    if (!next) PerfGovernor.restoreNow(Minecraft.getInstance());
                });
        add("极限降载", () -> onOff(Extreme.enabled()), () -> {
            Extreme.toggle();
            if (!Extreme.enabled()) Extreme.tick(Minecraft.getInstance());
        });
        add("超高速", () -> onOff(SuperExtreme.enabled()), SuperExtreme::toggle);
        add("目标帧率", () -> CompanionConfig.perfTarget() + " FPS",
                () -> CompanionConfig.setPerfTarget(next(CompanionConfig.perfTarget(), PERF_TARGET_STEPS)));
        add("最低视距", () -> CompanionConfig.perfMinRender() + " 区块",
                () -> CompanionConfig.setPerfMinRender(next(CompanionConfig.perfMinRender(), MIN_RENDER_STEPS)));
        add("连锁挖掘", () -> onOff(CompanionConfig.chainEnabled()),
                () -> CompanionConfig.setChainEnabled(!CompanionConfig.chainEnabled()));
        add("连锁上限", () -> CompanionConfig.chainLimit() + " 块",
                () -> CompanionConfig.setChainLimit(nextChainLimit(CompanionConfig.chainLimit())));
        add("连锁不耗耐久", () -> onOff(CompanionConfig.chainFreeDurability()),
                () -> CompanionConfig.setChainFreeDurability(!CompanionConfig.chainFreeDurability()));
        add("联机，陶瓦", () -> "F8 打开", () -> Minecraft.getInstance().setScreenAndShow(new LanScreen(this)));
        add("致谢名单", () -> "面板里打开", () -> Credits.open(this));
        add("在线音乐", () -> "网易云 ›", () -> Minecraft.getInstance().setScreenAndShow(new OnlineMusicScreen(this)));
    }

    private void section(String title) {
        items.add(new Item(title, () -> "", null, true));
    }

    private void add(String label, Supplier<String> value, Runnable action) {
        items.add(new Item(label, value, action, false));
        settingCount++;
    }

    @Override
    protected int minRowH() {
        return ROW_H;
    }

    @Override
    protected int rowH(int count) {
        return ROW_H;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        drawFrame(g);
        float t = anim();
        int f = fade();
        int w = contentW();
        clampScroll(items.size());
        drawHeader(g, "终极自定义", "所有模块 · 外观 / HUD / 纸娃娃 / 标题 / 音乐 / 工具",
                settingCount + " 项可调");

        beginListClip(g);
        for (int i = 0; i < items.size(); i++) {
            int ry = rowTop(i, items.size());
            if (!rowVisible(ry, items.size())) continue;
            Item item = items.get(i);
            int ty = ry + Math.max(0, (ROW_H - 2 - 9) / 2);
            if (item.header()) {
                g.text(font, item.label().toUpperCase(Locale.ROOT), contentX() + 8, ty,
                        Paint.withAlpha(accent(), f), false);
                int lineX = contentX() + 12 + font.width(item.label().toUpperCase(Locale.ROOT));
                if (lineX < contentX() + w - 12) {
                    Paint.roundRect(g, lineX, ry + ROW_H / 2, contentX() + w - 12 - lineX, 1, 0,
                            Paint.withAlpha(accent(), (int) (38 * t)));
                }
                continue;
            }
            boolean hover = mouseX >= contentX() && mouseX <= contentX() + w
                    && mouseY >= ry && mouseY <= ry + ROW_H - 2;
            Glass.row(g, contentX(), ry, w, ROW_H - 2, accent(), hover, t);
            g.text(font, item.label(), contentX() + 12, ty,
                    Paint.withAlpha(Theme.ink(), f), false);
            String value = fit(item.value().get(), Math.max(40, w / 2));
            int rightEdge = contentX() + w - 12;
            g.text(font, value, rightEdge - font.width(value), ty,
                    Paint.withAlpha(Theme.pick(accent() & 0xFFFFFF,
                            Paint.mix(accent() & 0xFFFFFF, 0x000000, 0.38f)), f), false);
        }
        endListClip(g);
        drawScrollbar(g, items.size());
        drawFooter(g, "单击切换 · 滚轮翻页 · Esc 返回", noticeText());
    }

    private int hitRow(double mx, double my) {
        if (mx < contentX() || mx > contentX() + contentW()
                || my < listTop() || my >= listBottom()) return -1;
        for (int i = 0; i < items.size(); i++) {
            int ry = rowTop(i, items.size());
            if (my >= ry && my <= ry + ROW_H - 2 && ry + ROW_H - 2 >= listTop()
                    && ry <= listBottom()) return i;
        }
        return -1;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        int hit = Clicks.isLeft(event) ? hitRow(event.x(), event.y()) : -1;
        pressedRow = hit;
        if (hit >= 0) return true;
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        int row = pressedRow;
        pressedRow = -1;
        if (row >= 0) {
            int hit = Clicks.isLeft(event) ? hitRow(event.x(), event.y()) : -1;
            if (hit == row) {
                Item item = items.get(row);
                if (item.action() != null) item.action().run();
            }
            return true;
        }
        return super.mouseReleased(event);
    }

    // ------------------------------------------------------------ 外观

    private static void cycleAccent() {
        try {
            // 强调色走 properties 的覆盖值；把主题切回“跟随启动器”才会真正显示它
            CompanionClientConfig.THEME.set("launcher");
            CompanionClientConfig.SPEC.save();
        } catch (Throwable ignored) {
        }
        CompanionConfig.cycleAccent();
    }

    private static String toneLabel() {
        return switch (toneKey()) {
            case "forest" -> "森林";
            case "violet" -> "莓果紫";
            case "warm" -> "暖沙";
            default -> "冷灰";
        };
    }

    private static String toneKey() {
        try {
            String t = CompanionClientConfig.TONE.get();
            if (t != null && !t.isBlank()) {
                String lower = t.toLowerCase(Locale.ROOT);
                for (String tone : TONES) {
                    if (tone.equals(lower)) return lower;
                }
            }
        } catch (Throwable ignored) {
        }
        return "cool";
    }

    private static void cycleTone() {
        String next = nextString(toneKey(), TONES);
        try {
            CompanionClientConfig.TONE.set(next);
            CompanionClientConfig.SPEC.save();
        } catch (Throwable ignored) {
        }
    }

    private static void cycleGlass() {
        try {
            CompanionClientConfig.GLASS.set(next(Theme.glass(), GLASS_STEPS));
            CompanionClientConfig.SPEC.save();
        } catch (Throwable ignored) {
        }
    }

    protected int radius() {
        try {
            return CompanionClientConfig.UI_RADIUS.get();
        } catch (Throwable ignored) {
            return RADIUS;
        }
    }

    private static void cycleRadius() {
        try {
            CompanionClientConfig.UI_RADIUS.set(next(CompanionClientConfig.UI_RADIUS.get(), RADIUS_STEPS));
            CompanionClientConfig.SPEC.save();
        } catch (Throwable ignored) {
        }
    }

    private static String titleDimLabel() {
        try {
            int dim = CompanionClientConfig.TITLE_DIM.get();
            return dim <= 0 ? "不压暗" : dim + " / 120";
        } catch (Throwable ignored) {
            return "48 / 120";
        }
    }

    private static void cycleTitleDim() {
        try {
            CompanionClientConfig.TITLE_DIM.set(next(CompanionClientConfig.TITLE_DIM.get(), DIM_STEPS));
            CompanionClientConfig.SPEC.save();
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------ 标题

    private String titleBackgroundText() {
        String path = CompanionClientConfig.TITLE_BACKGROUND.get();
        if (path.isBlank()) return "选择图片或 MP4";
        String name = new File(path).getName();
        return fit(name, Math.max(50, contentW() / 2));
    }

    private void pickTitleBackground() {
        notice("正在打开选择框…");
        TitleBackgroundPicker.open(file -> {
            if (file == null) {
                String err = TitleBackgroundPicker.lastError();
                notice(err == null ? "已取消选择背景" : err);
                return;
            }
            String name = file.getName();
            int dot = name.lastIndexOf('.');
            String extension = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
            if (!Set.of("png", "jpg", "jpeg", "bmp", "mp4").contains(extension)) {
                LOG.warn("[xl-title] 不支持的标题背景文件：{}", file.getAbsolutePath());
                notice("仅支持 PNG / JPG / BMP / MP4");
                return;
            }
            CompanionClientConfig.TITLE_BACKGROUND.set(file.getAbsolutePath());
            saveTitle();
            TitleBackground.deactivate();
            notice("标题背景已更新");
        });
    }

    private void clearTitleBackground() {
        CompanionClientConfig.TITLE_BACKGROUND.set("");
        saveTitle();
        TitleBackground.deactivate();
    }

    private static void saveTitle() {
        try {
            CompanionClientConfig.SPEC.save();
        } catch (RuntimeException e) {
            LOG.warn("[xl-title] 保存标题界面设置失败", e);
        }
    }

    private static String lyricScaleText() {
        double s = CompanionClientConfig.LYRIC_SCALE.get();
        if (s < 1.3) return "小 1.15×";
        if (s < 1.6) return "中 1.45×";
        return "大 1.75×";
    }

    private static void cycleLyricScale() {
        double cur = CompanionClientConfig.LYRIC_SCALE.get();
        double next = cur < 1.3 ? 1.45 : cur < 1.6 ? 1.75 : 1.15;
        try {
            CompanionClientConfig.LYRIC_SCALE.set(next);
            CompanionClientConfig.SPEC.save();
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------ 音乐

    private void toggleMusic() {
        boolean next = !CompanionClientConfig.MUSIC.get();
        try {
            CompanionClientConfig.MUSIC.set(next);
            CompanionClientConfig.SPEC.save();
        } catch (Throwable ignored) {
        }
        MusicPlayer.reload();
        MusicHud.reopenCard();
    }

    private void toggleDeepScan() {
        boolean wasPlaying = MusicPlayer.playing();
        try {
            CompanionClientConfig.MUSIC_DEEP.set(!MusicPlayer.deepScan());
            CompanionClientConfig.SPEC.save();
        } catch (Throwable ignored) {
        }
        MusicPlayer.reload();
        if (wasPlaying && MusicPlayer.count() > 0) MusicPlayer.playAt(0);
        MusicHud.reopenCard();
    }

    private static int cardSeconds() {
        try {
            return Math.max(0, Math.min(120, CompanionClientConfig.MUSIC_CARD_SECONDS.get()));
        } catch (Throwable ignored) {
            return 6;
        }
    }

    private static String cardSecondsText() {
        int s = cardSeconds();
        return s <= 0 ? "不收起" : s + " 秒";
    }

    private static void cycleCardSeconds() {
        try {
            CompanionClientConfig.MUSIC_CARD_SECONDS.set(next(cardSeconds(), CARD_STEPS));
            CompanionClientConfig.SPEC.save();
        } catch (Throwable ignored) {
        }
        MusicHud.reopenCard();
        MusicSync.push();
    }

    private static String cardAnimText() {
        return String.format(Locale.ROOT, "%.1f 秒", MusicHud.cardAnimSeconds());
    }

    private static void cycleCardAnim() {
        double cur = MusicHud.cardAnimSeconds();
        double next = CARD_ANIM_STEPS[0];
        for (int i = 0; i < CARD_ANIM_STEPS.length; i++) {
            if (Math.abs(CARD_ANIM_STEPS[i] - cur) < 0.05) {
                next = CARD_ANIM_STEPS[(i + 1) % CARD_ANIM_STEPS.length];
                break;
            }
        }
        try {
            CompanionClientConfig.MUSIC_CARD_ANIM.set(next);
            CompanionClientConfig.SPEC.save();
        } catch (Throwable ignored) {
        }
        MusicHud.reopenCard();
        MusicSync.push();
    }

    private static void saveMusic() {
        try {
            CompanionClientConfig.SPEC.save();
        } catch (Throwable ignored) {
        }
        MusicSync.push();
    }

    private String folderText() {
        File dir = MusicPlayer.folder();
        if (dir == null) return "未设置";
        return fit(dir.getPath(), Math.max(40, contentW() / 2));
    }

    private void pickMusicFolder() {
        notice("正在打开选择框…");
        MusicPicker.openFolder(f -> {
            if (f == null) {
                String err = MusicPicker.lastError();
                notice(err == null ? "已取消选择文件夹" : err);
                return;
            }
            if (MusicPlayer.setFolder(f)) {
                if (MusicPlayer.count() > 0) MusicPlayer.playAt(0);
                MusicHud.reopenCard();
                notice("音乐目录已更新");
            } else {
                notice("这个文件夹不能用");
            }
        });
    }

    private static boolean modCaption() {
        try {
            return CompanionClientConfig.MOD_CAPTION.get();
        } catch (Throwable ignored) {
            return true;
        }
    }

    // ------------------------------------------------------------ 小工具

    private static String onOff(boolean on) {
        return on ? "开" : "关";
    }

    private static String signed(int value) {
        return value > 0 ? "+" + value : Integer.toString(value);
    }

    private static int nextOffset(int current) {
        return next(current, OFFSET_STEPS);
    }

    private static int next(int current, int[] steps) {
        for (int i = 0; i < steps.length; i++) {
            if (steps[i] == current) return steps[(i + 1) % steps.length];
        }
        // 不在档位里就找最近的下一档
        for (int step : steps) {
            if (step > current) return step;
        }
        return steps[0];
    }

    private static String nextString(String current, String[] values) {
        for (int i = 0; i < values.length; i++) {
            if (values[i].equalsIgnoreCase(current)) return values[(i + 1) % values.length];
        }
        return values[0];
    }

    private static int nextChainLimit(int current) {
        for (int i = 0; i < CHAIN_LIMITS.length; i++) {
            if (current <= CHAIN_LIMITS[i]) return CHAIN_LIMITS[(i + 1) % CHAIN_LIMITS.length];
        }
        return CHAIN_LIMITS[0];
    }

    private static void setInt(net.neoforged.neoforge.common.ModConfigSpec.IntValue value, int next) {
        try {
            value.set(next);
            CompanionClientConfig.SPEC.save();
        } catch (Throwable ignored) {
        }
    }

    private String fit(String text, int maxWidth) {
        if (text == null) return "";
        if (font.width(text) <= maxWidth) return text;
        String cut = text;
        while (cut.length() > 1 && font.width("…" + cut) > maxWidth) {
            cut = cut.substring(1);
        }
        return "…" + cut;
    }
}


