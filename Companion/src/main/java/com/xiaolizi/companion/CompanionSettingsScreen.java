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
            "终极自定义", "浅色模式", "简洁模式", "超高速", "语言", "音乐音量"
    };

    /** 这三项固定排在最上面，索引沿用列表末尾，避免老索引全挪位。 */
    private static final int ROW_LIGHT = 35;
    private static final int ROW_SIMPLE = 36;
    private static final int ROW_TURBO = 37;
    private static final int ROW_LANG = 38;
    private static final int ROW_VOLUME = 39;

    /** 完整模式：先放两个全局开关，再按原顺序排；超高速紧跟极限降载。 */
    private static final int[] FULL_ORDER = buildFullOrder();

    /** 简洁模式：只留会天天动到的项，超高速也放进去。 */
    private static final int[] SIMPLE_ORDER = {
            ROW_LIGHT, ROW_SIMPLE, ROW_LANG, 0, 5, 6, 7, 8, 37, 12, 14, 18, 20, 22, 33, ROW_VOLUME
    };

    private static int[] buildFullOrder() {
        int[] order = new int[LABELS.length];
        order[0] = ROW_LIGHT;
        order[1] = ROW_SIMPLE;
        order[2] = ROW_LANG;
        int p = 3;
        for (int i = 0; i <= 9; i++) order[p++] = i;
        order[p++] = ROW_TURBO;
        for (int i = 10; i <= 34; i++) order[p++] = i;
        order[p] = ROW_VOLUME;
        return order;
    }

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
        LOG.info("[xl-i18n] screen code={} name={} labels={} firstLangRow={}",
                I18n.code(), I18n.langName(), LABELS.length, FULL_ORDER[2]);
    }

    @Override
    protected int minRowH() {
        return 16;
    }

    private int rowY(int index) {
        return rowTop(index, visibleCount());
    }

    /** 当前可见行数；简洁模式会短很多，滚动位置也跟着这个走。 */
    private int visibleCount() {
        return order().length;
    }

    private int[] order() {
        return Theme.simple() ? SIMPLE_ORDER : FULL_ORDER;
    }

    /** 可见行号 → 原来的固定索引。 */
    private int baseIndex(int slot) {
        int[] order = order();
        return order[Math.max(0, Math.min(order.length - 1, slot))];
    }

    /** 自检用：debug.screen=settings-bottom 时列表直接翻到底（看最下面两行按钮）。 */
    static boolean debugBottom;

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        drawFrame(g);
        float t = anim();
        int w = contentW();
        int count = visibleCount();
        int rh = rowH(count);
        if (debugBottom) listScroll = 1e9;
        clampScroll(count);

        drawHeader(g, "设置", I18n.tr("客户端设置") + " · v" + XiaoliziCompanion.VERSION,
                LauncherInfo.detected ? "已读取启动器档案" : null);

        beginListClip(g);
        for (int i = 0; i < count; i++) {
            int ry = rowY(i);
            if (!rowVisible(ry, count)) continue;
            boolean hover = mouseX >= contentX() && mouseX <= contentX() + w
                    && mouseY >= ry && mouseY <= ry + rh - 2;
            Glass.row(g, contentX(), ry, w, rh - 2, accent(), hover, t);
            int ty = ry + Math.max(0, (rh - 2 - 9) / 2);
            g.text(font, LABELS[baseIndex(i)], contentX() + 12, ty,
                    Paint.withAlpha(Theme.ink(), fade()), false);
            drawValue(g, ry, ty, baseIndex(i), t);
        }
        endListClip(g);
        drawScrollbar(g, count);

        drawFooter(g, Theme.simple()
                ? "简洁模式 · 只留常用项 · 再按 F10 展开全部"
                : "单击修改 · 再按 F10 终极自定义 · Esc 返回", noticeText());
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
        if (index == ROW_VOLUME) {
            drawVolume(g, ry, t);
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
            case 37 -> { value = SuperExtreme.label(); toggle = true; }
            case 38 -> { value = I18n.langName(); toggle = false; }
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
            case 35 -> {
                value = Theme.lightLabel();
                toggle = true;
            }
            case 36 -> {
                value = Theme.simpleLabel();
                toggle = true;
            }
            default -> { value = Theme.label(); toggle = false; }
        }
        int rightEdge = contentX() + contentW() - 12;
        if (toggle) {
            boolean on = "开".equals(value);
            float slide = index == 35 ? Theme.morph() : (on ? 1f : 0f);
            int swW = 30;
            int swX = rightEdge - swW;
            int swY = ry + Math.max(0, (rowH(visibleCount()) - 2 - 12) / 2);
            int off = Theme.pick(0x46534F, 0xAEBDB6);
            Paint.roundRect(g, swX, swY, swW, 12, 6,
                    Paint.withAlpha(on ? accent() : off,
                            (int) ((on ? Theme.mixAlpha(220, 255) : Theme.mixAlpha(150, 210)) * t)));
            if (on) Paint.stroke(g, swX, swY, swW, 12, 6, Paint.withAlpha(accent(), (int) (120 * t)));
            int knobX = swX + 3 + Math.round(14 * slide);
            Paint.roundRect(g, knobX, swY + 1, 10, 10, 5,
                    Paint.withAlpha(Theme.pick(0xAFC0BA, 0xFFFFFF), fade()));
            float lm = Theme.morph();
            if (lm > 0.01f) {
                Paint.stroke(g, knobX, swY + 1, 10, 10, 5,
                        Paint.withAlpha(0x17211D, (int) (44 * lm * t)));
            }
        } else {
            g.text(font, value, rightEdge - font.width(value), ty,
                    Paint.withAlpha(accentInk(), fade()), false);
        }
    }

    /** 浅色底上直接用亮绿字看不清，压深一点。 */
    private int accentInk() {
        int a = accent() & 0xFFFFFF;
        return Theme.pick(a, Paint.mix(a, 0x000000, 0.38f));
    }

    /** 伽马那行的拖动条：轨道贴右边，滑块跟着手走。 */
    private void drawGamma(GuiGraphicsExtractor g, int ry, float t) {
        double v = clampGamma(CompanionClientConfig.GAMMA.get());
        int tx = trackX();
        int tw = trackW();
        int ty = ry + Math.max(0, (rowH(visibleCount()) - 2) / 2) - 2;
        int track = Theme.pick(0x0E1213, 0xCBD8D2);
        int knob = Theme.pick(0xF8FFFB, 0xFFFFFF);
        Paint.roundRect(g, tx, ty, tw, 4, 2, Paint.withAlpha(track, (int) (210 * t)));
        Paint.stroke(g, tx, ty, tw, 4, 2,
                Paint.withAlpha(Theme.line(), (int) (Theme.mixAlpha(24, 45) * t)));
        int fill = (int) Math.round(tw * (v / GAMMA_MAX));
        if (fill > 0) Paint.roundRect(g, tx, ty, fill, 4, 2, Paint.withAlpha(accent(), (int) (225 * t)));
        int kx = tx + Math.max(0, Math.min(tw - 8, fill - 4));
        Paint.roundRect(g, kx, ty - 3, 8, 10, 4, Paint.withAlpha(knob, fade()));
        Paint.stroke(g, kx, ty - 3, 8, 10, 4,
                Paint.withAlpha(Theme.pick(0x0E1213, 0x17211D), (int) (120 * t)));
        String s = String.format(java.util.Locale.ROOT, "%.2f", v);
        g.text(font, s, tx - 6 - font.width(s), ty - 3,
                Paint.withAlpha(accentInk(), fade()), false);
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

    /** 音乐音量：0-100%，拖动即时生效。 */
    private void drawVolume(GuiGraphicsExtractor g, int ry, float t) {
        int v = clampVolume(CompanionClientConfig.MUSIC_VOLUME.get());
        int tx = trackX();
        int tw = trackW();
        int ty = ry + Math.max(0, (rowH(visibleCount()) - 2) / 2) - 2;
        int track = Theme.pick(0x0E1213, 0xCBD8D2);
        int knob = Theme.pick(0xF8FFFB, 0xFFFFFF);
        Paint.roundRect(g, tx, ty, tw, 4, 2, Paint.withAlpha(track, (int) (210 * t)));
        Paint.stroke(g, tx, ty, tw, 4, 2,
                Paint.withAlpha(Theme.line(), (int) (Theme.mixAlpha(24, 45) * t)));
        int fill = (int) Math.round(tw * (v / 100.0));
        if (fill > 0) Paint.roundRect(g, tx, ty, fill, 4, 2, Paint.withAlpha(accent(), (int) (225 * t)));
        int kx = tx + Math.max(0, Math.min(tw - 8, fill - 4));
        Paint.roundRect(g, kx, ty - 3, 8, 10, 4, Paint.withAlpha(knob, fade()));
        Paint.stroke(g, kx, ty - 3, 8, 10, 4,
                Paint.withAlpha(Theme.pick(0x0E1213, 0x17211D), (int) (120 * t)));
        String s = v + "%";
        g.text(font, s, tx - 6 - font.width(s), ty - 3,
                Paint.withAlpha(accentInk(), fade()), false);
    }

    private static int clampVolume(int v) {
        return Math.max(0, Math.min(100, v));
    }

    private void setVolumeFromX(double mx) {
        double r = (mx - trackX()) / (double) trackW();
        r = Math.max(0, Math.min(1, r));
        int v = (int) Math.round(r * 100);
        try {
            CompanionClientConfig.MUSIC_VOLUME.set(clampVolume(v));
        } catch (Throwable ignored) {
        }
    }

    /** 按下时记下点中的行，松开时再执行：一次点击只切一次，也躲开"按下被吞"的版本差异。 */
    private int pressedRow = -1;
    private boolean draggingGamma;
    private boolean draggingVolume;
    private String notice;
    private long noticeAt;

    private void notice(String text) {
        notice = text;
        noticeAt = System.currentTimeMillis();
    }

    private String noticeText() {
        return notice != null && System.currentTimeMillis() - noticeAt < 2600 ? notice : null;
    }

    /** 命中的行号，没命中返回 -1。 */
    private int hitRow(int mx, int my) {
        if (mx < contentX() || mx > contentX() + contentW()
                || my < listTop() || my >= listBottom()) return -1;
        int count = visibleCount();
        int rh = rowH(count);
        for (int i = 0; i < count; i++) {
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
        if (hit >= 0 && baseIndex(hit) == 12) {
            draggingGamma = true;
            setGammaFromX(event.x());
            return true;
        }
        if (hit >= 0 && baseIndex(hit) == ROW_VOLUME) {
            draggingVolume = true;
            setVolumeFromX(event.x());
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
        if (draggingVolume) {
            setVolumeFromX(event.x());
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
        if (draggingVolume) {
            draggingVolume = false;
            try {
                CompanionClientConfig.SPEC.save();
            } catch (Throwable ignored) {
            }
            return true;
        }
        if (row >= 0) {
            int hit = Clicks.isLeft(event) ? hitRow((int) event.x(), (int) event.y()) : -1;
            if (hit == row) apply(baseIndex(row));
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
            case 37 -> SuperExtreme.toggle();
            case 38 -> I18n.cycle();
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
            case 18 -> {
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
            case 29 -> {
                notice("正在打开选择框…");
                TitleBackgroundPicker.open(file -> {
                    if (file == null) {
                        String err = TitleBackgroundPicker.lastError();
                        notice(err == null ? "已取消选择背景" : err);
                        return;
                    }
                    String extension = file.getName().substring(file.getName().lastIndexOf('.') + 1)
                            .toLowerCase(java.util.Locale.ROOT);
                    if (!java.util.Set.of("png", "jpg", "jpeg", "bmp", "mp4").contains(extension)) {
                        LOG.warn("[xl-title] 不支持的标题背景文件：{}", file.getAbsolutePath());
                        notice("仅支持 PNG / JPG / BMP / MP4");
                        return;
                    }
                    CompanionClientConfig.TITLE_BACKGROUND.set(file.getAbsolutePath());
                    saveTitleConfig();
                    notice("标题背景已更新");
                });
            }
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
            case ROW_VOLUME -> {
                // 音量是拖动条，拖动时已经写入，这里不再切换
            }
            case 35 -> Theme.toggleLight();
            case 36 -> {
                Theme.toggleSimple();
                listScroll = 0;
            }
            default -> Theme.cycle();
        }
        // 音乐那几行改完立刻写回 launcher.properties，启动器那边看到的就是同一份
        if ((index >= 13 && index <= 21) || index == ROW_VOLUME) {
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
