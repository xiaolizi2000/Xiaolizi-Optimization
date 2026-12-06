package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.time.LocalTime;
import java.util.List;

/**
 * 游戏内 HUD：像 LabyMod 那样把关键数据常驻在角落，但只用启动器那套配色与圆角。
 *
 * <p>左上（或右上）一块：FPS / 延迟 / 内存，下面是坐标朝向与时钟。
 * 面板宽度随文字自适应，模组被关掉时完全不碰渲染。</p>
 */
public final class HudOverlay {

    private static boolean wasInWorld = false;
    private static long enteredAt = 0L;
    /** 上一帧左上角 HUD 面板的实际高度，纸娃娃用它避让，避免行数多了压到一起。 */
    private static int lastPanelHeight = 0;

    private HudOverlay() {
    }

    public static int lastPanelHeight() {
        return lastPanelHeight;
    }

    /** 每个客户端 tick 调一次，用来判断"刚进世界"。 */
    public static void tick(Minecraft mc) {
        boolean inWorld = mc.player != null && mc.level != null;
        if (inWorld && !wasInWorld) enteredAt = System.currentTimeMillis();
        wasInWorld = inWorld;
    }

    public static void render(GuiGraphicsExtractor g, Minecraft mc) {
        if (mc.player == null || mc.level == null) return;
        Font font = mc.font;

        if (CompanionConfig.hudEnabled()) {
            drawStats(g, font, mc);
        }
        drawWelcome(g, font, mc);
    }

    private static void drawStats(GuiGraphicsExtractor g, Font font, Minecraft mc) {
        int accent = LauncherInfo.accentColor();
        boolean wantsRight = "right".equalsIgnoreCase(CompanionConfig.hudPos());

        String lineA = "FPS " + mc.getFps() + " ， " + pingText(mc) + " ， " + memoryText();
        String lineB = CompanionConfig.hudCoords() ? coordText(mc) : "";
        String lineC = timeText();
        String lineD = CompanionConfig.perfAuto() ? PerfGovernor.statusLine(mc) : "";
        String lineE = StrongholdLocator.started() ? StrongholdLocator.statusLine(mc) : "";
        List<String> warnings = SurvivalTools.warnings(mc);
        String lineF = warnings.isEmpty() ? "" : "提醒 " + String.join("，", warnings);
        boolean navHud = NavHud.active(mc);
        String lineG = navHud ? "" : WaypointManager.navigationLine(mc);
        String lineH = MaterialLedger.aimStatus(mc);
        String lineI = ExpeditionJournal.navigationLine(mc);
        String lineK = navHud ? "" : XiaoliziMap.navigationLine(mc);

        // 先把要画的行收齐，再按"实际行数"算高度，避免最后一行顶出面板
        java.util.List<String> lines = new java.util.ArrayList<>(11);
        lines.add(lineA);
        if (!lineB.isEmpty()) lines.add(lineB);
        if (!lineC.isEmpty()) lines.add(lineC);
        if (!lineD.isEmpty()) lines.add(lineD);
        if (!lineE.isEmpty()) lines.add(lineE);
        if (!lineF.isEmpty()) lines.add(lineF);
        if (!lineG.isEmpty()) lines.add(lineG);
        if (!lineH.isEmpty()) lines.add(lineH);
        if (!lineI.isEmpty()) lines.add(lineI);
        if (!lineK.isEmpty()) lines.add(lineK);

        int w = 0;
        for (String s : lines) w = Math.max(w, font.width(s));
        w += 26;
        final int lh = 12;
        int h = 6 + lines.size() * lh + 3;
        lastPanelHeight = h;
        boolean right = wantsRight && g.guiHeight() - h >= 140;
        int x = right ? g.guiWidth() - w - 8 : 8;
        int y = right ? 132 : 8;
        x = Math.max(2, Math.min(g.guiWidth() - w - 2, x + CompanionConfig.hudOffsetX()));
        y = Math.max(2, Math.min(g.guiHeight() - h - 2, y + CompanionConfig.hudOffsetY()));

        Paint.shadow(g, x, y, w, h, 8, 60);
        Paint.roundRect(g, x, y, w, h, 8, 0xB8161E24);
        Paint.roundRect(g, x, y, w, h, 8, 0x1AFFFFFF);
        // 强调条完全落在圆角框内（圆角 8 在 x+4 处还会往里收，所以从 x+6 起）
        Paint.roundRect(g, x + 6, y + 7, 2, Math.max(4, h - 14), 1, accent);

        int tx = x + 13;
        int ty = y + 6;
        for (int i = 0; i < lines.size(); i++) {
            String text = lines.get(i);
            int color = text.startsWith("提醒 ") ? 0xFFFF8A75
                    : text.startsWith("路标 ") ? 0xFF7ED0A6
                    : text.startsWith("远征目标 ") ? 0xFFFFCF78
                    : text.startsWith("地图目标 ") ? 0xFF79C7FF
                    : text.startsWith("口渴 ") ? (text.contains("缺水") ? 0xFFFF8A75 : 0xFF75D9E7)
                    : text.startsWith("白框方块 ") || text.startsWith("准星瞄准方块") ? 0xFFFFFFFF
                    : switch (i) {
                        case 0 -> 0xFFE8F1EC;
                        case 2 -> Paint.withAlpha(accent, 240);
                        case 4 -> 0xFF7ED0A6;
                        case 3 -> 0xFF8FA79E;
                        default -> 0xFFB9C9C3;
                    };
            g.text(font, text, tx, ty, color, true);
            ty += lh;
        }
    }

