package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.neoforged.fml.ModList;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * 从本机读启动器的"身份证"：版本号、当前版本、主题色、玩家名、游玩统计。
 *
 * <p>启动器若在启动游戏时带上 {@code -Dxiaolizi.launcher.*} 参数，这里就能拿到精确值；
 * 拿不到时退回去扫 {@code launcher.properties}（游戏目录、上级目录、当前工作目录各找一遍）。</p>
 */
public final class LauncherInfo {

    private static final String UNKNOWN = "—";

    public static boolean detected = false;
    public static String launcherVersion = "";
    public static String versionId = "";
    public static String playerName = "";
    public static String accentHex = "";

    public static long playTotalMillis = 0L;
    public static int launches = 0;
    public static int streak = 0;
    public static int bestStreak = 0;

    private static long lastRefresh = 0L;

    private LauncherInfo() {
    }

    public static void refresh() {
        long now = System.currentTimeMillis();
        if (now - lastRefresh < 4000L && lastRefresh != 0L) return;
        lastRefresh = now;

        Properties props = readConfig();
        launcherVersion = first(System.getProperty("xiaolizi.launcher.version"),
                props == null ? null : props.getProperty("launcher.version"), "");
        versionId = first(System.getProperty("xiaolizi.launcher.versionId"),
                props == null ? null : props.getProperty("versionId"), "");
        playerName = first(System.getProperty("xiaolizi.launcher.user"),
                props == null ? null : props.getProperty("username"), "");
        accentHex = first(System.getProperty("xiaolizi.launcher.accent"),
                props == null ? null : props.getProperty("theme.accent"), "");
        detected = props != null || !launcherVersion.isEmpty();

        if (launcherVersion.isEmpty() && detected) launcherVersion = "1.4.x";
        readPlayStats();
    }

    /** 当前正在运行的游戏版本。 */
    public static String versionId() {
        if (!versionId.isEmpty()) return versionId;
        try {
            String launched = Minecraft.getInstance().getLaunchedVersion();
            if (launched != null && !launched.isEmpty()) return launched;
        } catch (Throwable ignored) {
        }
        return UNKNOWN;
    }

    public static String memoryText() {
        long max = Runtime.getRuntime().maxMemory();
        long gb10 = Math.round(max / 1073741824.0 * 10.0);
        String gb = (gb10 / 10) + "." + (gb10 % 10) + " GB";
        long used = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1048576L;
        return gb + " §7（当前占用 " + used + " MB）";
    }

    public static String javaText() {
        String v = System.getProperty("java.version", "?");
        String arch = System.getProperty("os.arch", "?");
        String vendor = System.getProperty("java.vendor", "");
        if (vendor.contains("Oracle")) vendor = "Oracle";
        return "Java " + v + " §7， " + arch + (vendor.isEmpty() ? "" : "，" + vendor);
    }

    public static int modCount() {
        try {
            return ModList.get() == null ? 0 : ModList.get().size();
        } catch (Throwable t) {
            return 0;
        }
    }

    public static String playTotalText() {
        if (playTotalMillis <= 0L) return UNKNOWN;
        return human(playTotalMillis);
    }

    public static String human(long millis) {
        if (millis <= 0L) return "不到 1 分钟";
        long minutes = millis / 60000L;
        if (minutes < 1) return "不到 1 分钟";
        if (minutes < 60) return minutes + " 分钟";
        long hours = minutes / 60L;
        long rest = minutes % 60L;
        return rest == 0 ? hours + " 小时" : hours + " 小时 " + rest + " 分";
    }

    /** 启动器主题色（ARGB）。没有就用 Xiaolizi 默认的多巴胺绿。 */
    public static int accentColor() {
        int themed = Theme.accentOrZero();
        if (themed != 0) return Theme.tintAccent(0xFF000000 | themed);
        String override = CompanionConfig.accentOverride();
        int rgb = parseHex(override);
        if (rgb == 0) rgb = parseHex(accentHex);
        if (rgb == 0) rgb = 0x1FC97A;
        return Theme.tintAccent(0xFF000000 | rgb);
    }

    public static int parseHex(String hex) {
        if (hex == null) return 0;
        String s = hex.trim();
        if (s.startsWith("#")) s = s.substring(1);
        if (s.length() != 6) return 0;
        try {
            return Integer.parseInt(s, 16) & 0xFFFFFF;
        } catch (Exception ex) {
            return 0;
        }
    }

    // ---------------------------------------------------------------- files

    private static Properties readConfig() {
        File explicit = fileOf(System.getProperty("xiaolizi.launcher.config"));
        if (explicit != null) {
            Properties p = load(explicit);
            if (p != null) return p;
        }
        for (File f : candidates()) {
            Properties p = load(f);
            if (p != null) return p;
        }
        return null;
    }

    private static java.util.List<File> candidates() {
        java.util.List<File> list = new java.util.ArrayList<>();
        try {
            File gd = Minecraft.getInstance().gameDirectory;
            if (gd != null) {
                list.add(new File(gd, "launcher.properties"));
                File parent = gd.getParentFile();
                if (parent != null) {
                    list.add(new File(parent, "launcher.properties"));
                    File grand = parent.getParentFile();
                    if (grand != null) list.add(new File(grand, "launcher.properties"));
                }
            }
        } catch (Throwable ignored) {
        }
        list.add(new File(System.getProperty("user.dir", "."), "launcher.properties"));
        return list;
    }

    private static File fileOf(String path) {
        if (path == null || path.isBlank()) return null;
        File f = new File(path);
        return f.isFile() ? f : null;
    }

    private static Properties load(File f) {
        if (f == null || !f.isFile()) return null;
        try (InputStreamReader reader = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
            Properties p = new Properties();
            p.load(reader);
            return p;
        } catch (Exception ex) {
            return null;
        }
    }

    private static void readPlayStats() {
        File f = new File(System.getProperty("user.home", "."),
                ".xiaolizi" + File.separator + "play-stats.properties");
        Properties p = load(f);
        if (p == null) return;
        playTotalMillis = longOf(p.getProperty("totalMillis"));
        launches = (int) longOf(p.getProperty("launches"));
        streak = (int) longOf(p.getProperty("streak"));
        bestStreak = (int) longOf(p.getProperty("bestStreak"));
    }

    private static long longOf(String v) {
        try {
            return Long.parseLong(v == null ? "" : v.trim());
        } catch (Exception ex) {
            return 0L;
        }
    }

    private static String first(String a, String b, String fallback) {
        if (a != null && !a.isBlank()) return a.trim();
        if (b != null && !b.isBlank()) return b.trim();
        return fallback;
    }
}

