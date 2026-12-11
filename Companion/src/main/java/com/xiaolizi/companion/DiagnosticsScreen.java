package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** On-demand client performance and environment snapshot. */
public final class DiagnosticsScreen extends GlassScreen {

    public DiagnosticsScreen(Screen parent) {
        super(Component.literal("性能与环境诊断"), parent);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        drawFrame(g);
        Minecraft mc = Minecraft.getInstance();
        Runtime runtime = Runtime.getRuntime();
        long used = (runtime.totalMemory() - runtime.freeMemory()) / 1_048_576L;
        long committed = runtime.totalMemory() / 1_048_576L;
        long max = runtime.maxMemory() / 1_048_576L;
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[]{"帧率", mc.getFps() + " FPS"});
        rows.add(new String[]{"内存", used + " / " + committed + " / " + max + " MB（已用 / 已提交 / 上限）"});
        rows.add(new String[]{"网络延迟", ping(mc)});
        rows.add(new String[]{"渲染距离", mc.options.renderDistance().get() + " 区块"});
        rows.add(new String[]{"自适应降载", CompanionConfig.perfAuto()
                ? "开启，" + PerfGovernor.describe(PerfGovernor.level()) : "关闭"});
        rows.add(new String[]{"运行时", System.getProperty("java.version", "未知") + "，"
                + runtime.availableProcessors() + " 逻辑处理器"});
        rows.add(new String[]{"操作系统", System.getProperty("os.name", "未知") + "，"
                + System.getProperty("os.arch", "未知")});
        if (mc.player != null && mc.level != null) {
            rows.add(new String[]{"维度", mc.level.dimension().toString()});
            rows.add(new String[]{"坐标", String.format("X %.1f  Y %.1f  Z %.1f",
                    mc.player.getX(), mc.player.getY(), mc.player.getZ())});
        } else {
            rows.add(new String[]{"世界", "当前未进入世界"});
        }

        drawHeader(g, "性能与环境诊断", "客户端运行状态，不会扫描或上传文件", "刷新中");
        int rh = rowH(rows.size());
        for (int i = 0; i < rows.size(); i++) {
            int y = rowTop(i, rows.size());
            boolean hover = mouseX >= contentX() && mouseX <= contentX() + contentW()
                    && mouseY >= y && mouseY < y + rh - 2;
            Glass.row(g, contentX(), y, contentW(), rh - 2, accent(), hover, anim());
            String[] row = rows.get(i);
            g.text(font, row[0], contentX() + 10, y + 4,
                    Paint.withAlpha(hover ? Theme.ink() : Theme.ink(), fade()), false);
            int available = contentW() - 115;
            String value = fit(row[1], available);
            g.text(font, value, contentX() + contentW() - 10 - font.width(value), y + 4,
                    Paint.withAlpha(Theme.inkMuted(), fade()), false);
        }
        drawFooter(g, "本页仅显示实时数据，性能数值会随场景变化", null);
    }

    private String ping(Minecraft mc) {
        try {
            if (mc.getConnection() == null || mc.player == null) return "单机 / 未连接";
            var info = mc.getConnection().getPlayerInfo(mc.player.getUUID());
            return info == null ? "暂不可用" : info.getLatency() + " ms";
        } catch (RuntimeException e) {
            return "暂不可用";
        }
    }

    private String fit(String text, int maxWidth) {
        if (font.width(text) <= maxWidth) return text;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            if (font.width(out.toString() + text.charAt(i) + "…") > maxWidth) break;
            out.append(text.charAt(i));
        }
        return out + "…";
    }
}
