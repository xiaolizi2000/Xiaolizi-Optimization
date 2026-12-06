package com.xiaolizi.companion;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * 高德式导航 HUD：左上角一块“下一步”卡片 + 准星方向上的虚拟路标。
 *
 * <p>目标来自路标页当前激活的路标，或者 M 地图里选中的地点。只读本地坐标，
 * 不执行 /tp，也不改世界。方向按玩家视角实时算，箭头会平滑转到目标方向。</p>
 */
public final class NavHud {

    public record Target(String name, double x, double y, double z, String dimension, boolean hasY) {
    }

    private static String lastKey = "";
    private static double startDistance;
    private static float shownAngle;

    private NavHud() {
    }

    public static Target target(Minecraft mc) {
        if (mc.player == null || mc.level == null) return null;
        WaypointManager.loadQuietly();
        WaypointManager.Waypoint waypoint = WaypointManager.active();
        if (waypoint != null) {
            return new Target(waypoint.name(), waypoint.x(), waypoint.y(), waypoint.z(),
                    waypoint.dimension(), true);
        }
        XiaoliziMap.NavTarget marker = XiaoliziMap.navigationTarget();
        if (marker != null) {
            return new Target(marker.name(), marker.x(), Double.NaN, marker.z(),
                    marker.dimension(), false);
        }
        return null;
    }

    public static boolean active(Minecraft mc) {
        return target(mc) != null;
    }

    /**
     * 把地面上的路线点投影到屏幕，画成一串绿色小箭头。
     * 不用粒子（性能模式会关粒子），也不往世界里放方块。
     */
    private static void drawGroundArrows(GuiGraphicsExtractor g, Minecraft mc,
                                         double dx, double dz, double length) {
        if (length < 2.8) return;
        Camera cam = mc.gameRenderer.mainCamera();
        if (cam == null || !cam.isInitialized()) return;
        Vec3 cp = cam.position();
        Matrix4f mat = cam.getViewRotationProjectionMatrix(new Matrix4f());
        double ux = dx / length;
        double uz = dz / length;
        int accent = LauncherInfo.accentColor();
        int color = (accent & 0xFFFFFF) | 0xD8000000;
        int count = Math.min(12, (int) ((Math.min(length, 35.0) - 2.0) / 3.6) + 1);
        float[] a = new float[3];
        float[] b = new float[3];
        for (int i = 0; i < count; i++) {
            double d = 2.2 + i * 3.6;
            if (d > length - 0.8) break;
            double px = mc.player.getX() + ux * d;
            double pz = mc.player.getZ() + uz * d;
            int bx = (int) Math.floor(px);
            int bz = (int) Math.floor(pz);
            int top = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
            double gy = top + 0.06;
            if (!mc.level.getBlockState(new BlockPos(bx, top, bz)).isAir()) gy = top + 1.06;
            if (!project(g, mat, cp, px, gy, pz, a)) continue;
            if (!clearLine(mc, cp, px, gy, pz)) continue;
            if (!project(g, mat, cp, px + ux * 1.0, gy, pz + uz * 1.0, b)) continue;
            float vx = b[0] - a[0];
            float vy = b[1] - a[1];
            if (Math.hypot(vx, vy) < 0.5f) continue;
            float angle = (float) Math.atan2(vx, -vy);
            float size = Math.max(2.8f, Math.min(7.0f, 130.0f / Math.max(2.0f, a[2])));
            g.pose().pushMatrix();
            g.pose().translate(a[0], a[1]);
            g.pose().rotate(angle + (float) Math.PI);
            int s = Math.round(size);
            g.fill(-1, -s, 1, Math.round(size * 0.35f), color);
            g.pose().pushMatrix();
            g.pose().rotate(0.62f);
            g.fill(-1, Math.round(-size * 0.75f), 1, 0, color);
            g.pose().popMatrix();
            g.pose().pushMatrix();
            g.pose().rotate(-0.62f);
            g.fill(-1, Math.round(-size * 0.75f), 1, 0, color);
            g.pose().popMatrix();
            g.pose().popMatrix();
        }
    }

