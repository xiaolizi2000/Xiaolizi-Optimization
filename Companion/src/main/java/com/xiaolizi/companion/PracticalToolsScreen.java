package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.io.IOException;

/** Entry point for survival, exploration, inventory, diagnostics, and building tools. */
public final class PracticalToolsScreen extends GlassScreen {

    private static final String[] TOOLS = {
            "生存状态提醒",
            "路标与方向导航",
            "背包物品搜索",
            "性能与环境诊断",
            "建造材料账本",
            "远征工具",
            "游戏下载器"
    };
    private String waypointStatus = "保存当前位置并导航到已保存坐标";

    public PracticalToolsScreen(Screen parent) {
        super(Component.literal("实用工具"), parent);
    }

    @Override
    protected void init() {
        try {
            WaypointManager.load();
            WaypointManager.Waypoint active = WaypointManager.active();
            if (active != null) waypointStatus = "正在导航，" + active.name();
        } catch (IOException e) {
            waypointStatus = "路标文件读取失败：" + e.getMessage();
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        drawFrame(g);
        Minecraft mc = Minecraft.getInstance();
        int rh = rowH(TOOLS.length);
        drawHeader(g, "实用工具", "生存，探索，物品，诊断，建造", null);
        for (int i = 0; i < TOOLS.length; i++) {
            int y = rowTop(i, TOOLS.length);
            boolean hover = mouseX >= contentX() && mouseX <= contentX() + contentW()
                    && mouseY >= y && mouseY < y + rh - 2;
            Glass.row(g, contentX(), y, contentW(), rh - 2, accent(), hover, anim());
            g.text(font, TOOLS[i], contentX() + 12, y + 4,
                    Paint.withAlpha(hover ? Theme.ink() : Theme.ink(), fade()), false);
            String sub = switch (i) {
                case 0 -> SurvivalTools.status(mc);
                case 1 -> waypointStatus;
                case 2 -> "按名称或物品 ID 查找背包内物品";
                case 3 -> "帧率、内存、延迟、视距与维度信息";
                case 4 -> "采集建筑蓝图，对比施工区的方块完成度";
                case 5 -> ExpeditionJournal.status();
                default -> Downloader.running() ? "后台下载中，点开查看进度" : "HTTP 分段多线程下载，支持 SHA-256 校验";
            };
            g.text(font, sub, contentX() + 12, y + 16,
                    Paint.withAlpha(Theme.inkMuted(), fade()), false);
        }
        drawFooter(g, "点击生存提醒行可开关，其余行进入对应工具", null);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        if (Clicks.isLeft(event)) {
            int rh = rowH(TOOLS.length);
            for (int i = 0; i < TOOLS.length; i++) {
                int y = rowTop(i, TOOLS.length);
                if (event.x() >= contentX() && event.x() <= contentX() + contentW()
                        && event.y() >= y && event.y() < y + rh - 2) {
                    switch (i) {
                        case 0 -> CompanionConfig.setSurvivalAlerts(!CompanionConfig.survivalAlerts());
                        case 1 -> Minecraft.getInstance().setScreenAndShow(new WaypointScreen(this));
                        case 2 -> Minecraft.getInstance().setScreenAndShow(new InventorySearchScreen(this));
                        case 3 -> Minecraft.getInstance().setScreenAndShow(new DiagnosticsScreen(this));
                        case 4 -> Minecraft.getInstance().setScreenAndShow(new MaterialLedgerScreen(this));
                        case 5 -> Minecraft.getInstance().setScreenAndShow(new ExpeditionScreen(this));
                        default -> Minecraft.getInstance().setScreenAndShow(new DownloaderScreen(this));
                    }
                    return true;
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }
}
