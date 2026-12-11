package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Path;

/** Full map view with editable colored annotations, markers, navigation, and PNG export. */
public final class XiaoliziMapScreen extends Screen {

    private static final int MIN_RADIUS = 32;
    private static final int MAX_RADIUS = 2048;
    private final Screen parent;
    private int radius = 256;
    private int canvasX;
    private int canvasY;
    private int canvasSize;
    private boolean drawing;
    private boolean drawMode;
    private boolean predictMode;
    private long predictStableAt;
    private int predictCenterX;
    private int predictCenterZ;
    private int predictRadius = -1;
    private boolean panning;
    private boolean panMoved;
    private int panStartX;
    private int panStartY;
    private double viewCenterX;
    private double viewCenterZ;
    private boolean menuOpen;
    private int menuX;
    private int menuY;
    private int menuWorldX;
    private int menuWorldZ;
    private String status = "左键拖动地图，右键查看更多，滚轮缩放；开启画图后左键绘制";
    private int[] buttons = new int[0];
    private final float[] buttonHover = new float[9];
    private long lastAnimationFrame;
    private String dimension = "";
    private int savedRenderDistance = -1;
    private int sentNeed = -1;
    private int savedServerView = -1;
    private static boolean open;

    public static boolean mapOpen() {
        return open;
    }

    private XiaoliziMapScreen(Screen parent) {
        super(Component.literal("Xiaolizi 小地图"));
        this.parent = parent;
    }

    public static void open(Screen parent) {
        Minecraft.getInstance().setScreenAndShow(new XiaoliziMapScreen(parent));
    }

    @Override
    protected void init() {
        try {
            XiaoliziMap.load();
        } catch (IOException e) {
            status = "读取地图标注失败：" + e.getMessage();
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) dimension = mc.level.dimension().toString();
        if (mc.player != null) {
            viewCenterX = mc.player.getX();
            viewCenterZ = mc.player.getZ();
        }
        savedRenderDistance = mc.options.renderDistance().get();
        net.minecraft.client.server.IntegratedServer server = mc.getSingleplayerServer();
        savedServerView = server == null ? -1 : server.getPlayerList().getViewDistance();
        open = true;
    }

    @Override
    public void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        int need = Math.max(6, Math.min(30, radius * 3 / 32 + 6));
        if (mc.options.renderDistance().get() < need) {
            mc.options.renderDistance().set(need);
        }
        net.minecraft.client.server.IntegratedServer server = mc.getSingleplayerServer();
        if (server != null && mc.level != null) {
            net.minecraft.server.level.ServerLevel sl =
                    server.getLevel(mc.level.dimension());
            if (sl != null) {
                sl.getChunkSource().setViewDistance(need);
            }
        }
        if (server != null) {
            net.minecraft.server.level.ServerPlayer sp = server.getPlayerList().getPlayer(mc.player.getUUID());
            if (sp != null) {
                try {
                    java.lang.reflect.Field f = net.minecraft.server.level.ServerPlayer.class
                            .getDeclaredField("requestedViewDistance");
                    f.setAccessible(true);
                    if (f.getInt(sp) != need) f.setInt(sp, need);
                } catch (Throwable ignored) {
                }
                net.minecraft.server.level.ChunkTrackingView view =
                        net.minecraft.server.level.ChunkTrackingView.of(sp.chunkPosition(), need);
                sp.setChunkTrackingView(view);
                if (sentNeed != need) {
                    sentNeed = need;
                    if (sp.connection != null) {
                        sp.connection.send(
                                new net.minecraft.network.protocol.game.ClientboundSetChunkCacheRadiusPacket(need));
                    }
                    mc.level.getChunkSource().updateViewRadius(need);
                }
            }
        }
        if (predictMode) {
            int cx = Math.round((float) viewCenterX / 8.0f) * 8;
            int cz = Math.round((float) viewCenterZ / 8.0f) * 8;
            if (cx != predictCenterX || cz != predictCenterZ || radius != predictRadius) {
                predictCenterX = cx;
                predictCenterZ = cz;
                predictRadius = radius;
                predictStableAt = System.currentTimeMillis();
            } else if (System.currentTimeMillis() - predictStableAt >= 450L
                    && !XiaoliziPrediction.matches(cx, cz, radius)) {
                XiaoliziPrediction.request(mc, cx, cz, radius);
            }
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        boolean light = Theme.light();
        g.fill(0, 0, width, height, light ? 0xD9EFF4F1 : 0xD90C1114);
        canvasSize = Math.max(48, Math.min(width - 28, height - 78));
        canvasSize = Math.min(canvasSize, 640);
        canvasX = (width - canvasSize) / 2;
        canvasY = Math.max(70, (height - canvasSize) / 2);

        drawToolbar(g, mouseX, mouseY);
        drawMap(g);
        drawContextMenu(g, mouseX, mouseY);
        String dimensionLabel = dimension.isEmpty() ? "未进入世界" : dimension;
        g.text(font, "Xiaolizi 地图，" + dimensionLabel + "，半径 " + radius + " 格",
                12, Math.max(4, canvasY - 15), Theme.ink(), true);
        String footer = status + "，地点 " + XiaoliziMap.markers(dimension).size()
                + " 个，笔迹 " + XiaoliziMap.pointCount() + " 点";
        g.text(font, fit(footer, width - 24), 12, height - 17, Theme.inkMuted(), true);
    }