    /** 相机到地面点之间不能隔着方块或水，避免箭头穿墙、漂在水面上。 */
    private static boolean clearLine(Minecraft mc, Vec3 cam, double x, double y, double z) {
        Vec3 end = new Vec3(x, y, z);
        Vec3 start = cam;
        Vec3 d = end.subtract(start);
        double len = d.length();
        if (len <= 1.0) return true;
        Vec3 step = d.scale(1.0 / len);
        for (double t = 0.6; t < len - 1.0; t += 0.6) {
            Vec3 p = start.add(step.scale(t));
            BlockPos bp = BlockPos.containing(p.x, p.y, p.z);
            var state = mc.level.getBlockState(bp);
            if (state.canOcclude() || !state.getFluidState().isEmpty()) return false;
        }
        return true;
    }

    private static boolean project(GuiGraphicsExtractor g, Matrix4f mat, Vec3 cam,
                                   double x, double y, double z, float[] out) {
        Vector4f v = new Vector4f((float) (x - cam.x), (float) (y - cam.y), (float) (z - cam.z), 1.0f)
                .mul(mat);
        if (v.w <= 0.1f) return false;
        float nx = v.x / v.w;
        float ny = v.y / v.w;
        if (nx < -1.1f || nx > 1.1f || ny < -1.1f || ny > 1.1f) return false;
        out[0] = (nx * 0.5f + 0.5f) * g.guiWidth();
        out[1] = (1.0f - (ny * 0.5f + 0.5f)) * g.guiHeight();
        out[2] = v.w;
        return true;
    }

    public static void render(GuiGraphicsExtractor g, Minecraft mc) {
        Target t = target(mc);
        if (t == null) {
            lastKey = "";
            return;
        }
        if (mc.player == null || mc.level == null) return;

        String dimension = mc.level.dimension().toString();
        if (!sameDimension(dimension, t.dimension())) {
            drawOtherDimension(g, mc, t);
            return;
        }

        double dx = t.x() - mc.player.getX();
        double dz = t.z() - mc.player.getZ();
        double distance = Math.hypot(dx, dz);
        double dy = t.hasY() ? t.y() - mc.player.getY() : Double.NaN;
        drawGroundArrows(g, mc, dx, dz, distance);

        String key = t.name() + "|" + t.dimension() + "|" + Math.round(t.x()) + "|" + Math.round(t.z());
        if (!key.equals(lastKey)) {
            lastKey = key;
            startDistance = distance;
            shownAngle = relativeAngle(mc, dx, dz);
        }

        double progress = startDistance <= 0.5 ? 1.0
                : Math.max(0.0, Math.min(1.0, 1.0 - distance / startDistance));
        float rel = relativeAngle(mc, dx, dz);
        shownAngle += wrapDegrees(rel - shownAngle) * 0.22f;
        boolean arrived = distance <= 3.0;

        int accent = LauncherInfo.accentColor();
        boolean compact = g.guiWidth() < 360 || g.guiHeight() < 200;
        int panelW = Math.min(compact ? 198 : 236, g.guiWidth() - 14);
        int panelH = compact ? 48 : 62;
        int panelX = 8;
        int panelY = 8 + HudOverlay.lastPanelHeight() + (compact ? 6 : 8);
        if (panelY + panelH > g.guiHeight() - (compact ? 28 : 34)) {
            panelY = Math.max(6, g.guiHeight() - panelH - (compact ? 28 : 34));
        }

        drawPanel(g, mc, t, panelX, panelY, panelW, panelH, accent,
                distance, dy, rel, progress, arrived, compact);
        if (!arrived) {
            drawVirtualSign(g, mc, t, distance, shownAngle, accent, panelX, panelY, panelW, panelH, compact);
        } else {
            drawArrived(g, mc, t, accent);
        }
    }

