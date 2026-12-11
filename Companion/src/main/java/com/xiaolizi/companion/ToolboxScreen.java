package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * 工具箱：左侧毛玻璃抽屉，开关与入口可滚动浏览。
 *
 * <p>从上往下依次是：作弊模式、自适应降载、目标帧率、要塞定位、拆解台、指令大全、陶瓦联机、
 * 文件管理、歌词、致谢名单和实用工具。
 * 关掉自适应降载会立刻把视距、粒子这些还原成玩家自己的设置。</p>
 */
public final class ToolboxScreen extends GlassScreen {

    private static final String[] LABELS = {
            "作弊模式",
            "自适应降载",
            "目标帧率",
            "要塞定位",
            "拆解台",
            "指令大全",
            "陶瓦联机",
            "文件管理",
            "歌词",
            "视频剪辑",
            "录像回放",
            "致谢名单",
            "实用工具",
            "AI 对话",
            "游戏下载"
    };

    private static final int[] FPS_STEPS = {60, 90, 120, 144, 240, 30};

    public ToolboxScreen(Screen parent) {
        super(Component.literal("工具箱"), parent);
    }

    private int rowY(int index) {
        return rowTop(index, LABELS.length);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        drawFrame(g);
        Minecraft mc = Minecraft.getInstance();
        int w = contentW();
        int rh = rowH(LABELS.length);
        float t = anim();
        clampScroll(LABELS.length);

        drawHeader(g, "工具箱", "工具与功能设置，版本 " + XiaoliziCompanion.VERSION,
                CheatTools.active() ? "作弊模式已开" : null);

        beginListClip(g);
        for (int i = 0; i < LABELS.length; i++) {
            int ry = rowY(i);
            if (!rowVisible(ry, LABELS.length)) continue;
            boolean hover = mouseX >= contentX() && mouseX <= contentX() + w
                    && mouseY >= ry && mouseY <= ry + rh - 2;
            Glass.row(g, contentX(), ry, w, rh - 2, accent(), hover, t);
            int ty = ry + Math.max(0, (rh - 2 - 9) / 2);
            g.text(font, LABELS[i], contentX() + 12, ty,
                    Paint.withAlpha(Theme.ink(), fade()), false);
            String value = valueOf(i, mc);
            int color = i <= 2 && !value.startsWith("关") ? accent() : Theme.inkSoft();
            g.text(font, value, contentX() + w - 12 - font.width(value), ty,
                    Paint.withAlpha(hover ? accent() : color, fade()), false);
        }
        endListClip(g);
        drawScrollbar(g, LABELS.length);

        drawFooter(g, "单击切换，按 Esc 返回", null);
    }

    private String valueOf(int index, Minecraft mc) {
        return switch (index) {
            case 0 -> CheatTools.active() ? "开" : "关";
            case 1 -> CompanionConfig.perfAuto()
                    ? "开，" + PerfGovernor.describe(PerfGovernor.level())
                    : "关";
            case 2 -> CompanionConfig.perfTarget() + " fps";
            case 3 -> {
                if (StrongholdLocator.hasEstimate()) yield "有";
                if (StrongholdLocator.point2() != null) yield "去第二点";
                if (StrongholdLocator.point1() != null) yield "去第一点";
                yield "打开";
            }
            case 14 -> {
                Downloader.Task t = Downloader.current();
                if (t == null) yield "打开";
                float p = t.progress();
                yield t.state == Downloader.State.RUNNING
                        ? (p < 0 ? "下载中" : Math.round(p * 100) + "%")
                        : (t.state == Downloader.State.DONE ? "已完成" : "打开");
            }
            default -> "打开";
        };
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        if (Clicks.isLeft(event)) {
            int mx = (int) event.x();
            int my = (int) event.y();
            int rh = rowH(LABELS.length);
            if (mx >= contentX() && mx <= contentX() + contentW()) {
                for (int i = 0; i < LABELS.length; i++) {
                    int ry = rowY(i);
                    if (my >= ry && my <= ry + rh - 2 && ry >= listTop() - 2 && ry <= listBottom()) {
                        click(i);
                        return true;
                    }
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    private void click(int index) {
        Minecraft mc = Minecraft.getInstance();
        switch (index) {
            case 0 -> CheatTools.toggle(mc);
            case 1 -> {
                boolean on = !CompanionConfig.perfAuto();
                CompanionConfig.setPerfAuto(on);
                if (!on) PerfGovernor.restoreNow(mc);
            }
            case 2 -> {
                int cur = CompanionConfig.perfTarget();
                int next = FPS_STEPS[0];
                for (int i = 0; i < FPS_STEPS.length; i++) {
                    if (FPS_STEPS[i] == cur) {
                        next = FPS_STEPS[(i + 1) % FPS_STEPS.length];
                        break;
                    }
                }
                CompanionConfig.setPerfTarget(next);
            }
            case 3 -> mc.setScreenAndShow(new StrongholdScreen(this));
            case 4 -> mc.setScreenAndShow(new SalvageScreen(this));
            case 5 -> mc.setScreenAndShow(new CommandBookScreen(this));
            case 6 -> mc.setScreenAndShow(new LanScreen(this));
            case 7 -> mc.setScreenAndShow(new FileBrowserScreen(this, mc.gameDirectory));
            case 8 -> mc.setScreenAndShow(new LyricsScreen(this));
            case 9 -> StudioScreen.open(this);
            case 10 -> mc.setScreenAndShow(new ReplayScreen(this));
            case 11 -> Credits.open(this);
            case 12 -> mc.setScreenAndShow(new PracticalToolsScreen(this));
            case 13 -> mc.setScreenAndShow(new AiSettingsScreen(this));
            default -> mc.setScreenAndShow(new DownloaderScreen(this));
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == 264) return true;
        return super.keyPressed(event);
    }
}