    private void drawMap(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        boolean light = Theme.light();
        int f = 3;
        g.fill(canvasX - f, canvasY - f, canvasX + canvasSize + f, canvasY + canvasSize + f,
                light ? 0xDDE7E2 : 0xFF05090B);
        g.fill(canvasX - 2, canvasY - 2, canvasX + canvasSize + 2, canvasY + canvasSize + 2,
                light ? 0xB9C7C0 : 0xFF6E7F78);
        g.fill(canvasX - 1, canvasY - 1, canvasX + canvasSize + 1, canvasY + canvasSize + 1,
                light ? 0xF2F6F4 : 0xFF1A2224);
        if (mc.player == null || mc.level == null) {
            g.fill(canvasX, canvasY, canvasX + canvasSize, canvasY + canvasSize,
                    light ? 0xF7FAF8 : 0xFF20282B);
            g.centeredText(font, "进入世界后显示已加载地形", width / 2, canvasY + canvasSize / 2,
                    light ? Theme.inkSoft() : 0xFFE0EAE5);
            return;
        }
        dimension = mc.level.dimension().toString();
        g.fill(canvasX, canvasY, canvasX + canvasSize, canvasY + canvasSize, 0xFF0B1114);
        if (predictMode) {
            int pcx = Math.round((float) viewCenterX / 8.0f) * 8;
            int pcz = Math.round((float) viewCenterZ / 8.0f) * 8;
            XiaoliziPrediction.draw(g, canvasX, canvasY, canvasSize, pcx, pcz, radius);
            XiaoliziMap.renderOverlayOnly(g, mc, canvasX, canvasY, canvasSize, radius, viewCenterX, viewCenterZ);
        } else {
            XiaoliziMap.renderMapAt(g, mc, canvasX, canvasY, canvasSize, radius, viewCenterX, viewCenterZ, false);
        }
        if (predictMode && XiaoliziPrediction.isRunning()) {
            String label = "预测生成中 " + XiaoliziPrediction.progress() + "%";
            int tw = font.width(label);
            g.fill(canvasX + canvasSize - tw - 10, canvasY + canvasSize - 18,
                    canvasX + canvasSize - 4, canvasY + canvasSize - 4, 0x99000000);
            g.text(font, label, canvasX + canvasSize - tw - 7, canvasY + canvasSize - 15, 0xFFE7F0EB, false);
        }
        g.fill(canvasX, canvasY, canvasX + canvasSize, canvasY + 3, 0x77000000);
        g.fill(canvasX, canvasY, canvasX + 3, canvasY + canvasSize, 0x66000000);
        g.fill(canvasX, canvasY + canvasSize - 2, canvasX + canvasSize, canvasY + canvasSize, 0x44000000);
        g.fill(canvasX + canvasSize - 1, canvasY, canvasX + canvasSize, canvasY + canvasSize, 0x33000000);
    }