    private static void drawPanel(GuiGraphicsExtractor g, Minecraft mc, Target t,
                                  int x, int y, int w, int h, int accent,
                                  double distance, double dy, float rel, double progress,
                                  boolean arrived, boolean compact) {
        Font font = mc.font;
        Paint.shadow(g, x, y, w, h, 9, 76);
        Paint.roundRect(g, x, y, w, h, 9, 0xE616211C);
        Paint.roundRect(g, x, y, w, h, 9, 0x24FFFFFF);
        Paint.roundRect(g, x + 5, y + 8, 3, h - 16, 2, accent);

        int icon = compact ? 36 : 43;
        int iconX = x + (compact ? 9 : 12);
        int iconY = y + (h - icon) / 2;
        Paint.roundRect(g, iconX, iconY, icon, icon, 9, 0x331FC97A);
        Paint.roundRect(g, iconX, iconY, icon, icon, 9, 0x14FFFFFF);
        drawArrow(g, iconX + icon / 2, iconY + icon / 2, compact ? 21 : 24,
                shownAngle, arrived ? 0xFF9FE8C5 : 0xFFFFFFFF);

        int tx = x + (compact ? 51 : 64);
        int tw = w - (compact ? 58 : 72);
        String top = "导航中 · " + t.name();
        top = fit(font, top, tw);
        g.text(font, top, tx, y + (compact ? 4 : 6), 0xFF9CCDB8, false);

        String turn = turnLabel(rel);
        String big = arrived ? "已到达" : turn + " " + Math.round(distance) + " 格";
        big = fit(font, big, tw);
        g.text(font, big, tx, y + (compact ? 16 : 19), 0xFFF4FBF7, true);

        String eta = arrived ? "就在附近" : "约 " + etaText(distance);
        String sub = arrived ? eta
                : (Double.isNaN(dy) ? eta : "高差 " + signed(dy) + " · " + eta);
        sub = fit(font, sub, tw);
        g.text(font, sub, tx, y + (compact ? 29 : 34), 0xFF8FA79E, false);

        int barX = tx;
        int barY = y + h - (compact ? 6 : 10);
        int barW = Math.max(24, tw);
        Paint.roundRect(g, barX, barY, barW, 4, 2, 0x33FFFFFF);
        int fill = (int) Math.round(barW * Math.max(arrived ? 1.0 : 0.02, Math.min(1.0, progress)));
        Paint.roundRect(g, barX, barY, Math.max(2, fill), 4, 2, accent);
        if (arrived) {
            g.text(font, "✓", x + w - 17, y + (compact ? 15 : 18), 0xFF7EE2B0, true);
        }
    }

    private static void drawVirtualSign(GuiGraphicsExtractor g, Minecraft mc, Target t,
                                        double distance, float angle, int accent,
                                        int panelX, int panelY, int panelW, int panelH,
                                        boolean compact) {
        int cx = g.guiWidth() / 2;
        int cy = g.guiHeight() / 2;
        double rad = Math.toRadians(angle);
        double rx = Math.min(g.guiWidth() * 0.31, compact ? 92 : 155);
        double ry = Math.min(g.guiHeight() * 0.27, compact ? 58 : 92);
        int sw = Math.min(compact ? 84 : 104, g.guiWidth() - 24);
        int sh = compact ? 31 : 36;
        int sx = (int) Math.round(cx + Math.sin(rad) * rx) - sw / 2;
        int sy = (int) Math.round(cy - Math.cos(rad) * ry) - sh / 2;
        sx = Math.max(8, Math.min(g.guiWidth() - sw - 8, sx));
        sy = Math.max(22, Math.min(g.guiHeight() - sh - 58, sy));

        // 不压在导航卡片上：优先挪到卡片右侧，保证地面箭头不被路标挡住
        if (sx < panelX + panelW + 6 && sx + sw > panelX - 6
                && sy < panelY + panelH + 6 && sy + sh > panelY - 6) {
            int right = panelX + panelW + 8;
            if (right + sw <= g.guiWidth() - 8) {
                sx = right;
            } else {
                sy = panelY + panelH + 8;
                if (sy + sh > g.guiHeight() - 42) sy = Math.max(22, panelY - sh - 8);
            }
        }

        Paint.shadow(g, sx, sy, sw, sh, 7, 84);
        Paint.roundRect(g, sx, sy, sw, sh, 7, 0xEE0F5C42);
        Paint.roundRect(g, sx, sy, sw, sh, 7, 0x2EFFFFFF);
        Paint.roundRect(g, sx + 1, sy + 1, sw - 2, 1, 1, 0x66FFFFFF);
        Paint.roundRect(g, sx, sy + sh - 1, sw, 1, 1, 0x55000000);

        // 小小的白色箭头，进一步说明“目标在那个方向”
        int ax = sx + (compact ? 12 : 15);
        int ay = sy + sh / 2;
        drawArrow(g, ax, ay, compact ? 11 : 13, angle, 0xFFFFFFFF);

        String name = fit(mc.font, t.name(), sw - (compact ? 27 : 34));
        g.text(mc.font, name, sx + (compact ? 22 : 27), sy + (compact ? 4 : 6), 0xFFE9FFF4, true);
        String dist = Math.round(distance) + " 格";
        g.text(mc.font, dist, sx + (compact ? 22 : 27), sy + (compact ? 17 : 19), 0xFF9DE3C2, false);

        // 路标杆
        int poleX = sx + sw / 2;
        Paint.roundRect(g, poleX - 1, sy + sh, 2, 11, 1, 0xCCD8EEE2);
        Paint.roundRect(g, poleX - 4, sy + sh + 11, 8, 2, 1, Paint.withAlpha(accent, 150));
    }

