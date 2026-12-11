package com.xiaolizi.companion;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 剪辑室：外部素材导入、五轨时间线、关键帧、转场、滤镜、字幕、导出。
 *
 * <p>这一版按剪映的工作流重排：左边媒体库，中间预览，右边属性/导出，
 * 底部时间线带缩放、吸附、分割、波纹删除、复制、撤销和裁剪手柄。</p>
 */
public final class StudioScreen extends Screen implements ImeGate.TextInputOwner {

    private static final int PAD = 8;
    private static final int HEAD_MIN = 34;
    private static final int LEFT_MIN = 112;
    private static final int RIGHT_MIN = 126;
    private static final int TIMELINE_MIN = 146;
    private static final int PREVIEW_W = 640;
    private static final int PREVIEW_H = 360;
    private static int texSeq;

    /** 深色值 / 浅色值二选一：剪辑室跟着全局浅色模式走，预览画布仍保持黑底。 */
    private static int pick(int dark, int light) {
        return Theme.pick(dark, light);
    }

    private static int ink() {
        return Theme.ink();
    }

    private static int inkSoft() {
        return Theme.inkSoft();
    }

    private static int inkMuted() {
        return Theme.inkMuted();
    }

    /** 剪辑室自己的绿：深色下是亮薄荷，浅色下压深，白底才读得清。 */
    private static int greenInk() {
        return Theme.pick(0x8FE7BF, 0x147A52);
    }

    private final Screen parent;
    private StudioProject project;
    private StudioProject.Media selectedMedia;
    private StudioProject.Clip selectedClip;
    private int selectedTrack = StudioProject.TRACK_V1;

    private double playhead;
    private boolean playing;
    private StudioPlayback playback;
    private long playStartMs;
    private double playStartHead;
    private double previewSpeed = 1.0;
    private int inspScroll;
    private int binScroll;
    private int binTab; // 0 全部 / 1 视频 / 2 音频 / 3 图片
    private int inspTab; // 0 画面 / 1 音频 / 2 动画 / 3 导出
    private double zoom = 1;
    private double scroll;
    private boolean snap = true;
    private boolean dirty = true;
    private volatile boolean importing;
    private volatile boolean exporting;
    private volatile boolean picking;
    private volatile boolean pickingFf;

    /** 0=关闭，1=导入素材，2=打开工程，3=选择 ffmpeg 文件夹。 */
    private int pickMode;
    private Path pickDir;
    private final List<Path> pickItems = new ArrayList<>();
    private final List<Path> pickSelected = new ArrayList<>();
    private int pickScroll;
    private Path lastImportDir;
    private boolean editingText;
    private String notice = "";
    private long noticeAt;
    private long lastAutoSave;
    private volatile double exportProgress;
    private String exportName = "";

    private DynamicTexture previewTex;
    private Identifier previewId;
    private final Map<String, Identifier> thumbs = new HashMap<>();
    private final List<Identifier> thumbIds = new ArrayList<>();

    private int winX, winY, winW, winH;
    private int headH, timelineH;
    private int binX, binY, binW, binH;
    private int previewX, previewY, previewW, previewH;
    private int inspX, inspY, inspW, inspH;
    private int timeX, timeY, timeW, timeH;
    private int toolH = 22;
    private int rulerH = 18;
    private int trackH = 20;
    private int rulerX, rulerW, rulerY, trackTop;

    private final Map<String, int[]> hits = new LinkedHashMap<>();
    private int dragMode; // 0 无 / 1 播放头 / 2 移动片段 / 3 左裁剪 / 4 右裁剪
    private double dragStartX;
    private double dragStartT;
    private double dragStartLength;
    private double dragStartSrc;
    private int dragStartTrack;
    private StudioProject.Clip dragClip;

    private boolean showExport;
    private int exW = 1920;
    private int exH = 1080;
    private int exFps = 30;
    private int exQuality = 1;
    private double exIn;
    private double exOut;

    private final Deque<String> undoStack = new ArrayDeque<>();
    private final Deque<String> redoStack = new ArrayDeque<>();
    private String clipboard;

    private Path demoPath;
    private boolean autoAdd;

    public StudioScreen(Screen parent) {
        super(Component.literal("剪辑室"));
        this.parent = parent;
        this.project = StudioProject.load();
        StudioFfmpeg.load();
        if (!project.media.isEmpty()) this.selectedMedia = project.media.get(0);
        this.exFps = project.outFps();
    }

    public static void open(Screen parent) {
        Minecraft.getInstance().setScreenAndShow(new StudioScreen(parent));
    }

    /** 开发自测：自动导入一个样片并加进主轨，只在 -Dxl.studio.test 下调用。 */
    public static void openDemo(Path sample) {
        StudioScreen s = new StudioScreen(null);
        s.demoPath = sample;
        s.autoAdd = true;
        if (!s.project.media.isEmpty()) {
            StudioProject.Media m = s.project.media.get(0);
            s.project.width = Math.min(1920, round16(m.width));
            s.project.height = Math.min(1088, round16(m.height));
        }
        if (!s.project.clips.isEmpty()) s.selectedClip = s.project.clips.get(0);
        s.playhead = Math.min(5.0, Math.max(0, s.project.end() - 0.1));
        s.playing = false;
        Minecraft.getInstance().setScreenAndShow(s);
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }

    @Override
    protected void init() {
        layout();
        if (previewTex == null) createTexture();
        if (playing && !project.clips.isEmpty()) startPlayback();
        else rebuildPreview();
        if (demoPath != null) {
            Path d = demoPath;
            demoPath = null;
            if (project.media.isEmpty()) importPaths(List.of(d));
        }
        exFps = project.outFps();
        if (System.getProperty("xl.studio.export.ui") != null && !exportUiShown && !project.clips.isEmpty()) {
            exportUiShown = true;
            openExport();
        }
    }

    @Override
    public void resize(int width, int height) {
        super.resize(width, height);
        layout();
        dirty = true;
    }

    private void layout() {
        winX = PAD;
        winY = PAD;
        winW = Math.max(1, width - PAD * 2);
        winH = Math.max(1, height - PAD * 2);
        headH = Math.round(Math.max(HEAD_MIN, Math.min(42, winH * 0.1f)));
        timelineH = Math.round(Math.max(92, Math.min(198, winH * 0.40f)));
        binX = winX;
        binY = winY + headH;
        binW = Math.round(Math.max(LEFT_MIN, Math.min(184, winW * 0.27f)));
        binH = winH - headH - timelineH - 8;
        inspW = Math.round(Math.max(RIGHT_MIN, Math.min(196, winW * 0.29f)));
        inspX = winX + winW - inspW;
        inspY = binY;
        inspH = Math.max(binH, winH - headH - 8);
        previewX = binX + binW + 8;
        previewY = binY;
        int areaW = Math.max(40, inspX - previewX - 8);
        int areaH = Math.max(30, winH - headH - timelineH - 24);
        previewW = Math.min(areaW, (int) Math.round(areaH * 16.0 / 9.0));
        previewH = Math.round(previewW * 9.0f / 16.0f);
        if (previewH > areaH) {
            previewH = areaH;
            previewW = Math.round(previewH * 16.0f / 9.0f);
        }
        previewX += Math.max(0, (areaW - previewW) / 2);
        previewY += Math.max(0, (areaH - previewH) / 2);

        timeX = winX;
        timeY = winY + winH - timelineH;
        timeW = Math.max(120, inspX - timeX - 10);
        timeH = timelineH;
        rulerX = timeX + 64;
        rulerW = Math.max(80, timeW - 74);
        rulerY = timeY + toolH + 4;
        trackTop = rulerY + rulerH;
        trackH = Math.max(10, (timeH - (trackTop - timeY) - 4) / StudioProject.TRACK_COUNT);
    }

    private void createTexture() {
        try {
            texSeq++;
            previewId = Identifier.fromNamespaceAndPath(XiaoliziCompanion.MODID, "studio_preview_" + texSeq);
            previewTex = new DynamicTexture(previewId.toString(), PREVIEW_W, PREVIEW_H, true);
            Minecraft.getInstance().getTextureManager().register(previewId, previewTex);
        } catch (Throwable ignored) {
            previewTex = null;
        }
    }

    // ---------------------------------------------------------------- 帧

    private static boolean exportTested;
    private static boolean exportUiShown;

    @Override
    public void tick() {
        if (System.getProperty("xl.studio.export.test") != null && !exportTested && !project.clips.isEmpty()) {
            exportTested = true;
            startExport();
            return;
        }
        if (System.getProperty("xl.studio.test") != null && selectedClip == null && !project.clips.isEmpty()) {
            selectedClip = project.clips.get(0);
            selectedTrack = selectedClip.track;
            inspTab = selectedClip.isAudio() ? 1 : 0;
        }
        if (playing) {
            playhead = playStartHead + (Util.getMillis() - playStartMs) / 1000.0 * previewSpeed;
            if (playhead >= project.end()) {
                playhead = project.end();
                stopPlayback();
                playing = false;
                dirty = true;
                rebuildPreview();
                return;
            }
            if (playback != null) {
                playback.setPlayhead(playhead);
                BufferedImage img = playback.frameAt(playhead);
                if (img != null) pushTexture(img);
            }
            return;
        }
        if (dirty) {
            rebuildPreview();
            dirty = false;
        }
        if (!exporting && !editingText && Util.getMillis() - lastAutoSave > 30000) {
            lastAutoSave = Util.getMillis();
            project.save();
        }
    }

    private void rebuildPreview() {
        if (previewTex == null) createTexture();
        if (previewTex == null) return;
        try {
            // 停在片尾时显示最后一段画面的最后一帧，而不是因为超出片段区间变成黑屏
            double contentEnd = 0;
            for (StudioProject.Clip c : project.clips) {
                if (c == null || c.isAudio()) continue;
                contentEnd = Math.max(contentEnd, c.start + c.length);
            }
            if (contentEnd <= 0) contentEnd = project.end();
            double t = Math.min(playhead, Math.max(0, contentEnd - 1.0 / Math.max(1, project.fps)));
            BufferedImage img = StudioRenderer.render(project, t, PREVIEW_W, PREVIEW_H);
            pushTexture(img);
        } catch (Throwable t) {
            notice("预览渲染失败：" + t.getMessage());
        }
    }

    private void startPlayback() {
        stopPlayback();
        if (playhead >= project.end() - 0.01) playhead = 0;
        playStartMs = Util.getMillis();
        playStartHead = playhead;
        playback = new StudioPlayback(project, playhead);
        playback.start();
        playing = true;
    }

    private void stopPlayback() {
        if (playback != null) {
            playback.stop();
            playback = null;
        }
        playing = false;
    }

    private void togglePlay() {
        if (playing) {
            stopPlayback();
            dirty = true;
            rebuildPreview();
        } else {
            startPlayback();
        }
    }

    /** 切换预览倍速；播放中切换不跳帧，从当前播放头接着走。 */
    private void setPreviewSpeed(double speed) {
        double cur = playhead;
        if (playing) cur = playStartHead + (Util.getMillis() - playStartMs) / 1000.0 * previewSpeed;
        previewSpeed = speed;
        playhead = Math.max(0, Math.min(project.end(), cur));
        playStartHead = playhead;
        playStartMs = Util.getMillis();
        if (playback != null) playback.setPlayhead(playhead);
    }

    private void seek(double to) {
        boolean wasPlaying = playing;
        stopPlayback();
        playhead = Math.max(0, Math.min(project.end(), to));
        dirty = true;
        if (wasPlaying) startPlayback();
        else rebuildPreview();
    }