    private void drawToolbar(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        boolean light = Theme.light();
        String[] labels = {"颜色 " + XiaoliziMap.colorName(), "标记当前位置", "撤销笔迹",
                "清空笔迹", "导出 PNG", "删除地点", "传送/导航", drawMode ? "画图 ✓" : "画图",
                predictMode ? "预测 ✓" : "预测"};
        buttons = new int[labels.length * 3];
        int x = 10;
        int y = 10;
        int maxX = width - 10;
        int rowHeight = 18;
        long now = System.currentTimeMillis();
        float delta = lastAnimationFrame == 0 ? 1f / 60f
                : Math.min(0.05f, (now - lastAnimationFrame) / 1000f);
        lastAnimationFrame = now;
        float step = 1f - (float) Math.exp(-delta * 15f);
        for (int i = 0; i < labels.length; i++) {
            int buttonWidth = font.width(labels[i]) + 12;
            if (x + buttonWidth > maxX && x > 10) {
                x = 10;
                y += rowHeight + 4;
            }
            buttons[i * 3] = x;
            buttons[i * 3 + 1] = y;
            buttons[i * 3 + 2] = buttonWidth;
            boolean hover = mouseX >= x && mouseX <= x + buttonWidth && mouseY >= y && mouseY <= y + rowHeight;
            buttonHover[i] += ((hover ? 1f : 0f) - buttonHover[i]) * step;
            float amount = buttonHover[i];
            boolean active = (i == 7 && drawMode) || (i == 8 && predictMode);
            int fill = light
                    ? Paint.mix(active ? 0xD5E7DD : 0xE9F0EC, active ? 0xC4DDD1 : 0xDCE9E3, amount)
                    : Paint.mix(active ? 0x2E6B4C : 0x282F2C, 0x426B58, amount);
            int alpha = light ? 245 : Math.round(205 + 32 * amount);
            Paint.roundRect(g, x, y - Math.round(amount), buttonWidth, rowHeight, 5,
                    Paint.withAlpha(fill, alpha));
            Paint.stroke(g, x, y - Math.round(amount), buttonWidth, rowHeight, 5, light
                    ? Paint.withAlpha(Theme.line(), Math.round(30 + 30 * amount))
                    : Paint.withAlpha(Paint.mix(0x8DA59A, 0xDBF4E8, amount), Math.round(102 + 102 * amount)));
            if (!light && amount > 0.02f) {
                Paint.roundRect(g, x + 5, y + 2, Math.round((buttonWidth - 10) * amount), 1, 1,
                        Paint.withAlpha(0xFFFFFF, Math.round(70 * amount)));
            }
            g.text(font, labels[i], x + 6, y + 5, Theme.ink(), false);
            x += buttonWidth + 4;
        }
        canvasY = Math.max(canvasY, y + rowHeight + 6);
        canvasSize = Math.max(48, Math.min(canvasSize, height - canvasY - 28));
        canvasX = (width - canvasSize) / 2;
    }

    private String fit(String text, int maxWidth) {
        if (font.width(text) <= maxWidth) return text;
        String shortened = text;
        while (!shortened.isEmpty() && font.width(shortened + "…") > maxWidth) {
            shortened = shortened.substring(1);
        }
        return "…" + shortened;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        if (Clicks.isLeft(event) && clickToolbar((int) event.x(), (int) event.y())) return true;
        if (menuOpen) {
            if (Clicks.isLeft(event) && clickContextMenu((int) event.x(), (int) event.y())) return true;
            menuOpen = false;
        }
        if (!insideMap(event.x(), event.y())) return super.mouseClicked(event, doubleClick);

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            status = "請先進入世界";
            return true;
        }
        int worldX = XiaoliziMap.worldX((int) event.x(), canvasX, canvasSize, (int) Math.round(viewCenterX), radius);
        int worldZ = XiaoliziMap.worldZ((int) event.y(), canvasY, canvasSize, (int) Math.round(viewCenterZ), radius);
        if (Clicks.isRight(event)) {
            menuOpen = true;
            menuX = Math.min((int) event.x(), width - 112);
            menuY = Math.min((int) event.y(), height - 78);
            menuWorldX = worldX;
            menuWorldZ = worldZ;
            return true;
        }