    private static void drawArrived(GuiGraphicsExtractor g, Minecraft mc, Target t, int accent) {
        Font font = mc.font;
        String text = "已到达 · " + t.name();
        text = fit(font, text, Math.max(120, g.guiWidth() - 40));
        int w = font.width(text) + 28;
        int x = (g.guiWidth() - w) / 2;
        int y = g.guiHeight() / 2 - 66;
        Paint.shadow(g, x, y, w, 24, 12, 70);
        Paint.roundRect(g, x, y, w, 24, 12, 0xE6153A2A);
        Paint.roundRect(g, x, y, w, 24, 12, Paint.withAlpha(accent, 110));
        Paint.roundRect(g, x + 9, y + 9, 6, 6, 3, 0xFF7EE2B0);
        g.text(font, text, x + 21, y + 8, 0xFFF2FFF8, true);
    }

    private static void drawOtherDimension(GuiGraphicsExtractor g, Minecraft mc, Target t) {
        boolean compact = g.guiWidth() < 360 || g.guiHeight() < 200;
        int w = Math.min(compact ? 198 : 236, g.guiWidth() - 14);
        int h = compact ? 48 : 54;
        int x = 8;
        int y = Math.max(6, Math.min(8 + HudOverlay.lastPanelHeight() + 8, g.guiHeight() - h - 34));
        int accent = LauncherInfo.accentColor();
        Paint.shadow(g, x, y, w, h, 9, 70);
        Paint.roundRect(g, x, y, w, h, 9, 0xE616211C);
        Paint.roundRect(g, x + 5, y + 8, 3, h - 16, 2, accent);
        g.text(mc.font, fit(mc.font, "导航中 · " + t.name(), w - 20), x + 14, y + (compact ? 4 : 6),
                0xFF9CCDB8, false);
        g.text(mc.font, "目标在 " + shortDimension(t.dimension()), x + 14, y + (compact ? 17 : 20),
                0xFFF4FBF7, true);
        g.text(mc.font, String.format("X %.0f  Z %.0f", t.x(), t.z()),
                x + 14, y + (compact ? 31 : 35), 0xFF8FA79E, false);
    }

    /** 小地图上的路线：从玩家位置到目标画一条绿色虚线，目标点画成路标钉。 */
    public static void renderMinimapRoute(GuiGraphicsExtractor g, Minecraft mc,
                                          int x, int y, int size, int radius) {
        Target t = target(mc);
        if (t == null || mc.player == null || mc.level == null) return;
        if (!sameDimension(mc.level.dimension().toString(), t.dimension())) return;
        double dx = t.x() - mc.player.getX();
        double dz = t.z() - mc.player.getZ();
        double dist = Math.hypot(dx, dz);
        if (dist < 1.0) return;
        int cx = x + size / 2;
        int cy = y + size / 2;
        int tx = x + (int) Math.round((t.x() - (mc.player.getX() - radius)) / (2.0 * radius) * size);
        int ty = y + (int) Math.round((t.z() - (mc.player.getZ() - radius)) / (2.0 * radius) * size);
        boolean clipped = tx < x + 3 || tx > x + size - 3 || ty < y + 3 || ty > y + size - 3;
        tx = Math.max(x + 4, Math.min(x + size - 4, tx));
        ty = Math.max(y + 4, Math.min(y + size - 4, ty));

        int steps = Math.max(Math.abs(tx - cx), Math.abs(ty - cy));
        int accent = LauncherInfo.accentColor();
        for (int i = 4; i < steps - 2; i += 6) {
            int px = cx + (tx - cx) * i / Math.max(1, steps);
            int py = cy + (ty - cy) * i / Math.max(1, steps);
            g.fill(px, py, px + 2, py + 2, Paint.withAlpha(accent, 220));
        }
        Paint.roundRect(g, tx - 4, ty - 4, 9, 9, 5, 0xFF0E1A15);
        Paint.roundRect(g, tx - 3, ty - 3, 7, 7, 4, accent);
        if (clipped) {
            int ang = (int) Math.toDegrees(Math.atan2(ty - cy, tx - cx));
            // 边缘用一个亮色小三角提示目标还在更远处
            int ux = (int) Math.round(Math.cos(Math.toRadians(ang)) * 7);
            int uy = (int) Math.round(Math.sin(Math.toRadians(ang)) * 7);
            g.fill(tx + ux - 2, ty + uy - 2, tx + ux + 2, ty + uy + 2, 0xEEFFFFFF);
        }
    }

