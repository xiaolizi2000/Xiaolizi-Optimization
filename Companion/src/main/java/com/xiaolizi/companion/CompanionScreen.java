package com.xiaolizi.companion;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

/**
 * F9 面板：这次游戏是怎么跑起来的（版本、内存、Java、模组数、会话时长）。
 *
 * <p>跟工具箱同一套左侧毛玻璃抽屉，上半部分放启动器徽标和状态胶囊，
 * 下半部分是六行键值对。</p>
 */
public final class CompanionScreen extends GlassScreen {

    private static final String[] ROW_LABELS = {
            "游戏版本", "启动器", "分配内存", "Java", "已装模组", "本次会话"
    };

    public CompanionScreen() {
        this(null);
    }

    public CompanionScreen(Screen parent) {
        super(Component.literal("Xiaolizi's Companion"), parent);
    }

    private int rowH() {
        int avail = listBottom() - listTop() - 40;
        return Math.max(14, Math.min(30, avail / ROW_LABELS.length));
    }

    private int valueX() {
        return Math.min(120, Math.max(72, contentW() / 3));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        drawFrame(g);
        LauncherInfo.refresh();
        float t = anim();
        int f = fade();
        int w = contentW();

        // 徽标区
        Paint.grassBlock(g, contentX(), panelY() + 16, 20, f);
        g.text(font, "XIAOLIZI'S LAUNCHER", contentX() + 30, panelY() + 16,
                Paint.withAlpha(Theme.ink(), f), false);
        g.text(font, "启动器伴侣，v" + XiaoliziCompanion.VERSION, contentX() + 30, panelY() + 29,
                Paint.withAlpha(Theme.inkSoft(), f), false);

        String status = LauncherInfo.detected ? "已读取启动器档案" : "未读取启动器档案";
        int statusColor = LauncherInfo.detected ? accent() : 0xE0A23C;
        int pillW = font.width(status) + 18;
        if (w > pillW + 8) {
            Paint.roundRect(g, contentX() + w - pillW, panelY() + 14, pillW, 18, 9,
                    Paint.withAlpha(statusColor, (int) (30 * t)));
            Paint.stroke(g, contentX() + w - pillW, panelY() + 14, pillW, 18, 9,
                    Paint.withAlpha(statusColor, (int) (80 * t)));
            Paint.roundRect(g, contentX() + w - pillW + 8, panelY() + 22, 4, 4, 2,
                    Paint.withAlpha(statusColor, f));
            g.text(font, status, contentX() + w - pillW + 16, panelY() + 19,
                    Paint.withAlpha(statusColor, f), false);
        }

        Glass.divider(g, contentX(), listTop() - 6, w, f);

        int rh = rowH(ROW_LABELS.length);
        int vx = valueX();
        clampScroll(ROW_LABELS.length);
        String[][] rows = {
                {"游戏版本", LauncherInfo.versionId()},
                {"启动器", LauncherInfo.detected ? "v" + LauncherInfo.launcherVersion : "未检测到"},
                {"分配内存", LauncherInfo.memoryText()},
                {"Java", LauncherInfo.javaText()},
                {"已装模组", LauncherInfo.modCount() + " 个"},
                {"本次会话", LauncherInfo.human(XiaoliziCompanion.sessionSeconds() * 1000L)}
        };
        beginListClip(g);
        for (int i = 0; i < rows.length; i++) {
            int ry = rowTop(i, rows.length);
            if (!rowVisible(ry, rows.length)) continue;
            boolean hover = mouseY >= ry && mouseY <= ry + rh - 2
                    && mouseX >= contentX() && mouseX <= contentX() + w;
            if (hover) Glass.row(g, contentX(), ry, w, rh - 2, accent(), true, t);
            int ty = ry + Math.max(0, (rh - 2 - 9) / 2);
            g.text(font, rows[i][0], contentX() + 12, ty, Paint.withAlpha(Theme.inkMuted(), f), false);
            g.text(font, rows[i][1], contentX() + vx, ty, Paint.withAlpha(Theme.ink(), f), false);
        }
        endListClip(g);
        drawScrollbar(g, rows.length);

        drawFooter(g, "F9 / ESC 关闭", "累计游玩 " + LauncherInfo.playTotalText());
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        return super.keyPressed(event);
    }
}



