package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 两掷定位要塞：在两个整百坐标点附近各扔一颗自己的末影珍珠，
 * 把两次飞行的水平方向当成两条直线，求交点。
 *
 * <p>只采集本地玩家投出的末影珍珠，避免把其他玩家或无关投掷物误算进来。
 * 每次投掷还必须在当前提示点附近，否则不会记录。
 * 两条线夹角越大越准，工具会自动把第二个点选在第一条线的垂直方向上。</p>
 */
public final class StrongholdLocator {

    /** 投掷物类型。 */
    public enum Kind {
        PEARL("末影珍珠");

        public final String label;

        Kind(String label) {
            this.label = label;
        }
    }

    /** 一次投掷：起点 + 水平方向（已归一化）。 */
    public static final class Ray {
        public final double x;
        public final double z;
        public final double dx;
        public final double dz;
        public final long at;
        public final Kind kind;

        Ray(double x, double z, double dx, double dz, long at, Kind kind) {
            this.x = x;
            this.z = z;
            this.dx = dx;
            this.dz = dz;
            this.at = at;
            this.kind = kind;
        }

        /** 水平朝向，北为 0°，顺时针。 */
        public double yaw() {
            return (Math.toDegrees(Math.atan2(dx, -dz)) + 360) % 360;
        }
    }

    /** 整百坐标点。 */
    public static final class Point {
        public final int x;
        public final int z;

        Point(int x, int z) {
            this.x = x;
            this.z = z;
        }

        public double distanceTo(double px, double pz) {
            double dx = x - px;
            double dz = z - pz;
            return Math.sqrt(dx * dx + dz * dz);
        }
    }

    private static final List<Ray> RAYS = new ArrayList<>();
    private static final Set<Integer> SEEN = new HashSet<>();
    private static final double POINT_TOLERANCE = 16.0;
    /**
     * 第二个提示点离第一个点的横向距离。200 格时，1400 格外的要塞视线夹角只有约 8°，
     * 会被下面 12° 的门槛直接判死，所以拉开到 300 格。
     */
    private static final double SECOND_OFFSET = 300.0;
    /** 低于这个夹角，交点误差已经大到没有参考价值。 */
    private static final double MIN_ANGLE = 5.0;
    private static final double GOOD_ANGLE = 30.0;
    private static final double FAIR_ANGLE = 15.0;
    private static ClientLevel trackedLevel;
    private static Point p1;
    private static Point p2;
    /** 第二个点是否还允许自动挪（第一颗扔出后挪到垂直方向；自检里手动指定的点不挪）。 */
    private static boolean p2Auto = true;
    private static double estX;
    private static double estZ;
    private static boolean hasEstimate;
    private static double bestAngle;
    private static String note = "";

    private StrongholdLocator() {
    }

    /** 每 tick 扫描客户端世界里本地玩家新投出的末影珍珠。 */
    public static void tick(Minecraft mc) {
        ClientLevel level = mc.level;
        if (level == null) {
            SEEN.clear();
            trackedLevel = null;
            return;
        }
        if (trackedLevel != level) {
            clear();
            trackedLevel = level;
            plan(mc);
        }
        if (mc.player == null) return;
        for (Entity e : level.entitiesForRendering()) {
            if (!(e instanceof ThrownEnderpearl pearl) || pearl.getOwner() != mc.player) continue;
            int id = pearl.getId();
            if (!SEEN.add(id)) continue;
            Vec3 v = pearl.getDeltaMovement();
            double len = Math.hypot(v.x, v.z);
            if (len < 1.0E-4) {
                SEEN.remove(id);
                continue;
            }
            accept(pearl.getX(), pearl.getZ(), v.x / len, v.z / len, Kind.PEARL);
        }
    }

    private static void accept(double x, double z, double dx, double dz, Kind kind) {
        Minecraft mc = Minecraft.getInstance();
        plan(mc);
        if (hasEstimate) return;
        Point target = RAYS.isEmpty() ? p1 : p2;
        if (target == null) {
            note = "无法确定当前投掷点，请重新选点";
            return;
        }
        double distance = target.distanceTo(x, z);
        if (distance > POINT_TOLERANCE) {
            note = String.format("请在提示点 X %d Z %d 附近（%.0f 格内）投掷", target.x, target.z,
                    POINT_TOLERANCE);
            return;
        }
        Ray ray = new Ray(x, z, dx, dz, System.currentTimeMillis(), kind);
        if (RAYS.isEmpty()) {
            RAYS.add(ray);
        } else if (RAYS.size() == 1) {
            RAYS.add(ray);
        } else {
            // Invalid second throws can be retried from the same waypoint.
            RAYS.set(1, ray);
        }
        if (RAYS.size() == 1 && p1 != null && p2Auto) {
            // 第一颗的方向出来了，把第二个点挪到这条线的垂直方向，夹角更大
            p2 = perpendicularSecond(mc, p1, RAYS.get(0));
        }
        solve();
    }