    private static float relativeAngle(Minecraft mc, double dx, double dz) {
        if (mc.player == null) return 0f;
        double targetYaw = Math.toDegrees(Math.atan2(-dx, dz));
        return wrapDegrees((float) (targetYaw - mc.player.getYRot()));
    }

    private static float wrapDegrees(float degrees) {
        float d = degrees % 360f;
        if (d >= 180f) d -= 360f;
        if (d < -180f) d += 360f;
        return d;
    }

    private static String turnLabel(float rel) {
        float a = Math.abs(rel);
        if (a < 15f) return "直行";
        if (a < 45f) return rel > 0 ? "稍向右" : "稍向左";
        if (a < 105f) return rel > 0 ? "右转" : "左转";
        if (a < 150f) return rel > 0 ? "向右后方" : "向左后方";
        return "掉头";
    }

    private static String etaText(double distance) {
        int seconds = Math.max(1, (int) Math.ceil(distance / 4.3));
        if (seconds < 60) return seconds + " 秒";
        int minutes = seconds / 60;
        int rest = seconds % 60;
        return rest == 0 ? minutes + " 分钟" : minutes + " 分 " + rest + " 秒";
    }

    private static String signed(double value) {
        int v = (int) Math.round(value);
        return (v > 0 ? "+" : "") + v;
    }

    private static String shortDimension(String dimension) {
        if (dimension == null) return "未知维度";
        if (dimension.contains("nether")) return "下界";
        if (dimension.contains("end")) return "末地";
        if (dimension.contains("overworld")) return "主世界";
        return dimension;
    }

    /** 兼容 ResourceKey[...] 和 minecraft:overworld 两种写法。 */
    private static boolean sameDimension(String a, String b) {
        return normalizeDimension(a).equals(normalizeDimension(b));
    }

    private static String normalizeDimension(String dimension) {
        if (dimension == null) return "";
        String d = dimension.trim();
        int slash = d.lastIndexOf("/ ");
        if (d.startsWith("ResourceKey[") && slash >= 0) {
            d = d.substring(slash + 2);
            if (d.endsWith("]")) d = d.substring(0, d.length() - 1);
        }
        return d.trim();
    }

    private static String fit(Font font, String text, int maxWidth) {
        if (font.width(text) <= maxWidth) return text;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            if (font.width(out.toString() + text.charAt(i) + "…") > maxWidth) break;
            out.append(text.charAt(i));
        }
        return out + "…";
    }

    /** 以 (cx,cy) 为中心画一个朝 angle 度（0=上，正=右）的实心箭头。 */
    private static void drawArrow(GuiGraphicsExtractor g, int cx, int cy, int size, float angle, int color) {
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(cx, cy);
        pose.rotate((float) Math.toRadians(angle));
        int shaftW = Math.max(2, size / 6);
        g.fill(-shaftW / 2, -size / 5, shaftW / 2 + 1, size / 2, color);
        int headH = Math.max(5, size / 2);
        for (int i = 0; i < headH; i++) {
            int half = (headH - i) * size / (headH * 2);
            g.fill(-half, -size / 2 + i, half + 1, -size / 2 + i + 1, color);
        }
        pose.popMatrix();
    }
}
