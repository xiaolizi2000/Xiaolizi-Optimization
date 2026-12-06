package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * 客户端设置：左侧毛玻璃抽屉里一行一项，右边是开关或当前值。
 *
 * <p>F10、工具箱、以及 NeoForge 模组列表里那颗"Xiaolizi 设置" 都进这里；
 * 从哪个界面进来，关掉就回哪个界面。所有项都写同一份数据（NeoForge 客户端配置或
 * 本机 properties），所以和「模组配置 → 视频」永远同步。</p>
 */
public final class CompanionSettingsScreen extends GlassScreen {

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("xiaolizi-settings");

    private static final String[] LABELS = {
            "游戏内 HUD", "HUD 位置", "坐标与朝向", "时钟", "主菜单徽章", "主题",
            "界面风格", "渲染范围", "自适应降载", "极限降载", "联机，陶瓦", "致谢名单", "亮度，伽马",
            "音乐卡收起", "播放模式", "子文件夹音乐", "歌词高度", "歌词大小",
            "设置音乐文件夹", "文件资源管理器", "模组隐藏式字幕", "卡片动画时长",
            "连锁挖掘", "连锁上限", "连锁不消耗耐久",
            "纸娃娃", "纸娃娃位置", "纸娃娃大小",
            "在线音乐", "标题背景", "清除标题背景", "标题毛玻璃按钮", "玻璃浓度", "按键显示",
            "终极自定义"
    };

    /** 连锁上限档位：27 差不多就是 3x3x3，往上慢慢放大。 */
    private static final int[] CHAIN_LIMITS = {27, 54, 108, 200};

    /** 卡片停留秒数档位：0 = 不收起。 */
    private static final int[] CARD_STEPS = {5, 8, 10, 12, 20, 0};

    /** 卡片动画时长档位（秒）：越大越慢、越柔。 */
    private static final double[] CARD_ANIM_STEPS = {0.6, 0.9, 1.2, 1.6, 2.2, 3.0};

    /** 伽马拉杆顶到头 10.0：跟配置里的 gamma 上限一致，拖到底矿洞也能看清。 */
    private static final double GAMMA_MAX = Gamma.MAX;

    public CompanionSettingsScreen() {
        this(null);
    }

    public CompanionSettingsScreen(Screen parent) {
        super(Component.literal("设置"), parent);
    }

    @Override
    protected int minRowH() {
        return 16;
    }

    private int rowY(int index) {
        return rowTop(index, LABELS.length);
    }

    /** 自检用：debug.screen=settings-bottom 时列表直接翻到底（看最下面两行按钮）。 */
    static boolean debugBottom;

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        drawFrame(g);
        float t = anim();
        int w = contentW();
        int rh = rowH(LABELS.length);
        if (debugBottom) listScroll = 1e9;
        clampScroll(LABELS.length);

        drawHeader(g, "设置", "客户端设置，v" + XiaoliziCompanion.VERSION,
                LauncherInfo.detected ? "已读取启动器档案" : null);

        beginListClip(g);
        for (int i = 0; i < LABELS.length; i++) {
            int ry = rowY(i);
            if (!rowVisible(ry, LABELS.length)) continue;
            boolean hover = mouseX >= contentX() && mouseX <= contentX() + w
                    && mouseY >= ry && mouseY <= ry + rh - 2;
            Glass.row(g, contentX(), ry, w, rh - 2, accent(), hover, t);
            int ty = ry + Math.max(0, (rh - 2 - 9) / 2);
            g.text(font, LABELS[i], contentX() + 12, ty,
                    Paint.withAlpha(hover ? 0xF6FCF8 : 0xDCE8E2, fade()), false);
            drawValue(g, ry, ty, i, t);
        }
        endListClip(g);
        drawScrollbar(g, LABELS.length);