    private static double distanceSq(Ray r, double x, double z) {
        double ax = r.x - x;
        double az = r.z - z;
        return ax * ax + az * az;
    }

    /** 自检用：按当前引导点添加一条模拟珍珠射线。 */
    public static void addRay(double x, double z, double dx, double dz) {
        accept(x, z, dx, dz, Kind.PEARL);
    }

    /** 按玩家当前站位给出第一个整百点；第二个点等第一颗珍珠的方向出来后再定。 */
    public static void plan(Minecraft mc) {
        if (mc.player == null) return;
        if (p1 == null) p1 = grid(mc.player.getX(), mc.player.getZ());
    }

    /** 重新取点：清空记录，按现在站的位置再给两个整百点。 */
    public static void replan(Minecraft mc) {
        RAYS.clear();
        SEEN.clear();
        p1 = null;
        p2 = null;
        hasEstimate = false;
        note = "";
        p2Auto = true;
        plan(mc);
    }

    private static Point grid(double x, double z) {
        return new Point((int) (Math.round(x / 100.0) * 100), (int) (Math.round(z / 100.0) * 100));
    }

    private static Point defaultSecond(Point a) {
        // 还不知道要塞在哪，先用对角方向，保证和第二颗的视线有个像样的夹角
        return new Point(a.x + (int) SECOND_OFFSET, a.z + (int) SECOND_OFFSET);
    }

    private static Point perpendicularSecond(Minecraft mc, Point a, Ray r) {
        double px = -r.dz;
        double pz = r.dx;
        Point c1 = grid(a.x + px * SECOND_OFFSET, a.z + pz * SECOND_OFFSET);
        Point c2 = grid(a.x - px * SECOND_OFFSET, a.z - pz * SECOND_OFFSET);
        if (c1.distanceTo(a.x, a.z) < 60) c1 = defaultSecond(a);
        if (c2.distanceTo(a.x, a.z) < 60) {
            c2 = new Point(a.x - (int) SECOND_OFFSET, a.z - (int) SECOND_OFFSET);
        }
        double d1 = mc.player == null ? 0 : c1.distanceTo(mc.player.getX(), mc.player.getZ());
        double d2 = mc.player == null ? 0 : c2.distanceTo(mc.player.getX(), mc.player.getZ());
        return d1 <= d2 ? c1 : c2;
    }

    /** 求两次投掷方向射线的交点；无效时保留第二次投掷以便在第二点重试。 */
    private static void solve() {
        hasEstimate = false;
        bestAngle = 0;
        if (RAYS.isEmpty()) {
            note = "还没有投掷记录";
            return;
        }
        if (RAYS.size() < 2) {
            note = "已记录 1/2 次投掷";
            return;
        }
        Ray a = RAYS.get(0);
        Ray b = RAYS.get(1);
        double sep = Math.sqrt(distanceSq(a, b.x, b.z));
        if (sep < 60) {
            note = "两次投掷点太近，请检查第二个整百点";
            return;
        }
        double cross = a.dx * b.dz - a.dz * b.dx;
        double angle = Math.toDegrees(Math.asin(Math.min(1, Math.abs(cross))));
        if (angle < MIN_ANGLE) {
            note = String.format("两条线夹角只有 %.1f°，交点误差会很大，请重新选点再投", angle);
            return;
        }
        double ex = b.x - a.x;
        double ez = b.z - a.z;
        double t = (ex * b.dz - ez * b.dx) / cross;
        double u = (ex * a.dz - ez * a.dx) / cross;
        if (t <= 0 || u <= 0) {
            note = "交点不在两颗珍珠飞行的前方，请确认都朝向要塞";
            return;
        }
        bestAngle = angle;
        estX = a.x + a.dx * t;
        estZ = a.z + a.dz * t;
        hasEstimate = true;
        note = quality(bestAngle);
    }