    private void pushTexture(BufferedImage src) {
        int w = PREVIEW_W;
        int h = PREVIEW_H;
        BufferedImage img = src;
        if (src.getWidth() != w || src.getHeight() != h) {
            img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D g = img.createGraphics();
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                    java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(src, 0, 0, w, h, null);
            g.dispose();
        }
        NativeImage ni = new NativeImage(w, h, true);
        int[] px = img.getRGB(0, 0, w, h, null, 0, w);
        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                int argb = px[row + x];
                int a = argb >>> 24;
                int r = (argb >> 16) & 0xFF;
                int gg = (argb >> 8) & 0xFF;
                int b = argb & 0xFF;
                ni.setPixelABGR(x, y, (a << 24) | (b << 16) | (gg << 8) | r);
            }
        }
        previewTex.setPixels(ni);
        previewTex.upload();
    }

    // ---------------------------------------------------------------- 渲染

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        hits.clear();
        if (width < 400 || height < 230) {
            g.fill(0, 0, width, height, pick(0xF0081114, 0xFFF4F8F5));
            String a = "剪辑室需要更大的界面";
            String b = "按 F11 全屏，或在选项里把 GUI 缩放调小";
            g.text(font, a, (width - font.width(a)) / 2, height / 2 - 12, ink(), false);
            g.text(font, b, (width - font.width(b)) / 2, height / 2 + 4, inkSoft(), false);
            return;
        }
        g.fill(0, 0, width, height, pick(0xB0000000, 0xB8EFF4F1));
        Paint.roundRect(g, winX, winY, winW, winH, 14, pick(0xE6071114, 0xFFF8FBF9));
        Paint.stroke(g, winX, winY, winW, winH, 14, 0x334FE0A0);

        drawHeader(g);
        drawBin(g);
        drawPreview(g);
        drawInspector(g);
        drawTimeline(g);
        drawToast(g);

        if (showExport) {
            hits.clear();
            drawExportModal(g);
        }
        if (pickMode != 0) {
            hits.clear();
            drawPicker(g, mouseX, mouseY);
        }
    }

    private void drawHeader(GuiGraphicsExtractor g) {
        int x = winX + 14;
        int y = winY + 10;
        button(g, "back", "返回", x, y - 3, 42, 22, false);
        x += 50;
        g.text(font, "剪辑室", x, y, ink(), false);
        String name = project.name == null ? "" : project.name;
        int max = Math.max(4, (winW / 3) / 6);
        if (name.length() > max) name = name.substring(0, max - 1) + "…";
        if (winW >= 560) g.text(font, name, x + 52, y + 1, inkSoft(), false);

        int right = winX + winW - 10;
        right -= 58;
        button(g, "export", "导出", right, y - 3, 54, 22, exporting);
        right -= 46;
        button(g, "save", "保存", right, y - 3, 42, 22, false);
        right -= 46;
        button(g, "open", "打开", right, y - 3, 42, 22, false);
        right -= 46;
        button(g, "new", "新建", right, y - 3, 42, 22, false);
        right -= 62;
        button(g, "import", "＋素材", right, y - 3, 58, 22, false);
        Paint.stroke(g, winX + 12, winY + headH - 4, winW - 24, 1, 0,
                Paint.withAlpha(pick(0x8AA096, 0xA8B2AD), Theme.mixAlpha(0x2C, 0x3A)));
    }

    // ---------------------------------------------------------------- 媒体库

    private List<StudioProject.Media> shownMedia() {
        List<StudioProject.Media> out = new ArrayList<>();
        for (StudioProject.Media m : project.media) {
            if (m == null) continue;
            if (binTab == 1 && !"video".equals(m.type)) continue;
            if (binTab == 2 && !"audio".equals(m.type)) continue;
            if (binTab == 3 && !"image".equals(m.type)) continue;
            out.add(m);
        }
        return out;
    }

    private void drawBin(GuiGraphicsExtractor g) {
        Paint.roundRect(g, binX, binY, binW, binH, 10, pick(0xA00B171B, 0xFFEFF4F1));
        g.text(font, "媒体库", binX + 10, binY + 8, ink(), false);
        g.text(font, String.valueOf(project.media.size()), binX + binW - 10 - font.width(String.valueOf(project.media.size())),
                binY + 8, inkMuted(), false);

        boolean compact = binH < 170;
        int tabY = binY + 22;
        int tabW = Math.max(24, (binW - 20) / 4);
        String[] tabs = {"全部", "视频", "音频", "图片"};
        if (!compact) {
            for (int i = 0; i < 4; i++) {
                boolean on = binTab == i;
                button(g, "binTab:" + i, tabs[i], binX + 8 + i * tabW, tabY, tabW - 2, 16, on);
            }
        }

        List<StudioProject.Media> shown = shownMedia();
        int listY = binY + (compact ? 24 : 44);
        int rowH = 42;
        int bottomH = compact ? 30 : 68;
        int visible = Math.max(1, (binH - (listY - binY) - bottomH - 4) / rowH);
        binScroll = Math.max(0, Math.min(Math.max(0, shown.size() - visible), binScroll));
        for (int i = binScroll; i < Math.min(shown.size(), binScroll + visible); i++) {
            StudioProject.Media m = shown.get(i);
            int y = listY + (i - binScroll) * rowH;
            boolean sel = m == selectedMedia;
            int bg = sel ? 0x334FE0A0 : Paint.withAlpha(pick(0xFFFFFF, 0x17211D), Theme.mixAlpha(0x11, 0x16));
            Paint.roundRect(g, binX + 5, y, binW - 10, rowH - 4, 7, bg);
            int tw = Math.min(48, Math.max(28, binW - 70));
            int th = Math.min(30, rowH - 10);
            Identifier tid = thumbTexture(m);
            if (tid != null) {
                g.blit(tid, binX + 8, y + 5, binX + 8 + tw, y + 5 + th, 0f, 1f, 0f, 1f);
            } else {
                int icon = "image".equals(m.type) ? 0xFF7FB6FF : ("audio".equals(m.type) ? 0xFFE0B36A : 0xFF64D39A);
                g.fill(binX + 8, y + 6, binX + 8 + tw, y + 6 + th, icon);
                g.text(font, "image".equals(m.type) ? "图" : ("audio".equals(m.type) ? "音" : "视"),
                        binX + 12, y + 10, 0xFF07110F, false);
            }
            String name = m.name;
            int maxName = Math.max(4, (binW - 70) / 6);
            if (name.length() > maxName) name = name.substring(0, maxName - 1) + "…";
            g.text(font, name, binX + 8 + tw + 5, y + 4, sel ? ink() : inkSoft(), false);
            String meta = typeName(m.type) + "  " + String.format(Locale.ROOT, "%.1fs", m.duration);
            if (m.width > 0 && !"audio".equals(m.type)) meta += "  " + m.width + "×" + m.height;
            int maxMeta = Math.max(4, (binW - 66) / 6);
            if (meta.length() > maxMeta) meta = meta.substring(0, maxMeta - 1) + "…";
            g.text(font, meta, binX + 8 + tw + 5, y + 17, inkMuted(), false);
            hit("asset:" + m.id, binX + 5, y, binW - 10, rowH - 4);
            if (sel) Paint.stroke(g, binX + 5, y, binW - 10, rowH - 4, 7, 0x554FE0A0);
        }
        if (shown.isEmpty()) {
            g.text(font, "拖入 MP4 / PNG / WAV", binX + 10, listY + 10, inkMuted(), false);
            g.text(font, "或点右上角「＋素材」", binX + 10, listY + 24, inkMuted(), false);
        }

        int addY = binY + binH - (compact ? 26 : 68);
        int half = (binW - 20) / 2;
        if (selectedMedia != null && "audio".equals(selectedMedia.type)) {
            button(g, "addAudio", "＋ 音频轨", binX + 8, addY, binW - 16, compact ? 18 : 20, selectedTrack == StudioProject.TRACK_AUDIO);
            if (!compact) button(g, "addText", "＋ 字幕", binX + 8, addY + 24, binW - 16, 20, false);
        } else {
            button(g, "addV1", "＋ 主轨", binX + 8, addY, half, compact ? 18 : 20, selectedTrack == StudioProject.TRACK_V1);
            button(g, "addV2", "＋ 叠加", binX + 10 + half, addY, half, compact ? 18 : 20, selectedTrack == StudioProject.TRACK_V2);
            if (!compact) button(g, "addText", "＋ 字幕", binX + 8, addY + 24, binW - 16, 20, false);
        }
        if (!compact) g.text(font, "双击素材可加轨", binX + 10, binY + binH - 16, inkMuted(), false);
    }

    private String typeName(String type) {
        return switch (type) {
            case "image" -> "图片";
            case "audio" -> "音频";
            default -> "视频";
        };
    }

    private Identifier thumbTexture(StudioProject.Media m) {
        if (m == null || m.thumb == null || m.thumb.isBlank()) return null;
        Identifier id = thumbs.get(m.id);
        if (id != null) return id;
        try {
            byte[] bytes = Files.readAllBytes(Path.of(m.thumb));
            NativeImage image = NativeImage.read(bytes);
            id = Identifier.fromNamespaceAndPath(XiaoliziCompanion.MODID, "studio_thumb/" + m.id);
            DynamicTexture tex = new DynamicTexture(() -> "xl-studio-thumb-" + m.id, image);
            Minecraft.getInstance().getTextureManager().register(id, tex);
            thumbs.put(m.id, id);
            thumbIds.add(id);
            return id;
        } catch (Throwable t) {
            return null;
        }
    }

    // ---------------------------------------------------------------- 预览

    private void drawPreview(GuiGraphicsExtractor g) {
        Paint.roundRect(g, previewX - 3, previewY - 3, previewW + 6, previewH + 6, 12, 0xFF050A0C);
        if (previewTex != null && previewId != null) {
            g.blit(previewId, previewX, previewY, previewX + previewW, previewY + previewH, 0f, 1f, 0f, 1f);
        } else {
            g.text(font, "预览初始化中…", previewX + 12, previewY + 12, inkSoft(), false);
        }
        Paint.stroke(g, previewX - 3, previewY - 3, previewW + 6, previewH + 6, 12, 0x334FE0A0);

        String spec = project.width + "×" + project.height + "  " + project.fps + "fps";
        int sw = font.width(spec) + 12;
        Paint.roundRect(g, previewX + 4, previewY + 4, sw, 16, 5,
                Paint.withAlpha(pick(0x081418, 0xFFFFFF), Theme.mixAlpha(0xB0, 0xDD)));
        g.text(font, spec, previewX + 10, previewY + 8, inkSoft(), false);

        int by = previewY + previewH + 7;
        int bw = 22;
        iconButton(g, "home", "home", previewX, by, bw, 18, false);
        iconButton(g, "prev", "prev", previewX + bw + 3, by, bw, 18, false);
        iconButton(g, "play", playing ? "pause" : "play", previewX + (bw + 3) * 2, by, bw + 6, 18, playing);
        iconButton(g, "next", "next", previewX + (bw + 3) * 2 + bw + 9, by, bw, 18, false);
        iconButton(g, "end", "end", previewX + (bw + 3) * 3 + bw + 12, by, bw, 18, false);
        String tc = timecode(playhead) + " / " + timecode(project.end());
        int tx = previewX + (bw + 3) * 3 + bw * 2 + 20;
        if (tx + font.width(tc) <= previewX + previewW) {
            g.text(font, tc, tx, by + 5, inkSoft(), false);
        }
        // 预览倍速：贴在画面右上角，不跟时间码抢横向空间，窄屏也一定看得见
        int[] speeds = {1, 2, 3, 4};
        int spTotal = 24 * speeds.length + 3 * (speeds.length - 1);
        int sx = previewX + previewW - spTotal - 40;
        int sy = previewY + 7;
        Paint.roundRect(g, sx - 8, sy - 3, spTotal + 38, 24, 8, 0xE6081216);
        g.text(font, "倍速", sx - 2, sy + 5, 0xFFC9D6D2, false);
        for (int i = 0; i < speeds.length; i++) {
            int bx = sx + 26 + i * 27;
            boolean active = Math.abs(previewSpeed - speeds[i]) < 0.01;
            Paint.roundRect(g, bx, sy, 24, 18, 5, active ? Theme.tintAccent(0xFF34C759) : 0x33FFFFFF);
            if (!active) Paint.stroke(g, bx, sy, 24, 18, 5, 0x22FFFFFF);
            String label = speeds[i] + "×";
            g.text(font, label, bx + (24 - font.width(label)) / 2, sy + 5,
                    active ? 0xFF072411 : 0xFFEAF2EE, false);
            hit("spd:" + speeds[i], bx, sy, 24, 18);
        }
        int fx = previewX + previewW - font.width(project.fps + " fps");
        if (fx > tx + font.width(tc) + 8) g.text(font, project.fps + " fps", fx, by + 5, inkMuted(), false);
    }

    // ---------------------------------------------------------------- 属性

    private void drawInspector(GuiGraphicsExtractor g) {
        Paint.roundRect(g, inspX, inspY, inspW, inspH, 10, pick(0xA00B171B, 0xFFEFF4F1));
        g.text(font, "属性", inspX + 10, inspY + 8, ink(), false);

        int tabW = Math.max(22, (inspW - 16) / 4);
        String[] tabs = {"画面", "音频", "动画", "导出"};
        for (int i = 0; i < 4; i++) {
            button(g, "itab:" + i, tabs[i], inspX + 8 + i * tabW, inspY + 20, tabW - 2, 16, inspTab == i);
        }
        int y = inspY + 44;
        StudioProject.Clip c = selectedClip;
        if (inspTab == 3) {
            drawExportInspector(g, y);
            return;
        }
        if (c == null) {
            g.text(font, "选中一个片段", inspX + 10, y + 4, inkMuted(), false);
            g.text(font, "时间线上点一下即可", inspX + 10, y + 17, inkMuted(), false);
            return;
        }
        String name = c.isText() ? "字幕片段" : (project.findMedia(c.mediaId) == null ? "空片段" : project.findMedia(c.mediaId).name);
        if (name.length() > 18) name = name.substring(0, 17) + "…";
        g.text(font, name, inspX + 10, y, ink(), false);
        y += 14;
        g.text(font, StudioProject.TRACK_NAMES[Math.max(0, Math.min(StudioProject.TRACK_COUNT - 1, c.track))],
                inspX + 10, y, greenInk(), false);
        y += 14 - inspScroll;

        int bottom = inspY + inspH - 48;
        if (inspTab == 0) {
            y = rowNudge(g, "start", "开始", timecode(c.start), inspX, y, inspW, bottom);
            y = rowNudge(g, "length", "时长", timecode(c.length), inspX, y, inspW, bottom);
            if (!c.isText() && !c.isAudio()) {
                y = rowNudge(g, "x", "X", pct(c.x), inspX, y, inspW, bottom);
                y = rowNudge(g, "y", "Y", pct(c.y), inspX, y, inspW, bottom);
                y = rowNudge(g, "w", "宽", pct(c.w), inspX, y, inspW, bottom);
                y = rowNudge(g, "h", "高", pct(c.h), inspX, y, inspW, bottom);
            }
            y = rowNudge(g, "opacity", "透明度", pct(c.opacity), inspX, y, inspW, bottom);
            y = rowNudge(g, "rotation", "旋转", Math.round(c.rotation) + "°", inspX, y, inspW, bottom);
            y = rowCycle(g, "filter", "滤镜", StudioRenderer.filterName(c.filter), inspX, y, inspW, bottom);
            y = rowNudge(g, "corner", "圆角", pct(c.corner), inspX, y, inspW, bottom);
            y = rowCycle(g, "transIn", "入场", transitionName(c.transitionIn), inspX, y, inspW, bottom);
            y = rowCycle(g, "transOut", "出场", transitionName(c.transitionOut), inspX, y, inspW, bottom);
            if (c.isText()) {
                y = rowNudge(g, "font", "字号", String.valueOf(c.fontSize), inspX, y, inspW, bottom);
                y = rowCycle(g, "align", "对齐", c.align == 0 ? "左" : (c.align == 1 ? "中" : "右"), inspX, y, inspW, bottom);
                y = rowCycle(g, "textBg", "底条", c.textBg == 0 ? "无" : (c.textBg == 1 ? "黑条" : "圆角"), inspX, y, inspW, bottom);
                y = rowCycle(g, "textStroke", "描边", c.textStroke == 0 ? "无" : (c.textStroke == 1 ? "描边" : "阴影"), inspX, y, inspW, bottom);
                y = rowCycle(g, "textAnim", "动画", textAnimName(c.textAnim), inspX, y, inspW, bottom);
                if (y < bottom) button(g, "editText", "编辑文字", inspX + 8, y, inspW - 16, 17, editingText);
                y += 20;
            }
        } else if (inspTab == 1) {
            y = rowNudge(g, "volume", "音量", pct(c.volume), inspX, y, inspW, bottom);
            y = rowCycle(g, "mute", "静音", c.muted ? "开" : "关", inspX, y, inspW, bottom);
            y = rowNudge(g, "speed", "速度", String.format(Locale.ROOT, "%.2fx", c.speed), inspX, y, inspW, bottom);
            y = rowNudge(g, "fade", "淡入/出", String.format(Locale.ROOT, "%.1f/%.1f", c.fadeIn, c.fadeOut), inspX, y, inspW, bottom);
            y = rowNudge(g, "transDur", "转场时长", String.format(Locale.ROOT, "%.2fs", c.transitionDur), inspX, y, inspW, bottom);
            y = rowCycle(g, "blend", "混合", blendName(c.blend), inspX, y, inspW, bottom);
        } else if (inspTab == 2) {
            y = rowText(g, "关键帧", (c.keys == null ? 0 : c.keys.size()) + " 个", inspX, y, inspW, bottom, false);
            if (y < bottom) button(g, "keyframe", "＋ 在播放头打关键帧", inspX + 8, y, inspW - 16, 18, false);
            y += 22;
            if (y < bottom) button(g, "clearKeys", "清空关键帧", inspX + 8, y, inspW - 16, 17, false);
            y += 21;
            y = rowNudge(g, "transitionDur", "转场时长", String.format(Locale.ROOT, "%.2fs", c.transitionDur), inspX, y, inspW, bottom);
            y = rowCycle(g, "transIn", "入场", transitionName(c.transitionIn), inspX, y, inspW, bottom);
            y = rowCycle(g, "transOut", "出场", transitionName(c.transitionOut), inspX, y, inspW, bottom);
        }

        int delY = inspY + inspH - 24;
        button(g, "delete", "删除片段", inspX + 8, delY, inspW - 16, 18, false);
    }

    private int rowText(GuiGraphicsExtractor g, String label, String value, int x, int y, int w, int bottom, boolean active) {
        if (y >= inspY + 44 && y <= bottom) {
            g.text(font, label, x + 8, y + 3, active ? greenInk() : inkSoft(), false);
            int vx = x + 52;
            int max = Math.max(3, (w - 60) / 6);
            if (value != null && value.length() > max) value = value.substring(0, max - 1) + "…";
            g.text(font, value == null ? "" : value, vx, y + 3, ink(), false);
        }
        return y + 18;
    }

    private int rowNudge(GuiGraphicsExtractor g, String id, String label, String value, int x, int y, int w, int bottom) {
        if (y >= inspY + 44 && y <= bottom) {
            g.text(font, label, x + 8, y + 4, inkSoft(), false);
            g.text(font, value, x + 52, y + 4, ink(), false);
            button(g, "n:" + id + ":-", "−", x + w - 40, y, 16, 16, false);
            button(g, "n:" + id + ":+", "＋", x + w - 20, y, 16, 16, false);
        }
        return y + 18;
    }

    private int rowCycle(GuiGraphicsExtractor g, String id, String label, String value, int x, int y, int w, int bottom) {
        if (y >= inspY + 44 && y <= bottom) {
            g.text(font, label, x + 8, y + 4, inkSoft(), false);
            g.text(font, value, x + 52, y + 4, ink(), false);
            button(g, "c:" + id, "改", x + w - 40, y, 32, 16, false);
        }
        return y + 18;
    }

    private void drawExportInspector(GuiGraphicsExtractor g, int y) {
        g.text(font, "导出设置", inspX + 10, y, ink(), false);
        y += 18;
        y = rowText(g, "画布", exW + "×" + exH, inspX, y, inspW, inspY + inspH - 44, false);
        if (y < inspY + inspH - 44) {
            button(g, "exres720", "720P", inspX + 8, y, (inspW - 20) / 3, 17, exW == 1280);
            button(g, "exres1080", "1080P", inspX + 10 + (inspW - 20) / 3, y, (inspW - 20) / 3, 17, exW == 1920);
            button(g, "exres2k", "2K", inspX + 12 + (inspW - 20) / 3 * 2, y, (inspW - 20) / 3, 17, exW == 2560);
        }
        y += 21;
        y = rowText(g, "帧率", exFps + " fps", inspX, y, inspW, inspY + inspH - 44, false);
        if (y < inspY + inspH - 44) {
            button(g, "exfps24", "24", inspX + 8, y, (inspW - 20) / 3, 17, exFps == 24);
            button(g, "exfps30", "30", inspX + 10 + (inspW - 20) / 3, y, (inspW - 20) / 3, 17, exFps == 30);
            button(g, "exfps60", "60", inspX + 12 + (inspW - 20) / 3 * 2, y, (inspW - 20) / 3, 17, exFps == 60);
        }
        y += 21;
        y = rowText(g, "质量", exQuality == 0 ? "流畅" : (exQuality == 1 ? "标准" : "高清"), inspX, y, inspW, inspY + inspH - 44, false);
        if (y < inspY + inspH - 44) {
            button(g, "exq0", "流畅", inspX + 8, y, (inspW - 20) / 3, 17, exQuality == 0);
            button(g, "exq1", "标准", inspX + 10 + (inspW - 20) / 3, y, (inspW - 20) / 3, 17, exQuality == 1);
            button(g, "exq2", "高清", inspX + 12 + (inspW - 20) / 3 * 2, y, (inspW - 20) / 3, 17, exQuality == 2);
        }
        y += 21;
        y = rowText(g, "区间", timecode(rangeStart()) + " - " + timecode(rangeEnd()), inspX, y, inspW, inspY + inspH - 44, false);
        if (y < inspY + inspH - 44) {
            button(g, "exin", "入点", inspX + 8, y, (inspW - 20) / 3, 17, false);
            button(g, "exout", "出点", inspX + 10 + (inspW - 20) / 3, y, (inspW - 20) / 3, 17, false);
            button(g, "exreset", "全片", inspX + 12 + (inspW - 20) / 3 * 2, y, (inspW - 20) / 3, 17, false);
        }
        int by = inspY + inspH - 44;
        button(g, "exportNow", "导出 MP4", inspX + 8, by, inspW - 16, 20, exporting);
        g.text(font, "音频会另存同名 WAV", inspX + 10, by + 24, inkMuted(), false);
    }

    // ---------------------------------------------------------------- 时间线

    private List<StudioProject.Media> mediaForTrack(int track) {
        return project.media;
    }

    private double visibleSpan() {
        double full = Math.max(8, project.end());
        double s = full / Math.max(0.25, zoom);
        return Math.max(2, Math.min(full, s));
    }

    private double maxScroll() {
        return Math.max(0, project.end() - visibleSpan());
    }

    private void clampScroll() {
        scroll = Math.max(0, Math.min(maxScroll(), scroll));
    }

    private double timeAt(double x) {
        return scroll + (x - rulerX) / Math.max(1.0, rulerW) * visibleSpan();
    }

    private int xAt(double t) {
        return rulerX + (int) Math.round((t - scroll) / visibleSpan() * rulerW);
    }

    private void drawTimeline(GuiGraphicsExtractor g) {
        Paint.roundRect(g, timeX, timeY, timeW, timeH, 10, pick(0xA00B171B, 0xFFEFF4F1));
        clampScroll();
        double span = visibleSpan();

        int tbY = timeY + 4;
        int tbX = timeX + 6;
        int tbW = Math.max(22, (timeW - 12 - 8 * 3) / 9);
        button(g, "undo", "撤销", tbX, tbY, tbW, 18, false);
        button(g, "redo", "重做", tbX + tbW + 3, tbY, tbW, 18, false);
        button(g, "split", "分割", tbX + (tbW + 3) * 2, tbY, tbW, 18, false);
        button(g, "ripple", "波纹", tbX + (tbW + 3) * 3, tbY, tbW, 18, false);
        button(g, "duplicate", "复制", tbX + (tbW + 3) * 4, tbY, tbW, 18, false);
        button(g, "snap", snap ? "吸附" : "自由", tbX + (tbW + 3) * 5, tbY, tbW, 18, snap);
        iconButton(g, "zoomOut", "minus", tbX + (tbW + 3) * 6, tbY, tbW, 18, false);
        iconButton(g, "zoomIn", "plus", tbX + (tbW + 3) * 7, tbY, tbW, 18, false);
        button(g, "fit", "适配", tbX + (tbW + 3) * 8, tbY, tbW, 18, false);

        // 标尺
        g.fill(rulerX, rulerY + rulerH - 1, rulerX + rulerW, rulerY + rulerH,
                Paint.withAlpha(pick(0x8AA096, 0xA8B2AD), Theme.mixAlpha(0x38, 0x46)));
        double step = niceStep(span);
        for (double s = Math.ceil(scroll / step) * step; s <= scroll + span + 0.0001; s += step) {
            int x = xAt(s);
            if (x < rulerX - 1 || x > rulerX + rulerW) continue;
            g.fill(x, rulerY + rulerH - 5, x + 1, rulerY + rulerH - 1,
                    Paint.withAlpha(pick(0x8AA096, 0xA8B2AD), Theme.mixAlpha(0x66, 0x70)));
            String label = step >= 1 ? Math.round(s) + "s" : String.format(Locale.ROOT, "%.1fs", s);
            g.text(font, label, x + 2, rulerY + 3, inkMuted(), false);
        }
        String z = Math.round(zoom * 100) + "%";
        int zw = font.width(z);
        if (rulerW > 240 && timeH > 150) g.text(font, z, timeX + timeW - 8 - zw, rulerY + 3, inkMuted(), false);

        // 轨道头
        for (int t = 0; t < StudioProject.TRACK_COUNT; t++) {
            int y = trackTop + t * trackH;
            int bg = t == selectedTrack ? 0x224FE0A0
                    : Paint.withAlpha(pick(0x000000, 0x17211D), Theme.mixAlpha(0x12, 0x0E));
            g.fill(timeX + 2, y, timeX + 48, y + trackH, bg);
            g.text(font, StudioProject.TRACK_NAMES[t], timeX + 5, y + (trackH - 8) / 2 + 1,
                    t == selectedTrack ? greenInk() : inkMuted(), false);
            int mx = timeX + 49 - 18;
            g.text(font, project.trackMute[t] ? "M" : "·", mx, y + (trackH - 8) / 2 + 1,
                    project.trackMute[t] ? 0xFFFF8C8C : inkMuted(), false);
            g.text(font, project.trackLock[t] ? "L" : "·", mx + 9, y + (trackH - 8) / 2 + 1,
                    project.trackLock[t] ? 0xFFE0B36A : inkMuted(), false);
            hit("trackMute:" + t, mx, y, 9, trackH);
            hit("trackLock:" + t, mx + 9, y, 9, trackH);
            hit("trackSel:" + t, timeX + 2, y, 46, trackH);
            g.fill(rulerX, y + trackH - 1, rulerX + rulerW, y + trackH,
                    Paint.withAlpha(pick(0x8AA096, 0xA8B2AD), Theme.mixAlpha(0x1A, 0x24)));
        }

        // 背景命中必须先登记，片段/裁剪手柄后登记，反向命中时才能优先拿到手柄
        hit("ruler", rulerX, rulerY, rulerW, trackH * StudioProject.TRACK_COUNT + rulerH);
        hit("timeline", rulerX, rulerY, rulerW, trackH * StudioProject.TRACK_COUNT + rulerH);

        // 片段
        for (StudioProject.Clip c : project.clips) {
            if (c == null) continue;
            int t = Math.max(0, Math.min(StudioProject.TRACK_COUNT - 1, c.track));
            int y = trackTop + t * trackH + 2;
            int h = Math.max(8, trackH - 4);
            int x1 = xAt(c.start);
            int x2 = xAt(c.start + c.length);
            if (x2 < rulerX || x1 > rulerX + rulerW) continue;
            x1 = Math.max(rulerX, x1);
            x2 = Math.min(rulerX + rulerW, x2);
            int w = Math.max(2, x2 - x1);
            boolean sel = c == selectedClip;
            int bg = clipColor(c, sel);
            Paint.roundRect(g, x1, y, w, h, 4, bg);
            if (sel) Paint.stroke(g, x1, y, w, h, 4, 0xDDFFFFFF);

            StudioProject.Media m = project.findMedia(c.mediaId);
            if (m != null && !c.isText() && w > 18) {
                Identifier tid = thumbTexture(m);
                if (tid != null) {
                    g.blit(tid, x1 + 1, y + 1, x2 - 1, y + h - 1, 0f, 1f, 0f, 1f);
                    g.fill(x1, y, x2, y + h, 0x66000000);
                }
            }
            if (c.isAudio() && m != null && w > 20) {
                int[] wave = StudioMedia.waveform(m, Math.max(4, Math.min(48, w / 3)));
                if (wave != null) {
                    int stepX = Math.max(1, w / wave.length);
                    for (int i = 0; i < wave.length; i++) {
                        int bx = x1 + i * w / wave.length;
                        int bh = Math.max(1, (h - 4) * wave[i] / 100);
                        g.fill(bx, y + h - 1 - bh, bx + stepX, y + h - 1, 0xAAFFD08A);
                    }
                }
            }
            String label = c.isText() ? (c.text == null || c.text.isBlank() ? "字幕" : c.text)
                    : (m == null ? "素材" : m.name);
            if (w > 26) {
                int max = Math.max(1, (w - 8) / 6);
                if (label.length() > max) label = label.substring(0, max - 1) + "…";
                g.text(font, label, x1 + 4, y + (h - 8) / 2 + 1, 0xFFFFFFFF, false);
            }
            if (sel && w > 8) {
                g.fill(x1, y, x1 + 3, y + h, 0xFFEFFFFF);
                g.fill(x2 - 3, y, x2, y + h, 0xFFEFFFFF);
            }
            hit("clip:" + c.id, x1, y, w, h);
            hit("trimL:" + c.id, x1, y, 6, h);
            hit("trimR:" + c.id, x2 - 6, y, 6, h);
        }

        for (StudioProject.Cam cam : project.camera) {
            int y = trackTop + StudioProject.TRACK_CAM * trackH + trackH / 2;
            int x = xAt(cam.t);
            if (x < rulerX || x > rulerX + rulerW) continue;
            g.fill(x - 3, y - 3, x + 3, y + 3, 0xFFE0B36A);
        }

        int px = xAt(playhead);
        if (px >= rulerX - 2 && px <= rulerX + rulerW + 2) {
            g.fill(px, rulerY - 2, px + 1, timeY + timeH - 4, 0xFF4FE0A0);
            g.fill(px - 3, rulerY - 6, px + 4, rulerY - 1, 0xFF4FE0A0);
        }
        // 底部快捷键提示会压到音频轨，时间线高度足够时也不再重复占位。
    }

    private int clipColor(StudioProject.Clip c, boolean sel) {
        if (sel) return c.isText() ? 0xCC7A65D8 : (c.isAudio() ? 0xCCB57C3E : 0xCC4FE0A0);
        return switch (c.track) {
            case StudioProject.TRACK_V2 -> 0xAA3D6E9F;
            case StudioProject.TRACK_TEXT -> 0xAA6B4FB0;
            case StudioProject.TRACK_CAM -> 0xAA6A6A6A;
            case StudioProject.TRACK_AUDIO -> 0xAA8A5A2A;
            default -> 0xAA3D8F68;
        };
    }

    private double niceStep(double span) {
        double target = span / Math.max(1, rulerW) * 62;
        double[] steps = {0.1, 0.25, 0.5, 1, 2, 5, 10, 15, 30, 60};
        for (double s : steps) if (s >= target) return s;
        return 60;
    }

    // ---------------------------------------------------------------- 导出弹层

    private void drawToast(GuiGraphicsExtractor g) {
        if (exporting) {
            int w = 260, h = 44;
            int x = (width - w) / 2, y = (height - h) / 2;
            Paint.roundRect(g, x, y, w, h, 10,
                    Paint.withAlpha(pick(0x0A1418, 0xFFFFFF), Theme.mixAlpha(0xF0, 0xFF)));
            Paint.stroke(g, x, y, w, h, 10, 0x554FE0A0);
            g.text(font, "正在导出 " + (int) (exportProgress * 100) + "%", x + 12, y + 8, ink(), false);
            g.fill(x + 12, y + 28, x + w - 12, y + 32,
                    Paint.withAlpha(pick(0x8AA096, 0xA8B2AD), Theme.mixAlpha(0x38, 0x46)));
            g.fill(x + 12, y + 28, x + 12 + (int) ((w - 24) * exportProgress), y + 32, 0xFF4FE0A0);
            return;
        }
        if (importing) {
            int w = 220, h = 26;
            int x = (width - w) / 2, y = height - 62;
            Paint.roundRect(g, x, y, w, h, 8,
                    Paint.withAlpha(pick(0x0A1418, 0xFFFFFF), Theme.mixAlpha(0xE0, 0xFF)));
            g.text(font, "正在导入外部素材…", x + 12, y + 9, ink(), false);
            return;
        }
        if (!notice.isEmpty() && Util.getMillis() - noticeAt < 5000) {
            int w = font.width(notice) + 24;
            int x = Math.max(8, (width - w) / 2), y = height - 42;
            Paint.roundRect(g, x, y, w, 22, 8,
                    Paint.withAlpha(pick(0x0A1418, 0xFFFFFF), Theme.mixAlpha(0xE0, 0xFF)));
            g.text(font, notice, x + 12, y + 7, pick(0xFFD98A, 0x8A5A00), false);
        }
    }

    private void drawExportModal(GuiGraphicsExtractor g) {
        int mw = Math.min(340, width - 40);
        int mh = Math.min(252, height - 40);
        int x = (width - mw) / 2;
        int y = (height - mh) / 2;
        Paint.shadow(g, x, y, mw, mh, 12, 180);
        Paint.roundRect(g, x, y, mw, mh, 12,
                Paint.withAlpha(pick(0x081317, 0xFFFFFF), Theme.mixAlpha(0xF0, 0xFF)));
        Paint.stroke(g, x, y, mw, mh, 12, 0x774FE0A0);
        g.text(font, "导出设置", x + 14, y + 10, ink(), false);
        g.text(font, StudioFfmpeg.ready() ? "MP4 · H.264 + AAC" : "MP4 · H.264",
                x + mw - 14 - font.width(StudioFfmpeg.ready() ? "MP4 · H.264 + AAC" : "MP4 · H.264"),
                y + 10, inkMuted(), false);

        int yy = y + 30;
        g.text(font, "画布", x + 14, yy + 4, inkSoft(), false);
        int bw = Math.max(44, (mw - 62 - 14 - 8) / 3);
        int cw = Math.max(44, (mw - 62 - 14 - 4 * 3) / 4);
        String[] res = {"720P", "1080P", "2K", "4K"};
        int[] rw = {1280, 1920, 2560, 3840};
        for (int i = 0; i < 4; i++) {
            button(g, "mres:" + i, res[i], x + 62 + i * (cw + 4), yy, cw, 18, exW == rw[i]);
        }
        yy += 24;
        g.text(font, "帧率", x + 14, yy + 4, inkSoft(), false);
        int[] fps = {24, 30, 60};
        for (int i = 0; i < 3; i++) {
            button(g, "mfps:" + i, String.valueOf(fps[i]), x + 62 + i * (bw + 4), yy, bw, 18, exFps == fps[i]);
        }
        yy += 24;
        g.text(font, "质量", x + 14, yy + 4, inkSoft(), false);
        String[] q = {"流畅", "标准", "高清"};
        for (int i = 0; i < 3; i++) {
            button(g, "mq:" + i, q[i], x + 62 + i * (bw + 4), yy, bw, 18, exQuality == i);
        }
        yy += 26;
        g.text(font, "范围", x + 14, yy + 4, inkSoft(), false);
        g.text(font, timecode(rangeStart()) + "  →  " + timecode(rangeEnd()), x + 62, yy + 4, ink(), false);
        yy += 20;
        button(g, "min", "入点=播放头", x + 62, yy, bw, 17, false);
        button(g, "mout", "出点=播放头", x + 62 + bw + 4, yy, bw, 17, false);
        button(g, "mreset", "全片", x + 62 + (bw + 4) * 2, yy, bw, 17, false);

        yy += 22;
        g.text(font, "FFmpeg", x + 14, yy + 4, inkSoft(), false);
        String ffLabel = StudioFfmpeg.ready() ? "已连接 " + StudioFfmpeg.version() : "选择 ffmpeg 文件夹";
        button(g, "mff", ffLabel, x + 62, yy, mw - 76, 18, StudioFfmpeg.ready());

        int by = y + mh - 34;
        button(g, "mclose", "取消", x + 14, by, 64, 22, false);
        button(g, "mstart", "开始导出", x + 82, by, mw - 96, 22, false);
        g.text(font, StudioFfmpeg.ready() ? "音频合入 MP4 · 支持 AV1/WebM" : "未连接 ffmpeg：仅画面 + 同名 WAV",
                x + 14, y + mh - 50, StudioFfmpeg.ready() ? greenInk() : 0xFF806A5A, false);
    }

    // ---------------------------------------------------------------- 命中与交互

    private int button(GuiGraphicsExtractor g, String id, String label, int x, int y, int w, int h, boolean active) {
        int bg = active ? 0xCC4FE0A0 : pick(0x55203035, 0xFFDDE7E2);
        Paint.roundRect(g, x, y, w, h, 6, bg);
        Paint.stroke(g, x, y, w, h, 6, edge(active));
        int max = Math.max(1, (w - 6) / 6);
        String text = label;
        if (text.length() > max) text = text.substring(0, Math.max(1, max - 1)) + "…";
        g.text(font, text, x + (w - font.width(text)) / 2, y + (h - 8) / 2 + 1,
                active ? 0xFF081412 : ink(), false);
        hit(id, x, y, w, h);
        return y + h + 4;
    }

    /** 浅色模式按钮描边用中性灰，不再用近黑的深绿。 */
    private int edge(boolean active) {
        if (active) return 0x884FE0A0;
        return Paint.withAlpha(pick(0x7E948B, 0x98A29D), Theme.mixAlpha(0x36, 0x4A));
    }

    /** 自绘 8×8 图标，不依赖 emoji 字体。 */
    private void iconButton(GuiGraphicsExtractor g, String id, String icon, int x, int y, int w, int h, boolean active) {
        Paint.roundRect(g, x, y, w, h, 6, active ? 0xCC4FE0A0 : pick(0x55203035, 0xFFDDE7E2));
        Paint.stroke(g, x, y, w, h, 6, edge(active));
        int color = active ? 0xFF081412 : ink();
        drawIcon(g, icon, x + (w - 8) / 2, y + (h - 8) / 2, color);
        hit(id, x, y, w, h);
    }

    private void drawIcon(GuiGraphicsExtractor g, String icon, int x, int y, int color) {
        switch (icon) {
            case "play" -> {
                int[] widths = {1, 2, 3, 4, 4, 3, 2, 1};
                for (int i = 0; i < 8; i++) g.fill(x, y + i, x + widths[i], y + i + 1, color);
            }
            case "pause" -> {
                g.fill(x + 1, y, x + 3, y + 8, color);
                g.fill(x + 5, y, x + 7, y + 8, color);
            }
            case "prev", "next" -> {
                boolean next = "next".equals(icon);
                int[] widths = {1, 2, 3, 4, 4, 3, 2, 1};
                for (int i = 0; i < 8; i++) {
                    if (next) g.fill(x, y + i, x + widths[i], y + i + 1, color);
                    else g.fill(x + 8 - widths[i], y + i, x + 8, y + i + 1, color);
                }
            }
            case "home" -> {
                g.fill(x, y, x + 1, y + 8, color);
                int[] widths = {1, 2, 3, 4, 4, 3, 2, 1};
                for (int i = 0; i < 8; i++) g.fill(x + 7 - widths[i], y + i, x + 7, y + i + 1, color);
            }
            case "end" -> {
                int[] widths = {1, 2, 3, 4, 4, 3, 2, 1};
                for (int i = 0; i < 8; i++) g.fill(x, y + i, x + widths[i], y + i + 1, color);
                g.fill(x + 7, y, x + 8, y + 8, color);
            }
            case "plus" -> {
                g.fill(x + 3, y, x + 5, y + 8, color);
                g.fill(x, y + 3, x + 8, y + 5, color);
            }
            case "minus" -> g.fill(x, y + 3, x + 8, y + 5, color);
            default -> {
            }
        }
    }

    private void hit(String id, int x, int y, int w, int h) {
        hits.put(id, new int[]{x, y, w, h});
    }

    private String hitAt(double x, double y) {
        List<Map.Entry<String, int[]>> list = new ArrayList<>(hits.entrySet());
        for (int i = list.size() - 1; i >= 0; i--) {
            int[] r = list.get(i).getValue();
            if (x >= r[0] && x <= r[0] + r[2] && y >= r[1] && y <= r[1] + r[3]) return list.get(i).getKey();
        }
        return null;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!Clicks.isLeft(event)) return super.mouseClicked(event, doubleClick);
        String hit = hitAt(event.x(), event.y());
        if (pickMode != 0) {
            if (hit != null) pickerClick(hit, doubleClick);
            return true;
        }
        if (hit == null) return super.mouseClicked(event, doubleClick);

        if (hit.startsWith("asset:")) {
            selectedMedia = project.findMedia(hit.substring(6));
            if (selectedMedia != null && "audio".equals(selectedMedia.type)) inspTab = 1;
            inspScroll = 0;
            dirty = true;
            if (doubleClick && selectedMedia != null) {
                addMediaClip(selectedMedia.type.equals("audio") ? StudioProject.TRACK_AUDIO : selectedTrack);
            }
            return true;
        }
        if (hit.startsWith("clip:") || hit.startsWith("trimL:") || hit.startsWith("trimR:")) {
            String id = hit.substring(hit.indexOf(':') + 1);
            selectedClip = project.findClip(id);
            if (selectedClip == null) return true;
            selectedTrack = selectedClip.track;
            inspTab = selectedClip.isAudio() ? 1 : 0;
            inspScroll = 0;
            pushHistory();
            dragClip = selectedClip;
            dragStartX = event.x();
            dragStartT = selectedClip.start;
            dragStartLength = selectedClip.length;
            dragStartSrc = selectedClip.srcIn;
            dragStartTrack = selectedClip.track;
            dragMode = hit.startsWith("trimL:") ? 3 : (hit.startsWith("trimR:") ? 4 : 2);
            if (doubleClick && selectedClip.isText()) editingText = true;
            dirty = true;
            return true;
        }
        if (hit.startsWith("n:")) {
            nudge(hit);
            dirty = true;
            saveSoon();
            return true;
        }
        if (hit.startsWith("c:")) {
            cycle(hit.substring(2));
            dirty = true;
            saveSoon();
            return true;
        }
        if (hit.startsWith("itab:")) {
            inspTab = Integer.parseInt(hit.substring(5));
            inspScroll = 0;
            return true;
        }
        if (hit.startsWith("binTab:")) {
            binTab = Integer.parseInt(hit.substring(7));
            binScroll = 0;
            return true;
        }
        if (hit.startsWith("trackMute:")) {
            int t = Integer.parseInt(hit.substring(10));
            project.trackMute[t] = !project.trackMute[t];
            pushHistory();
            dirty = true;
            saveSoon();
            return true;
        }
        if (hit.startsWith("trackLock:")) {
            int t = Integer.parseInt(hit.substring(10));
            project.trackLock[t] = !project.trackLock[t];
            pushHistory();
            dirty = true;
            saveSoon();
            return true;
        }
        if (hit.startsWith("trackSel:")) {
            selectedTrack = Integer.parseInt(hit.substring(9));
            return true;
        }

        switch (hit) {
            case "back" -> onClose();
            case "import" -> pickFile();
            case "export" -> openExport();
            case "save" -> save();
            case "new" -> newProject();
            case "open" -> pickProject();
            case "play" -> togglePlay();
            case "spd:1" -> setPreviewSpeed(1);
            case "spd:2" -> setPreviewSpeed(2);
            case "spd:3" -> setPreviewSpeed(3);
            case "spd:4" -> setPreviewSpeed(4);
            case "home" -> seek(0);
            case "end" -> seek(project.end());
            case "prev" -> seek(playhead - 1.0 / Math.max(1, project.fps));
            case "next" -> seek(playhead + 1.0 / Math.max(1, project.fps));
            case "addV1" -> addMediaClip(StudioProject.TRACK_V1);
            case "addV2" -> addMediaClip(StudioProject.TRACK_V2);
            case "addAudio" -> addMediaClip(StudioProject.TRACK_AUDIO);
            case "addText" -> addTextClip();
            case "editText" -> editingText = true;
            case "delete" -> rippleDelete(selectedClip);
            case "undo" -> undo();
            case "redo" -> redo();
            case "split" -> splitAtPlayhead();
            case "ripple" -> rippleDelete(selectedClip);
            case "duplicate" -> duplicate();
            case "snap" -> {
                snap = !snap;
                dirty = true;
            }
            case "zoomIn" -> setZoom(zoom * 1.35, playhead);
            case "zoomOut" -> setZoom(zoom / 1.35, playhead);
            case "fit" -> {
                zoom = 1;
                scroll = 0;
                dirty = true;
            }
            case "keyframe" -> addKeyframe();
            case "clearKeys" -> {
                if (selectedClip != null) {
                    pushHistory();
                    selectedClip.keys.clear();
                    dirty = true;
                }
            }
            case "exres720" -> setExportPreset(1280);
            case "exres1080" -> setExportPreset(1920);
            case "exres2k" -> setExportPreset(2560);
            case "exres4k" -> setExportPreset(3840);
            case "exfps24" -> exFps = 24;
            case "exfps30" -> exFps = 30;
            case "exfps60" -> exFps = 60;
            case "exq0" -> exQuality = 0;
            case "exq1" -> exQuality = 1;
            case "exq2" -> exQuality = 2;
            case "exin" -> exIn = playhead;
            case "exout" -> exOut = playhead;
            case "exreset" -> {
                exIn = 0;
                exOut = 0;
            }
            case "exportNow" -> startExport();
            case "mres:0" -> setExportPreset(1280);
            case "mres:1" -> setExportPreset(1920);
            case "mres:2" -> setExportPreset(2560);
            case "mres:3" -> setExportPreset(3840);
            case "mfps:0" -> exFps = 24;
            case "mfps:1" -> exFps = 30;
            case "mfps:2" -> exFps = 60;
            case "mq:0" -> exQuality = 0;
            case "mq:1" -> exQuality = 1;
            case "mq:2" -> exQuality = 2;
            case "min" -> exIn = playhead;
            case "mout" -> exOut = playhead;
            case "mreset" -> {
                exIn = 0;
                exOut = 0;
            }
            case "mclose" -> showExport = false;
            case "mff" -> pickFfmpegDir();
            case "mstart" -> startExport();
            case "ruler", "timeline" -> {
                if (playing) stopPlayback();
                playhead = clampTime(timeAt(event.x()));
                dragMode = 1;
                dragStartX = event.x();
                dirty = true;
            }
            default -> {
            }
        }
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (dragMode == 1) {
            playhead = clampTime(timeAt(event.x()));
            dirty = true;
            return true;
        }
        if (dragClip == null) return super.mouseDragged(event, dragX, dragY);
        double dt = (event.x() - dragStartX) / Math.max(1.0, rulerW) * visibleSpan();
        if (dragMode == 2) {
            double ns = Math.max(0, dragStartT + dt);
            if (snap) ns = snapTime(ns, dragClip);
            dragClip.start = ns;
            int nt = trackAt(event.y());
            if (nt >= 0 && canMoveTo(dragClip, nt)) {
                dragClip.track = nt;
                selectedTrack = nt;
            }
        } else if (dragMode == 3) {
            double ns = Math.max(0, Math.min(dragStartT + dragStartLength - 0.2, dragStartT + dt));
            if (snap) ns = snapTime(ns, dragClip);
            double d = ns - dragStartT;
            dragClip.start = ns;
            dragClip.length = Math.max(0.2, dragStartLength - d);
            if (!dragClip.isText()) dragClip.srcIn = Math.max(0, dragStartSrc + d * dragClip.speed);
        } else if (dragMode == 4) {
            double nl = Math.max(0.2, dragStartLength + dt);
            if (snap) nl = snapTime(dragStartT + nl, dragClip) - dragStartT;
            dragClip.length = Math.max(0.2, nl);
        }
        dirty = true;
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (dragClip != null && dragMode >= 2) {
            resolveOverlap(dragClip);
            dragClip.fix();
            project.duration = Math.max(project.duration, dragClip.start + dragClip.length);
            saveSoon();
        }
        dragMode = 0;
        dragClip = null;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (pickMode != 0) {
            int rows = pickerRows();
            int max = Math.max(0, pickItems.size() - rows);
            pickScroll = Math.max(0, Math.min(max, pickScroll - (int) Math.round(scrollY * 3)));
            return true;
        }
        if (showExport) return true;
        if (inRect(mouseX, mouseY, binX, binY, binW, binH)) {
            binScroll = Math.max(0, binScroll - (int) Math.round(scrollY * 2));
            return true;
        }
        if (inRect(mouseX, mouseY, inspX, inspY, inspW, inspH)) {
            inspScroll = Math.max(0, Math.min(420, inspScroll - (int) Math.round(scrollY * 18)));
            return true;
        }
        if (inRect(mouseX, mouseY, timeX, timeY, timeW, timeH)) {
            if (Math.abs(scrollX) > Math.abs(scrollY)) {
                scroll += scrollX * visibleSpan() * 0.15;
                clampScroll();
                dirty = true;
            } else {
                double t = clampTime(timeAt(mouseX));
                setZoom(scrollY > 0 ? zoom / 1.18 : zoom * 1.18, t);
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        int mods = event.modifiers();
        boolean ctrl = (mods & 2) != 0 || Clicks.ctrlHeld();
        boolean shift = (mods & 1) != 0 || Clicks.shiftHeld();
        if (key == 256) {
            if (pickMode != 0) {
                pickMode = 0;
                pickSelected.clear();
                return true;
            }
            if (showExport) {
                showExport = false;
                return true;
            }
            if (editingText) {
                editingText = false;
                return true;
            }
            onClose();
            return true;
        }
        if (editingText) {
            if (selectedClip != null && selectedClip.isText()) {
                if (key == 259) {
                    String s = selectedClip.text == null ? "" : selectedClip.text;
                    if (!s.isEmpty()) selectedClip.text = s.substring(0, s.length() - 1);
                    dirty = true;
                    return true;
                }
                if (key == 257 || key == 335) {
                    editingText = false;
                    return true;
                }
            }
            return true;
        }
        if (ctrl && key == 90) {
            if (shift) redo();
            else undo();
            return true;
        }
        if (ctrl && key == 89) {
            redo();
            return true;
        }
        if (ctrl && key == 67) {
            copy();
            return true;
        }
        if (ctrl && key == 86) {
            paste();
            return true;
        }
        if (ctrl && key == 83) {
            save();
            return true;
        }
        if (key == 32) {
            togglePlay();
            return true;
        }
        if (key == 66) {
            splitAtPlayhead();
            return true;
        }
        if (key == 261 && shift) {
            if (selectedClip != null) {
                pushHistory();
                project.clips.remove(selectedClip);
                selectedClip = null;
                dirty = true;
            }
            return true;
        }
        if (key == 261) {
            rippleDelete(selectedClip);
            return true;
        }
        if (key == 263 || key == 262) {
            double d = shift ? 1.0 : 1.0 / Math.max(1, project.fps);
            seek(playhead + (key == 262 ? d : -d));
            return true;
        }
        if (key == 268) {
            seek(0);
            return true;
        }
        if (key == 269) {
            seek(project.end());
            return true;
        }
        if (key == 61 || key == 334) {
            setZoom(zoom * 1.25, playhead);
            return true;
        }
        if (key == 45 || key == 333) {
            setZoom(zoom / 1.25, playhead);
            return true;
        }
        if (key == 84) {
            addTextClip();
            return true;
        }
        if (key == 73) {
            pickFile();
            return true;
        }
        if (key == 83) {
            save();
            return true;
        }
        if (key == 77 && selectedClip != null) {
            pushHistory();
            selectedClip.muted = !selectedClip.muted;
            dirty = true;
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean wantsTextInput() {
        return editingText;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (editingText && selectedClip != null && selectedClip.isText()) {
            String c = event.codepointAsString();
            if (c == null || c.isEmpty()) return true;
            String s = selectedClip.text == null ? "" : selectedClip.text;
            if (s.length() < 160) {
                selectedClip.text = s + c;
                dirty = true;
            }
            return true;
        }
        return super.charTyped(event);
    }

    @Override
    public void onFilesDrop(List<Path> files) {
        if (!files.isEmpty()) importPaths(files);
    }

    @Override
    public void onClose() {
        stopPlayback();
        project.save();
        if (previewTex != null && previewId != null) {
            try {
                Minecraft.getInstance().getTextureManager().release(previewId);
            } catch (Throwable ignored) {
            }
            previewTex = null;
        }
        for (Identifier id : thumbIds) {
            try {
                Minecraft.getInstance().getTextureManager().release(id);
            } catch (Throwable ignored) {
            }
        }
        thumbIds.clear();
        thumbs.clear();
        Minecraft.getInstance().setScreenAndShow(parent);
    }

    // ---------------------------------------------------------------- 编辑动作

    private boolean inRect(double x, double y, int rx, int ry, int rw, int rh) {
        return x >= rx && x <= rx + rw && y >= ry && y <= ry + rh;
    }

    private double clampTime(double t) {
        return Math.max(0, Math.min(project.end(), t));
    }

    private int trackAt(double y) {
        if (y < trackTop || y > trackTop + trackH * StudioProject.TRACK_COUNT) return -1;
        return (int) ((y - trackTop) / Math.max(1, trackH));
    }

    private boolean canMoveTo(StudioProject.Clip c, int track) {
        if (track < 0 || track >= StudioProject.TRACK_COUNT) return false;
        if (project.trackLock[track]) return false;
        if (c.isText()) return track == StudioProject.TRACK_TEXT;
        if (c.isAudio()) return track == StudioProject.TRACK_AUDIO;
        return track == StudioProject.TRACK_V1 || track == StudioProject.TRACK_V2;
    }

    private double snapTime(double t, StudioProject.Clip except) {
        double threshold = Math.max(0.04, visibleSpan() / Math.max(1, rulerW) * 7);
        double best = t;
        double bestD = threshold + 1;
        double[] points = {0, playhead};
        for (StudioProject.Clip c : project.clips) {
            if (c == except) continue;
            points = append(points, c.start, c.start + c.length);
        }
        for (double p : points) {
            double d = Math.abs(t - p);
            if (d < bestD) {
                bestD = d;
                best = p;
            }
        }
        return best;
    }

    private double[] append(double[] a, double x, double y) {
        double[] b = new double[a.length + 2];
        System.arraycopy(a, 0, b, 0, a.length);
        b[a.length] = x;
        b[a.length + 1] = y;
        return b;
    }

    private void resolveOverlap(StudioProject.Clip c) {
        if (c == null) return;
        for (int i = 0; i < 6; i++) {
            boolean moved = false;
            for (StudioProject.Clip o : project.clips) {
                if (o == c || o.track != c.track) continue;
                if (c.start < o.start + o.length - 0.02 && c.start + c.length > o.start + 0.02) {
                    if (c.start < o.start) c.start = o.start + o.length;
                    else c.start = Math.max(0, o.start - c.length);
                    moved = true;
                }
            }
            if (!moved) break;
        }
        c.fix();
    }

    private void setZoom(double z, double anchor) {
        double old = visibleSpan();
        zoom = Math.max(0.5, Math.min(12, z));
        clampZoom();
        double now = visibleSpan();
        // 让 anchor 在屏幕上保持不动
        double anchorX = (anchor - scroll) / old;
        scroll = anchor - anchorX * now;
        clampScroll();
        dirty = true;
    }

    private void clampZoom() {
        double full = Math.max(8, project.end());
        if (full <= 2) zoom = 1;
    }

    private void addMediaClip(int track) {
        if (selectedMedia == null) {
            notice("先在媒体库选一个素材");
            return;
        }
        StudioProject.Media m = selectedMedia;
        int target;
        if ("audio".equals(m.type)) target = StudioProject.TRACK_AUDIO;
        else if (track == StudioProject.TRACK_AUDIO) target = StudioProject.TRACK_V1;
        else if (track == StudioProject.TRACK_CAM) target = StudioProject.TRACK_V1;
        else target = track;
        if (target < 0 || target >= StudioProject.TRACK_COUNT) target = StudioProject.TRACK_V1;
        if (project.trackLock[target]) {
            notice("该轨道已锁定");
            return;
        }
        pushHistory();
        StudioProject.Clip c = new StudioProject.Clip();
        c.mediaId = m.id;
        c.track = target;
        c.start = playhead;
        c.length = Math.max(0.5, m.duration);
        if ("image".equals(m.type)) c.length = 5;
        fitClip(c, m);
        c.fix();
        project.clips.add(c);
        selectedClip = c;
        selectedTrack = target;
        project.duration = Math.max(project.duration, c.start + c.length);
        dirty = true;
        saveSoon();
    }

    private void fitClip(StudioProject.Clip c, StudioProject.Media m) {
        double canvas = Math.max(0.1, project.width / (double) Math.max(1, project.height));
        double media = Math.max(0.01, m.width / (double) Math.max(1, m.height));
        if (media >= canvas) {
            c.w = 1;
            c.h = canvas / media;
            c.x = 0;
            c.y = (1 - c.h) / 2;
        } else {
            c.h = 1;
            c.w = media / canvas;
            c.y = 0;
            c.x = (1 - c.w) / 2;
        }
    }

    private void addTextClip() {
        pushHistory();
        StudioProject.Clip c = new StudioProject.Clip();
        c.track = StudioProject.TRACK_TEXT;
        c.mediaId = "";
        c.start = playhead;
        c.length = 4;
        c.x = 0.08;
        c.y = 0.72;
        c.w = 0.84;
        c.h = 0.18;
        c.text = "双击输入字幕";
        c.fontSize = 46;
        c.align = 1;
        c.textBg = 0;
        c.textStroke = 2;
        c.fix();
        project.clips.add(c);
        selectedClip = c;
        selectedTrack = StudioProject.TRACK_TEXT;
        inspTab = 0;
        editingText = true;
        dirty = true;
        saveSoon();
    }

    private void nudge(String hit) {
        StudioProject.Clip c = selectedClip;
        if (c == null) return;
        String[] p = hit.split(":");
        if (p.length < 3) return;
        String field = p[1];
        double sign = p[2].equals("+") ? 1 : -1;
        pushHistory();
        switch (field) {
            case "start" -> c.start = Math.max(0, c.start + sign * 0.1);
            case "length" -> c.length = Math.max(0.2, c.length + sign * 0.1);
            case "x" -> c.x += sign * 0.01;
            case "y" -> c.y += sign * 0.01;
            case "w" -> c.w = Math.max(0.02, c.w + sign * 0.01);
            case "h" -> c.h = Math.max(0.02, c.h + sign * 0.01);
            case "speed" -> c.speed = Math.max(0.25, Math.min(4, c.speed + sign * 0.25));
            case "opacity" -> c.opacity = Math.max(0, Math.min(1, c.opacity + sign * 0.05));
            case "rotation" -> c.rotation += sign * 2;
            case "corner" -> c.corner = Math.max(0, Math.min(0.5, c.corner + sign * 0.02));
            case "volume" -> c.volume = Math.max(0, Math.min(2, c.volume + sign * 0.1));
            case "transDur" -> c.transitionDur = Math.max(0.05, Math.min(3, c.transitionDur + sign * 0.05));
            case "fade" -> {
                if (sign > 0) c.fadeIn = Math.min(4, c.fadeIn + 0.2);
                else c.fadeOut = Math.min(4, c.fadeOut + 0.2);
            }
            case "font" -> c.fontSize = Math.max(10, Math.min(180, c.fontSize + (int) (sign * 4)));
            default -> {
            }
        }
        c.fix();
        dirty = true;
    }

    private void cycle(String field) {
        StudioProject.Clip c = selectedClip;
        if (c == null) return;
        pushHistory();
        switch (field) {
            case "filter" -> c.filter = (c.filter + 1) % StudioRenderer.filterCount();
            case "transIn" -> c.transitionIn = (c.transitionIn + 1) % 7;
            case "transOut" -> c.transitionOut = (c.transitionOut + 1) % 7;
            case "align" -> c.align = (c.align + 1) % 3;
            case "textBg" -> c.textBg = (c.textBg + 1) % 3;
            case "textStroke" -> c.textStroke = (c.textStroke + 1) % 3;
            case "textAnim" -> c.textAnim = (c.textAnim + 1) % 4;
            case "mute" -> c.muted = !c.muted;
            case "blend" -> c.blend = (c.blend + 1) % 4;
            default -> {
            }
        }
        c.fix();
        dirty = true;
    }

    private String transitionName(int v) {
        return switch (v) {
            case 1 -> "淡入";
            case 2 -> "左滑";
            case 3 -> "右滑";
            case 4 -> "上滑";
            case 5 -> "缩放";
            case 6 -> "擦除";
            default -> "无";
        };
    }

    private String textAnimName(int v) {
        return switch (v) {
            case 1 -> "淡入";
            case 2 -> "上浮";
            case 3 -> "打字机";
            default -> "无";
        };
    }

    private String blendName(int v) {
        return switch (v) {
            case 1 -> "滤色";
            case 2 -> "正片叠底";
            case 3 -> "叠加";
            default -> "正常";
        };
    }

    private void addKeyframe() {
        if (selectedClip == null) {
            notice("先选一个片段");
            return;
        }
        StudioProject.Clip c = selectedClip;
        if (playhead < c.start || playhead >= c.start + c.length) {
            notice("播放头不在片段范围内");
            return;
        }
        pushHistory();
        double local = playhead - c.start;
        c.keys.removeIf(k -> Math.abs(k.t - local) < 0.02);
        c.keys.add(new StudioProject.Kf(local, c));
        c.keys.sort((a, b) -> Double.compare(a.t, b.t));
        dirty = true;
        notice("已打关键帧");
    }

    private void splitAtPlayhead() {
        StudioProject.Clip c = selectedClip;
        if (c == null || playhead <= c.start + 0.05 || playhead >= c.start + c.length - 0.05) {
            c = null;
            for (StudioProject.Clip x : project.clips) {
                if (x.track == selectedTrack && playhead > x.start + 0.05 && playhead < x.start + x.length - 0.05) {
                    c = x;
                    break;
                }
            }
        }
        if (c == null) {
            notice("播放头不在可分割的片段里");
            return;
        }
        pushHistory();
        double left = playhead - c.start;
        StudioProject.Clip b = c.copy();
        c.length = left;
        b.start = playhead;
        if (!b.isText()) b.srcIn = c.srcIn + left * c.speed;
        b.id = StudioProject.newId();
        // 关键帧跟着切开
        for (StudioProject.Kf k : c.keys) {
            if (k.t > left) {
                c.keys.remove(k);
                break;
            }
        }
        List<StudioProject.Kf> old = new ArrayList<>(b.keys);
        b.keys.clear();
        for (StudioProject.Kf k : old) {
            if (k.t >= left) {
                StudioProject.Kf nk = new StudioProject.Kf();
                nk.t = k.t - left;
                nk.x = k.x;
                nk.y = k.y;
                nk.w = k.w;
                nk.h = k.h;
                nk.opacity = k.opacity;
                nk.rotation = k.rotation;
                nk.volume = k.volume;
                b.keys.add(nk);
            }
        }
        c.keys.removeIf(k -> k.t > left);
        b.keys.sort((a, z) -> Double.compare(a.t, z.t));
        project.clips.add(b);
        selectedClip = b;
        selectedTrack = b.track;
        dirty = true;
        saveSoon();
        notice("已分割");
    }

    private void rippleDelete(StudioProject.Clip c) {
        if (c == null) {
            notice("先选一个片段");
            return;
        }
        if (project.trackLock[c.track]) {
            notice("该轨道已锁定");
            return;
        }
        pushHistory();
        project.clips.remove(c);
        double len = c.length;
        for (StudioProject.Clip x : project.clips) {
            if (x.track == c.track && x.start > c.start - 0.001) x.start = Math.max(0, x.start - len);
        }
        selectedClip = null;
        dirty = true;
        saveSoon();
    }

    private void duplicate() {
        StudioProject.Clip c = selectedClip;
        if (c == null) return;
        pushHistory();
        StudioProject.Clip b = c.copy();
        b.id = StudioProject.newId();
        b.start = c.start + c.length;
        project.clips.add(b);
        selectedClip = b;
        project.duration = Math.max(project.duration, b.start + b.length);
        dirty = true;
        saveSoon();
    }

    private void copy() {
        if (selectedClip != null) {
            clipboard = selectedClipCopyJson();
            notice("已复制片段");
        }
    }

    private String selectedClipCopyJson() {
        // 用项目快照里只保留当前片段，避免直接依赖 Gson 实例
        StudioProject tmp = project.copy();
        tmp.clips.clear();
        tmp.clips.add(selectedClip.copy());
        return tmp.toJson();
    }

    private void paste() {
        if (clipboard == null || clipboard.isBlank()) return;
        try {
            StudioProject tmp = StudioProject.fromJson(clipboard);
            if (tmp.clips.isEmpty()) return;
            StudioProject.Clip c = tmp.clips.get(0);
            c.id = StudioProject.newId();
            c.start = playhead;
            pushHistory();
            project.clips.add(c);
            selectedClip = c;
            selectedTrack = c.track;
            project.duration = Math.max(project.duration, c.start + c.length);
            dirty = true;
            saveSoon();
        } catch (Throwable ignored) {
        }
    }

    private void pushHistory() {
        undoStack.push(project.toJson());
        while (undoStack.size() > 40) undoStack.removeLast();
        redoStack.clear();
    }

    private void undo() {
        if (undoStack.isEmpty()) {
            notice("没有可撤销的操作");
            return;
        }
        redoStack.push(project.toJson());
        String id = selectedClip == null ? null : selectedClip.id;
        project = StudioProject.fromJson(undoStack.pop());
        selectedClip = project.findClip(id);
        if (selectedClip == null && !project.clips.isEmpty()) selectedClip = project.clips.get(0);
        selectedTrack = selectedClip == null ? StudioProject.TRACK_V1 : selectedClip.track;
        clampView();
        dirty = true;
        project.save();
        notice("已撤销");
    }

    private void redo() {
        if (redoStack.isEmpty()) {
            notice("没有可重做的操作");
            return;
        }
        undoStack.push(project.toJson());
        String id = selectedClip == null ? null : selectedClip.id;
        project = StudioProject.fromJson(redoStack.pop());
        selectedClip = project.findClip(id);
        if (selectedClip == null && !project.clips.isEmpty()) selectedClip = project.clips.get(0);
        selectedTrack = selectedClip == null ? StudioProject.TRACK_V1 : selectedClip.track;
        clampView();
        dirty = true;
        project.save();
        notice("已重做");
    }

    private void clampView() {
        playhead = Math.max(0, Math.min(project.end(), playhead));
        clampScroll();
        zoom = Math.max(0.5, Math.min(12, zoom));
    }

    private String pct(double v) {
        return Math.round(v * 100) + "%";
    }

    private static int round16(double v) {
        return Math.max(16, (int) Math.round(v / 16.0) * 16);
    }

    private String timecode(double sec) {
        int total = (int) Math.round(Math.max(0, sec) * 100);
        int m = total / 6000;
        int s = (total / 100) % 60;
        int f = total % 100;
        return String.format(Locale.ROOT, "%02d:%02d.%02d", m, s, f);
    }

    private void notice(String s) {
        notice = s == null ? "" : s;
        noticeAt = Util.getMillis();
    }

    private void saveSoon() {
        dirty = true;
        if (Util.getMillis() - lastAutoSave > 3000) {
            lastAutoSave = Util.getMillis();
            project.save();
        }
    }

    private void save() {
        project.save();
        notice("已保存项目");
    }

    private void newProject() {
        project.save();
        project = new StudioProject();
        project.fix();
        selectedClip = null;
        selectedMedia = null;
        selectedTrack = StudioProject.TRACK_V1;
        playhead = 0;
        zoom = 1;
        scroll = 0;
        undoStack.clear();
        redoStack.clear();
        dirty = true;
        notice("已新建项目");
    }

    private void pickProject() {
        openPicker(2);
    }

    // ---------------------------------------------------------------- 内置文件选择器（不依赖 AWT）

    private void openPicker(int mode) {
        pickMode = mode;
        pickSelected.clear();
        pickScroll = 0;
        Path start = switch (mode) {
            case 2 -> StudioProject.root();
            case 3 -> {
                File exe = StudioFfmpeg.exe();
                yield exe == null ? StudioProject.root() : exe.getParentFile().toPath();
            }
            default -> defaultImportDir();
        };
        if (start == null || !Files.isDirectory(start)) {
            start = Minecraft.getInstance().gameDirectory.toPath();
        }
        pickDir = start;
        reloadPicker();
    }

    private Path defaultImportDir() {
        if (lastImportDir != null && Files.isDirectory(lastImportDir)) return lastImportDir;
        Path desktop = Path.of(System.getProperty("user.home", ""), "Desktop");
        if (Files.isDirectory(desktop)) return desktop;
        return Minecraft.getInstance().gameDirectory.toPath();
    }

    private void reloadPicker() {
        pickItems.clear();
        File[] all = pickDir == null ? null : pickDir.toFile().listFiles();
        if (all == null) return;
        List<File> dirs = new ArrayList<>();
        List<File> files = new ArrayList<>();
        for (File f : all) {
            if (f == null || f.isHidden()) continue;
            if (f.isDirectory()) dirs.add(f);
            else if (pickMode == 2) {
                if (f.getName().toLowerCase(Locale.ROOT).endsWith(".json")) files.add(f);
            } else if (pickMode == 1 && StudioMedia.supported(f.getName())) {
                files.add(f);
            }
        }
        dirs.sort((a, b) -> String.CASE_INSENSITIVE_ORDER.compare(a.getName(), b.getName()));
        files.sort((a, b) -> String.CASE_INSENSITIVE_ORDER.compare(a.getName(), b.getName()));
        for (File f : dirs) pickItems.add(f.toPath());
        for (File f : files) pickItems.add(f.toPath());
        int rows = pickerRows();
        int max = Math.max(0, pickItems.size() - rows);
        pickScroll = Math.max(0, Math.min(max, pickScroll));
    }

    private int pickerRows() {
        int mh = Math.min(430, height - 40);
        return Math.max(4, (mh - 120) / 18);
    }

    private void drawPicker(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        int mw = Math.min(560, width - 40);
        int mh = Math.min(430, height - 40);
        int x = (width - mw) / 2;
        int y = (height - mh) / 2;
        g.fill(0, 0, width, height, 0x99000000);
        Paint.roundRect(g, x, y, mw, mh, 12, pick(0xF2071114, 0xFFF8FBF9));
        Paint.stroke(g, x, y, mw, mh, 12, 0x884FE0A0);

        String title = pickMode == 1 ? "导入素材" : (pickMode == 2 ? "打开剪辑工程" : "选择 ffmpeg 文件夹");
        g.text(font, title, x + 14, y + 10, ink(), false);
        String hint = pickMode == 1 ? "点文件可多选，双击直接导入"
                : (pickMode == 2 ? "只显示 .json 工程" : "进入含 ffmpeg.exe 的文件夹后点「使用此文件夹」");
        g.text(font, hint, x + 14, y + 24, inkMuted(), false);

        button(g, "pickUp", "↑ 上级", x + 14, y + 42, 52, 22, false);
        button(g, "pickHome", "主目录", x + 70, y + 42, 56, 22, false);
        button(g, "pickReload", "刷新", x + 130, y + 42, 46, 22, false);
        String path = clipLeft(pickDir == null ? "" : pickDir.toAbsolutePath().toString(),
                pickMode == 3 ? mw - 318 : mw - 200);
        g.text(font, path, x + 186, y + 49, inkSoft(), false);
        if (pickMode == 3) {
            button(g, "pickHere", "使用此文件夹", x + mw - 116, y + 42, 102, 22, true);
        }

        int listY = y + 72;
        int rows = pickerRows();
        for (int i = 0; i < rows; i++) {
            int idx = pickScroll + i;
            if (idx >= pickItems.size()) break;
            Path p = pickItems.get(idx);
            int ry = listY + i * 18;
            boolean sel = pickSelected.contains(p);
            boolean hov = mouseX >= x + 10 && mouseX <= x + mw - 10 && mouseY >= ry && mouseY < ry + 17;
            if (sel) g.fill(x + 10, ry, x + mw - 10, ry + 17, 0x334FE0A0);
            else if (hov) g.fill(x + 10, ry, x + mw - 10, ry + 17, pick(0x1AFFFFFF, 0x14000000));
            boolean dir = Files.isDirectory(p);
            String prefix = dir ? "文件夹 · " : "文件 · ";
            String name = p.getFileName() == null ? p.toString() : p.getFileName().toString();
            int sizeW = 0;
            if (!dir) {
                sizeW = font.width(sizeText(p));
                g.text(font, sizeText(p), x + mw - 14 - sizeW, ry + 4, inkMuted(), false);
            }
            String text = clipLeft(prefix + name, mw - 40 - sizeW);
            g.text(font, text, x + 18, ry + 4, dir ? greenInk() : ink(), false);
            hit("pf:" + idx, x + 10, ry, mw - 20, 17);
        }
        if (pickItems.isEmpty()) {
            g.text(font, "这个文件夹里没有可用的项目", x + 18, listY + 6, inkMuted(), false);
        }

        int by = y + mh - 32;
        button(g, "pickCancel", "取消", x + 14, by, 64, 22, false);
        String okLabel = pickMode == 1 ? "导入 " + pickSelected.size() : (pickMode == 2 ? "打开" : "确定");
        button(g, "pickOK", okLabel, x + mw - 14 - 100, by, 100, 22, !pickSelected.isEmpty() || pickMode == 3);
        g.text(font, "滚轮翻页 · Esc 关闭", x + 90, by + 7, inkMuted(), false);
    }

    private void pickerClick(String id, boolean doubleClick) {
        if (id.startsWith("pf:")) {
            int idx = Integer.parseInt(id.substring(3));
            if (idx < 0 || idx >= pickItems.size()) return;
            Path p = pickItems.get(idx);
            if (Files.isDirectory(p)) {
                pickDir = p;
                pickScroll = 0;
                if (pickMode != 1) pickSelected.clear();
                reloadPicker();
                return;
            }
            if (pickMode == 2) {
                pickSelected.clear();
                pickSelected.add(p);
            } else if (doubleClick) {
                if (!pickSelected.contains(p)) pickSelected.add(p);
            } else {
                if (pickSelected.contains(p)) pickSelected.remove(p);
                else pickSelected.add(p);
            }
            if (doubleClick) pickerConfirm();
            return;
        }
        switch (id) {
            case "pickUp" -> {
                Path parent = pickDir == null ? null : pickDir.getParent();
                if (parent != null && Files.isDirectory(parent)) {
                    pickDir = parent;
                    pickScroll = 0;
                    reloadPicker();
                }
            }
            case "pickHome" -> {
                Path home = Path.of(System.getProperty("user.home", ""));
                if (Files.isDirectory(home)) {
                    pickDir = home;
                    pickScroll = 0;
                    reloadPicker();
                }
            }
            case "pickReload" -> reloadPicker();
            case "pickHere" -> {
                if (pickMode == 3) {
                    File dir = pickDir == null ? null : pickDir.toFile();
                    boolean ok = StudioFfmpeg.setDir(dir);
                    if (ok) notice("FFmpeg 已连接：" + StudioFfmpeg.version());
                    else notice("没有找到 ffmpeg.exe：" + StudioFfmpeg.error());
                    pickMode = 0;
                }
            }
            case "pickCancel" -> {
                pickMode = 0;
                pickSelected.clear();
            }
            case "pickOK" -> pickerConfirm();
            default -> {
            }
        }
    }

    private void pickerConfirm() {
        if (pickMode == 1) {
            if (pickSelected.isEmpty()) return;
            lastImportDir = pickDir;
            List<Path> paths = new ArrayList<>(pickSelected);
            pickMode = 0;
            pickSelected.clear();
            importPaths(paths);
            return;
        }
        if (pickMode == 2) {
            if (pickSelected.isEmpty()) return;
            Path f = pickSelected.get(0);
            pickMode = 0;
            pickSelected.clear();
            try {
                StudioProject p = StudioProject.load(f);
                project.save();
                project = p;
                selectedClip = p.clips.isEmpty() ? null : p.clips.get(0);
                selectedMedia = p.media.isEmpty() ? null : p.media.get(0);
                selectedTrack = selectedClip == null ? StudioProject.TRACK_V1 : selectedClip.track;
                playhead = 0;
                zoom = 1;
                scroll = 0;
                undoStack.clear();
                redoStack.clear();
                dirty = true;
                notice("已打开 " + project.name);
            } catch (Throwable ex) {
                notice("打开失败：" + ex.getMessage());
            }
            return;
        }
        if (pickMode == 3) {
            pickerClick("pickHere", false);
        }
    }

    private String clipLeft(String s, int maxWidth) {
        if (s == null) return "";
        if (font.width(s) <= maxWidth) return s;
        String out = s;
        while (out.length() > 1 && font.width("…" + out.substring(1)) > maxWidth) out = out.substring(1);
        return "…" + out;
    }

    private String sizeText(Path p) {
        try {
            long n = Files.size(p);
            if (n >= 1024L * 1024L * 1024L) return String.format(Locale.ROOT, "%.1fG", n / 1024.0 / 1024.0 / 1024.0);
            if (n >= 1024L * 1024L) return String.format(Locale.ROOT, "%.1fM", n / 1024.0 / 1024.0);
            if (n >= 1024L) return (n / 1024L) + "K";
            return n + "B";
        } catch (Throwable ex) {
            return "";
        }
    }

    private void openExport() {
        exW = project.exportWidth > 0 ? project.exportWidth : (project.width >= 1920 ? 1920 : 1280);
        exH = exW / Math.max(0.1, project.width / (double) Math.max(1, project.height)) > 0
                ? round16(exW / Math.max(0.1, project.width / (double) Math.max(1, project.height))) : 1080;
        exFps = project.outFps();
        exQuality = project.exportQuality;
        exIn = project.rangeIn;
        exOut = project.rangeOut;
        showExport = true;
    }

    private void setExportPreset(int width) {
        exW = width;
        double aspect = project.width / (double) Math.max(1, project.height);
        exH = Math.max(16, round16(width / Math.max(0.1, aspect)));
    }

    private double rangeStart() {
        if (exIn < 0) exIn = 0;
        return Math.max(0, Math.min(project.end() - 0.1, exIn));
    }

    private double rangeEnd() {
        if (exOut <= exIn + 0.05) return project.end();
        return Math.max(rangeStart() + 0.1, Math.min(project.end(), exOut));
    }

    // ---------------------------------------------------------------- 导入 / 导出

    private void pickFile() {
        openPicker(1);
    }

    private void pickFfmpegDir() {
        openPicker(3);
    }

    private void importPaths(List<Path> paths) {
        if (importing) return;
        if (paths == null || paths.isEmpty()) return;
        importing = true;
        noticeAt = Util.getMillis();
        List<Path> queue = new ArrayList<>(paths);
        Thread t = new Thread(() -> {
            List<StudioProject.Media> added = new ArrayList<>();
            List<String> errors = new ArrayList<>();
            for (Path p : queue) {
                try {
                    if (StudioMedia.existing(project, p) != null) continue;
                    if (!StudioMedia.supported(p.getFileName().toString())) {
                        errors.add("不支持：" + p.getFileName());
                        continue;
                    }
                    StudioProject.Media m = StudioMedia.importFile(project, p);
                    added.add(m);
                } catch (Throwable ex) {
                    errors.add(p.getFileName() + "：" + (ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage()));
                }
            }
            Minecraft.getInstance().execute(() -> {
                for (StudioProject.Media m : added) project.media.add(m);
                if (!added.isEmpty()) {
                    selectedMedia = added.get(added.size() - 1);
                    if (project.media.size() == added.size()) {
                        double scale = Math.min(1.0, Math.min(1920.0 / Math.max(1, selectedMedia.width),
                                1080.0 / Math.max(1, selectedMedia.height)));
                        project.width = Math.max(64, round16(selectedMedia.width * scale));
                        project.height = Math.max(36, round16(selectedMedia.height * scale));
                        dirty = true;
                    }
                    notice("已导入 " + added.size() + " 个素材");
                    if (autoAdd) {
                        autoAdd = false;
                        playhead = 0;
                        addMediaClip(StudioProject.TRACK_V1);
                    }
                } else {
                    notice(errors.isEmpty() ? "没有新素材" : errors.get(0));
                }
                importing = false;
                dirty = true;
                project.save();
                if (playing) startPlayback();
                else rebuildPreview();
            });
        }, "xl-studio-import");
        t.setDaemon(true);
        t.start();
    }

    private void startExport() {
        if (exporting) return;
        if (project.clips.isEmpty()) {
            notice("时间线还是空的，先加一段素材");
            return;
        }
        stopPlayback();
        project.exportWidth = exW;
        project.exportHeight = exH;
        project.exportFps = exFps;
        project.exportQuality = exQuality;
        project.rangeIn = exIn;
        project.rangeOut = exOut;
        project.save();
        exporting = true;
        exportProgress = 0;
        showExport = false;
        StudioProject snapshot = project.copy();
        String safe = project.name.replaceAll("[\\\\/:*?\"<>|]", "_");
        if (safe.isBlank()) safe = "project";
        exportName = safe + "-" + System.currentTimeMillis() / 1000 + ".mp4";
        File out = StudioProject.exportDir().resolve(exportName).toFile();
        Thread t = new Thread(() -> {
            try {
                StudioExporter.export(snapshot, out, p -> exportProgress = p);
                boolean audio = StudioAudio.hasAudio(snapshot);
                boolean ff = StudioFfmpeg.ready();
                Minecraft.getInstance().execute(() -> {
                    exporting = false;
                    String tail = ff ? (audio ? " · AAC 音轨已合入" : " · 无音频") : (audio ? " + WAV" : "");
                    notice("已导出 " + exportName + tail);
                    try {
                        if (java.awt.Desktop.isDesktopSupported()) {
                            java.awt.Desktop.getDesktop().open(out.getParentFile());
                        }
                    } catch (Throwable ignored) {
                    }
                });
            } catch (Throwable ex) {
                Minecraft.getInstance().execute(() -> {
                    exporting = false;
                    notice("导出失败：" + (ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage()));
                });
            }
        }, "xl-studio-export");
        t.setDaemon(true);
        t.start();
    }
}