        drawFooter(g, "单击修改 · 再按 F10 终极自定义 · Esc 返回", null);
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        if (event.key() == 257 || event.key() == 85 || event.key() == 117) {
            Minecraft.getInstance().setScreenAndShow(new UltimateCustomScreen(this));
            return true;
        }
        return super.keyPressed(event);
    }

    private void drawValue(GuiGraphicsExtractor g, int ry, int ty, int index, float t) {
        if (index == 12) {
            drawGamma(g, ry, t);
            return;
        }
        String value;
        boolean toggle;
        switch (index) {
            case 0 -> { value = CompanionConfig.hudEnabled() ? "开" : "关"; toggle = true; }
            case 1 -> { value = "right".equals(CompanionConfig.hudPos()) ? "右上" : "左上"; toggle = false; }
            case 2 -> { value = CompanionConfig.hudCoords() ? "开" : "关"; toggle = true; }
            case 3 -> { value = CompanionConfig.hudClock() ? "开" : "关"; toggle = true; }
            case 4 -> { value = CompanionConfig.badgeEnabled() ? "开" : "关"; toggle = true; }
            case 6 -> { value = Theme.styleLabel(); toggle = false; }
            case 7 -> { value = RenderRange.label(); toggle = false; }
            case 8 -> { value = CompanionConfig.perfAuto() ? "开" : "关"; toggle = true; }
            case 9 -> { value = Extreme.label(); toggle = true; }
            case 10 -> { value = "F8 打开"; toggle = false; }
            case 11 -> { value = "面板里打开"; toggle = false; }
            case 13 -> { value = cardSecondsText(); toggle = false; }
            case 21 -> { value = cardAnimText(); toggle = false; }
            case 14 -> { value = MusicPlayer.loopLabel(); toggle = false; }
            case 15 -> { value = MusicPlayer.deepScan() ? "开" : "关"; toggle = true; }
            case 16 -> { value = "第 " + CompanionClientConfig.HUD_LYRIC_Y.get() + " 格"; toggle = false; }
            case 17 -> {
                value = lyricScaleText();
                toggle = false;
            }
            case 18 -> {
                value = folderText();
                toggle = false;
            }
            case 19 -> {
                value = "打开";
                toggle = false;
            }
            case 20 -> {
                value = modCaption() ? "开" : "关";
                toggle = true;
            }
            case 22 -> {
                value = CompanionConfig.chainEnabled() ? "开" : "关";
                toggle = true;
            }
            case 23 -> {
                value = CompanionConfig.chainLimit() + " 块";
                toggle = false;
            }
            case 24 -> {
                value = CompanionConfig.chainFreeDurability() ? "开" : "关";
                toggle = true;
            }
            case 25 -> {
                value = CompanionConfig.dollEnabled() ? "开" : "关";
                toggle = true;
            }
            case 26 -> {
                value = "right".equals(CompanionConfig.dollPos()) ? "右上" : "左上";
                toggle = false;
            }
            case 27 -> {
                value = CompanionConfig.dollSizeLabel();
                toggle = false;
            }
            case 28 -> {
                value = "网易云 ›";
                toggle = false;
            }
            case 29 -> {
                value = titleBackgroundText();
                toggle = false;
            }
            case 30 -> {
                value = "清除";
                toggle = false;
            }
            case 31 -> {
                value = CompanionClientConfig.TITLE_GLASS_BUTTONS.get() ? "开" : "关";
                toggle = true;
            }
            case 32 -> {
                value = CompanionClientConfig.TITLE_GLASS_OPACITY.get() + "%";
                toggle = false;
            }
            case 33 -> {
                value = CompanionConfig.keyBadgeEnabled() ? "开" : "关";
                toggle = true;
            }
            case 34 -> {
                value = "所有模块 ›";
                toggle = false;
            }
            default -> { value = Theme.label(); toggle = false; }
        }
        int rightEdge = contentX() + contentW() - 12;
        if (toggle) {
            boolean on = "开".equals(value);
            int swW = 30;
            int swX = rightEdge - swW;
            int swY = ry + Math.max(0, (rowH(LABELS.length) - 2 - 12) / 2);
            Paint.roundRect(g, swX, swY, swW, 12, 6,
                    Paint.withAlpha(on ? accent() : 0x46534F, (int) ((on ? 220 : 150) * t)));
            if (on) Paint.stroke(g, swX, swY, swW, 12, 6, Paint.withAlpha(accent(), (int) (120 * t)));
            Paint.roundRect(g, on ? swX + swW - 13 : swX + 3, swY + 1, 10, 10, 5,
                    Paint.withAlpha(on ? 0xF8FFFB : 0xAFC0BA, fade()));
        } else {
            g.text(font, value, rightEdge - font.width(value), ty, Paint.withAlpha(accent(), fade()), false);
        }
    }

    /** 伽马那行的拖动条：轨道贴右边，滑块跟着手走。 */
    private void drawGamma(GuiGraphicsExtractor g, int ry, float t) {
        double v = clampGamma(CompanionClientConfig.GAMMA.get());
        int tx = trackX();
        int tw = trackW();
        int ty = ry + Math.max(0, (rowH(LABELS.length) - 2) / 2) - 2;
        Paint.roundRect(g, tx, ty, tw, 4, 2, Paint.withAlpha(0x0E1213, (int) (210 * t)));
        Paint.stroke(g, tx, ty, tw, 4, 2, Paint.withAlpha(0xFFFFFF, (int) (24 * t)));
        int fill = (int) Math.round(tw * (v / GAMMA_MAX));
        if (fill > 0) Paint.roundRect(g, tx, ty, fill, 4, 2, Paint.withAlpha(accent(), (int) (225 * t)));
        int kx = tx + Math.max(0, Math.min(tw - 8, fill - 4));
        Paint.roundRect(g, kx, ty - 3, 8, 10, 4, Paint.withAlpha(0xF8FFFB, fade()));
        Paint.stroke(g, kx, ty - 3, 8, 10, 4, Paint.withAlpha(0x0E1213, (int) (120 * t)));
        String s = String.format(java.util.Locale.ROOT, "%.2f", v);
        g.text(font, s, tx - 6 - font.width(s), ty - 3, Paint.withAlpha(accent(), fade()), false);
    }

    private int trackX() {
        return contentX() + contentW() - 12 - 78;
    }

    private int trackW() {
        return 78;
    }

    private static double clampGamma(double v) {
        if (v < 0) return 0;
        return Math.min(v, GAMMA_MAX);
    }

    private void setGammaFromX(double mx) {
        double r = (mx - trackX()) / (double) trackW();
        r = Math.max(0, Math.min(1, r));
        double v = Math.round(r * GAMMA_MAX * 20) / 20.0;
        try {
            CompanionClientConfig.GAMMA.set(v);
        } catch (Throwable ignored) {
        }
        Gamma.apply(v);
    }

    /** 按下时记下点中的行，松开时再执行：一次点击只切一次，也躲开"按下被吞"的版本差异。 */
    private int pressedRow = -1;
    private boolean draggingGamma;

    /** 命中的行号，没命中返回 -1。 */
    private int hitRow(int mx, int my) {
        if (mx < contentX() || mx > contentX() + contentW()
                || my < listTop() || my >= listBottom()) return -1;
        int rh = rowH(LABELS.length);
        for (int i = 0; i < LABELS.length; i++) {
            int ry = rowY(i);
            if (my >= ry && my <= ry + rh - 2 && ry + rh - 2 >= listTop()
                    && ry <= listBottom()) return i;
        }
        return -1;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        int hit = Clicks.isLeft(event) ? hitRow((int) event.x(), (int) event.y()) : -1;
        pressedRow = hit;
        if (hit == 12) {
            draggingGamma = true;
            setGammaFromX(event.x());
            return true;
        }
        if (hit >= 0) return true;
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (draggingGamma) {
            setGammaFromX(event.x());
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        int row = pressedRow;
        pressedRow = -1;
        if (draggingGamma) {
            draggingGamma = false;
            Gamma.save();
            return true;
        }
        if (row >= 0) {
            int hit = Clicks.isLeft(event) ? hitRow((int) event.x(), (int) event.y()) : -1;
            if (hit == row) apply(row);
            return true;
        }
        return super.mouseReleased(event);
    }

    private void apply(int index) {
        Minecraft mc = Minecraft.getInstance();
        switch (index) {
            case 0 -> CompanionConfig.setHud(!CompanionConfig.hudEnabled());
            case 1 -> CompanionConfig.setHudPos("right".equals(CompanionConfig.hudPos()) ? "left" : "right");
            case 2 -> CompanionConfig.setHudCoords(!CompanionConfig.hudCoords());
            case 3 -> CompanionConfig.setHudClock(!CompanionConfig.hudClock());
            case 4 -> CompanionConfig.setBadge(!CompanionConfig.badgeEnabled());
            case 6 -> Theme.toggleStyle();
            case 7 -> RenderRange.cycle();
            case 8 -> {
                boolean next = !CompanionConfig.perfAuto();
                CompanionConfig.setPerfAuto(next);
                if (!next) PerfGovernor.restoreNow(mc);
            }
            case 9 -> {
                Extreme.toggle();
                if (!Extreme.enabled()) Extreme.tick(mc);
            }
            case 10 -> mc.setScreenAndShow(new LanScreen(this));
            case 11 -> Credits.open(this);
            case 12 -> {
                // 伽马是拖动条，按下就已经写进去了，这里不再切
            }
            case 13 -> cycleCardSeconds();
            case 14 -> MusicPlayer.setLoopMode(switch (MusicPlayer.loopMode()) {
                case "list" -> "single";
                case "single" -> "off";
                default -> "list";
            });
            case 15 -> {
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
            case 16 -> {
                // 世界内桌面歌词的纵向位置，往下循环
                int[] steps = LYRIC_Y_STEPS;
                int cur = CompanionClientConfig.HUD_LYRIC_Y.get();
                int next = steps[0];
                for (int i = 0; i < steps.length; i++) {
                    if (cur < steps[i]) {
                        next = steps[i];
                        break;
                    }
                }
                try {
                    CompanionClientConfig.HUD_LYRIC_Y.set(next);
                    CompanionClientConfig.SPEC.save();
                } catch (Throwable ignored) {
                }
            }
            case 17 -> {
                // 歌词大小：标题屏和世界里一起变
                double[] steps = {1.15, 1.45, 1.75};
                double cur = CompanionClientConfig.LYRIC_SCALE.get();
                double next = steps[0];
                for (int i = 0; i < steps.length; i++) {
                    if (cur < steps[i] - 0.01) {
                        next = steps[i];
                        break;
                    }
                }
                try {
                    CompanionClientConfig.LYRIC_SCALE.set(next);
                    CompanionClientConfig.SPEC.save();
                } catch (Throwable ignored) {
                }
            }
            case 18 -> MusicPicker.openFolder(f -> {
                if (f == null) return;
                if (MusicPlayer.setFolder(f)) {
                    if (MusicPlayer.count() > 0) MusicPlayer.playAt(0);
                    MusicHud.reopenCard();
                }
            });
            case 19 -> {
                java.io.File dir = MusicPlayer.folder();
                if (dir != null) FileUtil.openInSystem(dir);
            }
            case 20 -> {
                // 模组隐藏式字幕：开的时候顺手把原版字幕让开，关了立刻还回去（下一 tick 生效）
                try {
                    CompanionClientConfig.MOD_CAPTION.set(!modCaption());
                    CompanionClientConfig.SPEC.save();
                } catch (Throwable ignored) {
                }
            }
            case 21 -> cycleCardAnim();
            case 22 -> CompanionConfig.setChainEnabled(!CompanionConfig.chainEnabled());
            case 23 -> CompanionConfig.setChainLimit(nextChainLimit(CompanionConfig.chainLimit()));
            case 24 -> CompanionConfig.setChainFreeDurability(!CompanionConfig.chainFreeDurability());
            case 25 -> CompanionConfig.setDollEnabled(!CompanionConfig.dollEnabled());
            case 26 -> CompanionConfig.setDollPos("right".equals(CompanionConfig.dollPos()) ? "left" : "right");
            case 27 -> CompanionConfig.setDollSize((CompanionConfig.dollSize() + 1) % 3);
            case 28 -> mc.setScreenAndShow(new OnlineMusicScreen(this));
            case 29 -> TitleBackgroundPicker.open(file -> {
                if (file == null) return;
                String extension = file.getName().substring(file.getName().lastIndexOf('.') + 1)
                        .toLowerCase(java.util.Locale.ROOT);
                if (!java.util.Set.of("png", "jpg", "jpeg", "bmp", "mp4").contains(extension)) {
                    LOG.warn("[xl-title] 不支持的标题背景文件：{}", file.getAbsolutePath());
                    return;
                }
                CompanionClientConfig.TITLE_BACKGROUND.set(file.getAbsolutePath());
                saveTitleConfig();
            });
            case 30 -> {
                CompanionClientConfig.TITLE_BACKGROUND.set("");
                saveTitleConfig();
                TitleBackground.deactivate();
            }
            case 31 -> {
                CompanionClientConfig.TITLE_GLASS_BUTTONS.set(!CompanionClientConfig.TITLE_GLASS_BUTTONS.get());
                saveTitleConfig();
            }
            case 32 -> {
                int current = CompanionClientConfig.TITLE_GLASS_OPACITY.get();
                int next = current < 50 ? 64 : current < 75 ? 84 : 38;
                CompanionClientConfig.TITLE_GLASS_OPACITY.set(next);
                saveTitleConfig();
            }
            case 33 -> CompanionConfig.setKeyBadge(!CompanionConfig.keyBadgeEnabled());
            case 34 -> mc.setScreenAndShow(new UltimateCustomScreen(this));
            default -> Theme.cycle();
        }
        // 音乐那几行改完立刻写回 launcher.properties，启动器那边看到的就是同一份
        if (index >= 13 && index <= 21) {
            try {
                MusicSync.push();
            } catch (Throwable ignored) {
            }
        }
    }

    private String titleBackgroundText() {
        String path = CompanionClientConfig.TITLE_BACKGROUND.get();
        if (path.isBlank()) return "选择图片或 MP4";
        String name = new java.io.File(path).getName();
        int max = Math.max(50, contentW() / 2);
        if (font.width(name) <= max) return name;
        String shortened = name;
        while (shortened.length() > 1 && font.width("…" + shortened) > max) {
            shortened = shortened.substring(1);
        }
        return "…" + shortened;
    }

    private static void saveTitleConfig() {
        try {
            CompanionClientConfig.SPEC.save();
        } catch (RuntimeException e) {
            LOG.warn("[xl-title] 保存标题界面设置失败", e);
        }
    }

    /** 音乐卡到点收起的秒数；0 表示常驻。 */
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

    /** 世界内歌词高度，按屏幕百分比循环。 */
    private static final int[] LYRIC_Y_STEPS = {52, 60, 66, 72, 80};

    private static String lyricScaleText() {
        double s = CompanionClientConfig.LYRIC_SCALE.get();
        if (s < 1.3) return "小 1.15×";
        if (s < 1.6) return "中 1.45×";
        return "大 1.75×";
    }

    /** 模组自己的隐藏式字幕开关。 */
    private static boolean modCaption() {
        try {
            return CompanionClientConfig.MOD_CAPTION.get();
        } catch (Throwable ignored) {
            return true;
        }
    }

    /** 当前音乐文件夹，放不下就从左边咬掉一截，保留尾部（盘符和末级目录最有辨识度）。 */
    private String folderText() {
        java.io.File d = MusicPlayer.folder();
        if (d == null) return "未设置";
        String s = d.getPath();
        int max = Math.max(40, contentW() / 2);
        if (font.width(s) <= max) return s;
        String cut = s;
        while (cut.length() > 1 && font.width("…" + cut) > max) cut = cut.substring(1);
        return "…" + cut;
    }

    private static void cycleCardSeconds() {        int cur = cardSeconds();
        int next = CARD_STEPS[0];
        for (int i = 0; i < CARD_STEPS.length; i++) {
            if (CARD_STEPS[i] == cur) {
                next = CARD_STEPS[(i + 1) % CARD_STEPS.length];
                break;
            }
        }
        try {
            CompanionClientConfig.MUSIC_CARD_SECONDS.set(next);
            CompanionClientConfig.SPEC.save();
        } catch (Throwable ignored) {
        }
        MusicHud.reopenCard();
    }

    /** 卡片动画时长文字，0.9 → "0.9 秒"。 */
    private static String cardAnimText() {
        return String.format(java.util.Locale.ROOT, "%.1f 秒", MusicHud.cardAnimSeconds());
    }

    /** 连锁上限按 27 → 54 → 108 → 200 → 27 循环。 */
    private static int nextChainLimit(int current) {
        for (int i = 0; i < CHAIN_LIMITS.length; i++) {
            if (current <= CHAIN_LIMITS[i]) return CHAIN_LIMITS[(i + 1) % CHAIN_LIMITS.length];
        }
        return CHAIN_LIMITS[0];
    }

    /** 卡片动画时长：0.6 / 0.9 / 1.2 / 1.6 / 2.2 / 3.0 秒循环，改完让卡片重新走一遍动画。 */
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
    }
}