    private static String quality(double angle) {
        if (angle >= GOOD_ANGLE) return String.format("夹角 %.0f°，精度较好", angle);
        if (angle >= FAIR_ANGLE) return String.format("夹角 %.0f°，精度一般，换更远的第二点会更准", angle);
        return String.format("夹角 %.0f°，误差可能较大，建议换更远的第二点", angle);
    }

    public static boolean hasEstimate() {
        return hasEstimate;
    }

    /** HUD 只在这项功能真的开始用（至少投过一颗）后显示，避免一进世界就常驻。 */
    public static boolean started() {
        return !RAYS.isEmpty() || hasEstimate;
    }

    public static double x() {
        return estX;
    }

    public static double z() {
        return estZ;
    }

    public static double angle() {
        return bestAngle;
    }

    public static Point point1() {
        return p1;
    }

    public static Point point2() {
        return p2;
    }

    public static List<Ray> rays() {
        return RAYS;
    }

    public static String note() {
        return note;
    }

    /** 玩家到估算点的直线距离（米）。 */
    public static double distanceFrom(Minecraft mc) {
        if (!hasEstimate || mc.player == null) return -1;
        double dx = estX - mc.player.getX();
        double dz = estZ - mc.player.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** 估算点相对玩家的方位（八向中文）。 */
    public static String bearing(double tx, double tz, Minecraft mc) {
        if (mc.player == null) return "—";
        double dx = tx - mc.player.getX();
        double dz = tz - mc.player.getZ();
        double deg = (Math.toDegrees(Math.atan2(dx, -dz)) + 360) % 360;
        String[] names = {"北", "东北", "东", "东南", "南", "西南", "西", "西北"};
        int idx = (int) Math.round(deg / 45.0) % 8;
        return names[idx] + String.format("（%.0f°）", deg);
    }

    public static String bearing(Minecraft mc) {
        return hasEstimate ? bearing(estX, estZ, mc) : "—";
    }

    /** HUD 上的一行提示：下一步该去哪、还差什么。 */
    public static String statusLine(Minecraft mc) {
        if (hasEstimate) {
            return String.format("要塞 ≈ X %.0f Z %.0f，%s，%.0f 格", estX, estZ,
                    bearing(mc), distanceFrom(mc));
        }
        if (p1 == null) return "要塞定位：打开工具箱「要塞定位」";
        if (RAYS.isEmpty()) {
            return String.format("去 X %d Z %d 扔第一颗（%s %.0f 格）", p1.x, p1.z,
                    bearing(p1.x, p1.z, mc), p1.distanceTo(mc.player == null ? 0 : mc.player.getX(),
                            mc.player == null ? 0 : mc.player.getZ()));
        }
        if (p2 != null) {
            return String.format("第一颗已记，去 X %d Z %d 扔第二颗", p2.x, p2.z);
        }
        return "第一颗已记，换个位置再扔一颗";
    }

    public static String detail() {
        StringBuilder sb = new StringBuilder();
        if (p1 != null) sb.append("建议点一 X ").append(p1.x).append(" Z ").append(p1.z);
        if (p2 != null) sb.append("；建议点二 X ").append(p2.x).append(" Z ").append(p2.z);
        sb.append("；已记录 ").append(RAYS.size()).append(" 次投掷");
        if (hasEstimate) {
            sb.append(String.format("；交点 X %.0f / Z %.0f", estX, estZ));
        }
        if (!note.isEmpty()) sb.append("；").append(note);
        return sb.toString();
    }

    public static void clear() {
        RAYS.clear();
        SEEN.clear();
        p1 = null;
        p2 = null;
        hasEstimate = false;
        bestAngle = 0;
        note = "";
        p2Auto = true;
    }

    /**
     * 自检：模拟 300 格横向偏移、要塞在 2000 格外的情况（夹角约 8.5°）。
     * 旧版 12° 门槛会把这种真实场景判成“夹角太小”，现在应当能正常给出交点。
     */
    public static void debugSeed() {
        clear();
        p1 = new Point(0, 0);
        p2 = new Point(300, 0);
        p2Auto = false;
        double bLen = Math.sqrt(300.0 * 300.0 + 2000.0 * 2000.0);
        accept(0, 0, 0, 1, Kind.PEARL);
        accept(300, 0, -300.0 / bLen, 2000.0 / bLen, Kind.PEARL);
    }
}