        if (drawMode) {
            int markerId = XiaoliziMap.nearestMarkerId(worldX, worldZ, dimension, radius);
            if (markerId >= 0) {
                XiaoliziMap.selectMarker(markerId);
                XiaoliziMap.Marker marker = XiaoliziMap.selectedMarker();
                status = marker == null ? "已選中地點" : "已選中：" + marker.name();
                return true;
            }
            try {
                XiaoliziMap.beginStroke(worldX, worldZ);
                drawing = true;
                status = "正在绘制 " + XiaoliziMap.colorName() + " 笔迹";
            } catch (IOException e) {
                status = "无法绘制：" + e.getMessage();
            }
            return true;
        }
        panning = true;
        panMoved = false;
        panStartX = (int) event.x();
        panStartY = (int) event.y();
        return true;
    }

    private boolean clickToolbar(int mouseX, int mouseY) {
        String[] labels = {"颜色", "标记当前位置", "撤销笔迹", "清空笔迹", "导出 PNG", "删除地点", "传送/导航", "画图", "预测"};
        for (int i = 0; i < labels.length; i++) {
            int x = buttons[i * 3];
            int y = buttons[i * 3 + 1];
            int w = buttons[i * 3 + 2];
            if (mouseX < x || mouseX > x + w || mouseY < y || mouseY > y + 18) continue;
            activateToolbar(i);
            return true;
        }
        return false;
    }

    private void activateToolbar(int action) {
        try {
            switch (action) {
                case 0 -> {
                    XiaoliziMap.cycleColor();
                    status = "画笔颜色：" + XiaoliziMap.colorName();
                }
                case 1 -> {
                    XiaoliziMap.Marker marker = XiaoliziMap.addCurrentMarker();
                    XiaoliziMap.selectMarker(marker.id());
                    status = "已标记当前位置：" + marker.name();
                }
                case 2 -> {
                    XiaoliziMap.undoStroke();
                    status = "已撤销最后一笔";
                }
                case 3 -> {
                    XiaoliziMap.clearStrokes();
                    status = "已清空地图笔迹";
                }
                case 4 -> {
                    Minecraft mc = Minecraft.getInstance();
                    if (mc.player == null) {
                        status = "请先进入世界再导出";
                    } else {
                        Path output = XiaoliziMap.exportPng(
                                (int) Math.floor(viewCenterX), (int) Math.floor(viewCenterZ), radius);
                        status = "地图已导出：" + output;
                    }
                }
                case 5 -> {
                    XiaoliziMap.Marker marker = XiaoliziMap.selectedMarker();
                    if (marker == null) status = "请先选择一个地点（点击地图上的标记）";
                    else {
                        XiaoliziMap.removeMarker(marker.id());
                        status = "已删除地点：" + marker.name();
                    }
                }
                case 6 -> {
                    if (XiaoliziMap.selectedMarker() == null) status = "请先选择一个地图地点";
                    else if (XiaoliziMap.teleportSelectedOrNavigate()) status = "已向服务器发送传送请求";
                    else status = "已设为导航目标";
                }
                case 7 -> {
                    drawMode = !drawMode;
                    if (!drawMode && drawing) {
                        drawing = false;
                        XiaoliziMap.finishStroke();
                    }
                    status = drawMode ? "画图模式：左键拖动绘制，再点一次关闭" : "拖动模式：左键拖动地图";
                }
                case 8 -> {
                    if (predictMode) {
                        predictMode = false;
                        XiaoliziPrediction.cancel();
                        status = "已关闭地形预测";
                    } else {
                        Minecraft mc = Minecraft.getInstance();
                        int cx = Math.round((float) viewCenterX / 8.0f) * 8;
                        int cz = Math.round((float) viewCenterZ / 8.0f) * 8;
                        if (!XiaoliziPrediction.request(mc, cx, cz, radius)) {
                            status = "预测只支持单人存档的主世界";
                        } else {
                            predictMode = true;
                            predictCenterX = cx;
                            predictCenterZ = cz;
                            predictRadius = radius;
                            predictStableAt = System.currentTimeMillis();
                            status = "地形预测：按当前种子生成，兼容 Terralith";
                        }
                    }
                }
                default -> {
                }
            }
        } catch (IOException e) {
            status = "地图操作失败：" + e.getMessage();
        }
    }

    private String[] contextLabels() {
        return new String[]{"回到玩家", "标记这里", "导航到这里", drawMode ? "结束画图" : "开始画图"};
    }

    private void drawContextMenu(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        if (!menuOpen) return;
        boolean light = Theme.light();
        String[] items = contextLabels();
        int w = 104;
        int row = 17;
        int h = items.length * row + 6;
        int x = Math.max(4, Math.min(menuX, width - w - 4));
        int y = Math.max(4, Math.min(menuY, height - h - 4));
        Paint.shadow(g, x, y, w, h, 6, 70);
        Paint.roundRect(g, x, y, w, h, 6, light ? 0xFBFFFFFF : 0xF21A2225);
        if (light) Paint.stroke(g, x, y, w, h, 6, Paint.withAlpha(Theme.line(), 45));
        else Paint.stroke(g, x, y, w, h, 6, 0xB06E7F78);
        for (int i = 0; i < items.length; i++) {
            int iy = y + 3 + i * row;
            boolean hover = mouseX >= x + 3 && mouseX <= x + w - 3 && mouseY >= iy && mouseY < iy + row;
            if (hover) Paint.roundRect(g, x + 3, iy, w - 6, row - 1, 4, light ? 0xE0EBE5 : 0x663E5C4D);
            g.text(font, items[i], x + 10, iy + 5, hover ? Theme.ink() : Theme.inkSoft(), false);
        }
    }

    private boolean clickContextMenu(int mouseX, int mouseY) {
        String[] items = contextLabels();
        int w = 104;
        int row = 17;
        int h = items.length * row + 6;
        int x = Math.max(4, Math.min(menuX, width - w - 4));
        int y = Math.max(4, Math.min(menuY, height - h - 4));
        if (mouseX < x || mouseX > x + w || mouseY < y || mouseY > y + h) return false;
        int index = (mouseY - y - 3) / row;
        if (index < 0 || index >= items.length) return false;
        menuOpen = false;
        Minecraft mc = Minecraft.getInstance();
        try {
            switch (index) {
                case 0 -> {
                    if (mc.player != null) {
                        viewCenterX = mc.player.getX();
                        viewCenterZ = mc.player.getZ();
                    }
                    status = "已回到玩家位置";
                }
                case 1 -> {
                    XiaoliziMap.Marker marker = XiaoliziMap.addMarker(menuWorldX, menuWorldZ,
                            "地圖點 " + (XiaoliziMap.markers(dimension).size() + 1));
                    XiaoliziMap.selectMarker(marker.id());
                    status = "已在 X " + menuWorldX + " Z " + menuWorldZ + " 標記地點";
                }
                case 2 -> {
                    XiaoliziMap.Marker marker = XiaoliziMap.addMarker(menuWorldX, menuWorldZ,
                            "導航點 " + (XiaoliziMap.markers(dimension).size() + 1));
                    XiaoliziMap.selectMarker(marker.id());
                    boolean sent = XiaoliziMap.teleportSelectedOrNavigate();
                    status = sent ? "已向服务器发送传送请求" : "已设为导航目标";
                }
                case 3 -> {
                    drawMode = !drawMode;
                    status = drawMode ? "画图模式：左键拖动绘制" : "拖动模式：左键拖动地图";
                }
                default -> {
                }
            }
        } catch (IOException e) {
            status = "地图操作失败：" + e.getMessage();
        }
        return true;
    }

    private boolean insideMap(double mouseX, double mouseY) {
        return mouseX >= canvasX && mouseX < canvasX + canvasSize
                && mouseY >= canvasY && mouseY < canvasY + canvasSize;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (drawing) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null) return true;
            int worldX = XiaoliziMap.worldX((int) event.x(), canvasX, canvasSize,
                    (int) Math.round(viewCenterX), radius);
            int worldZ = XiaoliziMap.worldZ((int) event.y(), canvasY, canvasSize,
                    (int) Math.round(viewCenterZ), radius);
            if (!XiaoliziMap.appendStrokePoint(worldX, worldZ)) status = "笔迹点数已达上限";
            return true;
        }
        if (panning) {
            double blocksPerPixel = radius * 2.0 / canvasSize;
            viewCenterX -= dragX * blocksPerPixel;
            viewCenterZ -= dragY * blocksPerPixel;
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) {
                double maxPan = predictMode ? 8192.0 : Math.max(32.0, 320.0 - radius);
                viewCenterX = Math.max(mc.player.getX() - maxPan,
                        Math.min(mc.player.getX() + maxPan, viewCenterX));
                viewCenterZ = Math.max(mc.player.getZ() - maxPan,
                        Math.min(mc.player.getZ() + maxPan, viewCenterZ));
            }
            if (Math.abs(event.x() - panStartX) + Math.abs(event.y() - panStartY) > 3) panMoved = true;
            status = "地图中心 X " + Math.round(viewCenterX) + " Z " + Math.round(viewCenterZ);
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (drawing) {
            drawing = false;
            try {
                XiaoliziMap.finishStroke();
            } catch (IOException e) {
                status = "保存笔迹失败：" + e.getMessage();
            }
            return true;
        }
        if (panning) {
            panning = false;
            if (!panMoved && insideMap(event.x(), event.y())) {
                int worldX = XiaoliziMap.worldX((int) event.x(), canvasX, canvasSize,
                        (int) Math.round(viewCenterX), radius);
                int worldZ = XiaoliziMap.worldZ((int) event.y(), canvasY, canvasSize,
                        (int) Math.round(viewCenterZ), radius);
                int markerId = XiaoliziMap.nearestMarkerId(worldX, worldZ, dimension, radius);
                if (markerId >= 0) {
                    XiaoliziMap.selectMarker(markerId);
                    XiaoliziMap.Marker marker = XiaoliziMap.selectedMarker();
                    status = marker == null ? "已選中地點" : "已選中：" + marker.name();
                }
            }
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        radius = (int) Math.max(MIN_RADIUS, Math.min(MAX_RADIUS,
                Math.round(radius * (scrollY > 0 ? 0.8 : 1.25))));
        XiaoliziMap.invalidateTerrainCache();
        status = "地图比例：半径 " + radius + " 格";
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == 77 || event.key() == 256) {
            onClose();
            return true;
        }
        if (event.key() == 67) {
            XiaoliziMap.cycleColor();
            status = "画笔颜色：" + XiaoliziMap.colorName();
            return true;
        }
        if (event.key() == 90) {
            try {
                XiaoliziMap.undoStroke();
                status = "已撤销最后一笔";
            } catch (IOException e) {
                status = "撤销失败：" + e.getMessage();
            }
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        open = false;
        XiaoliziPrediction.cancel();
        Minecraft mc = Minecraft.getInstance();
        if (savedRenderDistance > 0) {
            mc.options.renderDistance().set(savedRenderDistance);
        }
        net.minecraft.client.server.IntegratedServer server = mc.getSingleplayerServer();
        if (server != null && savedServerView > 0) {
            server.getPlayerList().setViewDistance(savedServerView);
            if (mc.level != null) {
                net.minecraft.server.level.ServerLevel sl = server.getLevel(mc.level.dimension());
                if (sl != null) sl.getChunkSource().setViewDistance(savedServerView);
                net.minecraft.server.level.ServerPlayer sp =
                        server.getPlayerList().getPlayer(mc.player.getUUID());
                if (sp != null) {
                    try {
                        java.lang.reflect.Field f = net.minecraft.server.level.ServerPlayer.class
                                .getDeclaredField("requestedViewDistance");
                        f.setAccessible(true);
                        f.setInt(sp, savedServerView);
                    } catch (Throwable ignored) {
                    }
                    if (sp.connection != null) {
                        sp.connection.send(
                                new net.minecraft.network.protocol.game.ClientboundSetChunkCacheRadiusPacket(
                                        savedServerView));
                    }
                }
                mc.level.getChunkSource().updateViewRadius(savedServerView);
            }
        }
        sentNeed = -1;
        if (drawing) {
            drawing = false;
            try {
                XiaoliziMap.finishStroke();
            } catch (IOException e) {
                status = "保存笔迹失败：" + e.getMessage();
            }
        }
        Minecraft.getInstance().setScreenAndShow(parent);
    }
}