    private static void drawWelcome(GuiGraphicsExtractor g, Font font, Minecraft mc) {
        if (enteredAt == 0L) return;
        long elapsed = System.currentTimeMillis() - enteredAt;
        if (elapsed > 5200L) return;
        float t = elapsed < 400L ? elapsed / 400f : (elapsed > 4400L ? (5200L - elapsed) / 800f : 1f);
        t = Paint.easeOut(Math.max(0f, Math.min(1f, t)));
        int fade = (int) (255 * t);

        String text = "由 Xiaolizi's Launcher 启动 ， F9 查看启动器信息";
        int w = font.width(text) + 30;
        int x = (g.guiWidth() - w) / 2;
        int y = (int) (10 - (1f - t) * 8f);
        Paint.roundRect(g, x, y, w, 20, 10, Paint.withAlpha(0x0E1519, (int) (210 * t)));
        Paint.roundRect(g, x, y, w, 20, 10, Paint.withAlpha(0x1FC97A, (int) (40 * t)));
        Paint.grassBlock(g, x + 7, y + 4, 11, fade);
        g.text(font, text, x + 24, y + 6, Paint.withAlpha(0xEAF3EE, fade), true);
    }

    private static String memoryText() {
        long max = Runtime.getRuntime().maxMemory() / 1048576L;
        long used = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1048576L;
        return used + "/" + max + " MB";
    }

    private static String pingText(Minecraft mc) {
        try {
            var conn = mc.getConnection();
            if (conn == null || mc.player == null) return "单机";
            var info = conn.getPlayerInfo(mc.player.getUUID());
            if (info == null) return "单机";
            return info.getLatency() + "ms";
        } catch (Throwable t) {
            return "—";
        }
    }

    private static String coordText(Minecraft mc) {
        var p = mc.player;
        String facing = facing(p.getYRot());
        return "X " + Math.round(p.getX(1.0)) + "   Y " + Math.round(p.getY()) + "   Z " + Math.round(p.getZ())
                + "   " + facing;
    }

    private static String facing(float yaw) {
        float norm = (yaw % 360f + 360f) % 360f;
        if (norm >= 315f || norm < 45f) return "南";
        if (norm < 135f) return "西";
        if (norm < 225f) return "北";
        return "东";
    }

    private static String timeText() {
        String session = "会话 " + clockOf(XiaoliziCompanion.sessionSeconds());
        if (!CompanionConfig.hudClock()) return session;
        String clock = LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));
        return session + " ， " + clock;
    }

    private static String clockOf(long seconds) {
        long m = seconds / 60L;
        long s = seconds % 60L;
        return (m < 10 ? "0" + m : "" + m) + ":" + (s < 10 ? "0" + s : "" + s);
    }
}
