package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.neoforged.fml.loading.FMLPaths;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.FileOutputStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * 启动器 ↔ 游戏 的音乐设置同步。
 *
 * <p>两边共用游戏目录里的 {@code launcher.properties} 的 {@code music.*} 几个键：
 * 启动器保存设置时写进去（启动游戏时再刷一遍），游戏这边每 2 秒看一眼这个文件，
 * 发现文件被改过就把值搬进自己的配置；游戏里改了音乐设置也立刻写回去，
 * 这样启动器下次打开/刷新就能看到同样的值。</p>
 */
public final class MusicSync {

    private static File file;
    private static long lastStamp = -1L;
    private static int ticker;
    /** 第一次拉取完成前，游戏侧任何回写都先压住，免得用旧值盖掉启动器刚写进去的设置。 */
    private static boolean pulledOnce;

    private MusicSync() {
    }

    /** 游戏目录下的 launcher.properties（跟 LauncherInfo 用的是同一个文件）。 */
    public static File file() {
        if (file != null) return file;
        String explicit = System.getProperty("xiaolizi.launcher.config");
        if (explicit != null && !explicit.isBlank()) {
            file = new File(explicit);
            return file;
        }
        try {
            File gd = FMLPaths.GAMEDIR.get().toFile();
            file = new File(gd, "launcher.properties");
        } catch (Throwable t) {
            file = new File("launcher.properties");
        }
        return file;
    }

    /** 每 40 tick（2 秒）看一次文件有没有被启动器改过；启动后第一次不管时间戳都拉一遍。 */
    public static void tick() {
        if (++ticker % 40 != 0) return;
        try {
            File f = file();
            if (!f.isFile()) { pulledOnce = true; return; }
            if (!pulledOnce) {
                pulledOnce = true;
                lastStamp = f.lastModified();
                pull();
                return;
            }
            long stamp = f.lastModified();
            if (stamp == lastStamp) return;
            lastStamp = stamp;
            pull();
        } catch (Throwable ignored) {
        }
    }

    /** 把文件里的 music.* 搬进游戏配置（只在值真的不一样时才写）。 */
    public static void pull() {
        Properties p = load();
        if (p == null) return;
        boolean changed = false;
        try {
            String v = p.getProperty("music.enabled");
            if (v != null && CompanionClientConfig.MUSIC.get() != bool(v)) {
                CompanionClientConfig.MUSIC.set(bool(v));
                changed = true;
            }
            v = p.getProperty("music.volume");
            if (v != null) {
                int want = clampInt(v, 0, 100, -1);
                if (want >= 0 && CompanionClientConfig.MUSIC_VOLUME.get() != want) {
                    CompanionClientConfig.MUSIC_VOLUME.set(want);
                    changed = true;
                }
            }
            v = p.getProperty("music.folder");
            if (v != null && !v.isBlank() && !v.trim().equals(CompanionClientConfig.MUSIC_FOLDER.get())) {
                CompanionClientConfig.MUSIC_FOLDER.set(v.trim());
                changed = true;
            }
            v = p.getProperty("music.cardSeconds");
            if (v != null) {
                int want = clampInt(v, 0, 120, -1);
                if (want >= 0 && CompanionClientConfig.MUSIC_CARD_SECONDS.get() != want) {
                    CompanionClientConfig.MUSIC_CARD_SECONDS.set(want);
                    changed = true;
                }
            }
            v = p.getProperty("music.cardAnim");
            if (v != null) {
                double want = clampDouble(v, 0.2, 6.0, -1);
                if (want > 0 && Math.abs(CompanionClientConfig.MUSIC_CARD_ANIM.get() - want) > 0.01) {
                    CompanionClientConfig.MUSIC_CARD_ANIM.set(want);
                    changed = true;
                }
            }
            v = p.getProperty("music.flatBar");
            if (v != null && CompanionClientConfig.MUSIC_FLAT.get() != bool(v)) {
                CompanionClientConfig.MUSIC_FLAT.set(bool(v));
                changed = true;
            }
            v = p.getProperty("music.duckVanilla");
            if (v != null && CompanionClientConfig.MUSIC_DUCK.get() != bool(v)) {
                CompanionClientConfig.MUSIC_DUCK.set(bool(v));
                changed = true;
            }
            v = p.getProperty("music.loop");
            if (v != null && !v.isBlank() && !v.trim().equals(CompanionClientConfig.MUSIC_LOOP.get())) {
                CompanionClientConfig.MUSIC_LOOP.set(v.trim());
                changed = true;
            }
            v = p.getProperty("music.deepScan");
            if (v != null && CompanionClientConfig.MUSIC_DEEP.get() != bool(v)) {
                CompanionClientConfig.MUSIC_DEEP.set(bool(v));
                changed = true;
            }
            v = p.getProperty("music.modCaption");
            if (v != null && CompanionClientConfig.MOD_CAPTION.get() != bool(v)) {
                CompanionClientConfig.MOD_CAPTION.set(bool(v));
                changed = true;
            }
        } catch (Throwable ignored) {
        }
        if (!changed) return;
        try {
            CompanionClientConfig.SPEC.save();
        } catch (Throwable ignored) {
        }
        // 曲库相关的值变了就重扫、接着放
        try {
            MusicPlayer.reload();
            MusicHud.reopenCard();
        } catch (Throwable ignored) {
        }
    }

    /** 游戏里改了设置：把当前值写回文件，启动器下次打开就是同一份。 */
    public static void push() {
        if (!pulledOnce) return;
        try {
            File f = file();
            Properties p = load();
            if (p == null) p = new Properties();
            p.setProperty("music.enabled", Boolean.toString(CompanionClientConfig.MUSIC.get()));
            p.setProperty("music.volume", Integer.toString(CompanionClientConfig.MUSIC_VOLUME.get()));
            p.setProperty("music.folder", CompanionClientConfig.MUSIC_FOLDER.get());
            p.setProperty("music.cardSeconds", Integer.toString(CompanionClientConfig.MUSIC_CARD_SECONDS.get()));
            p.setProperty("music.cardAnim", Double.toString(CompanionClientConfig.MUSIC_CARD_ANIM.get()));
            p.setProperty("music.flatBar", Boolean.toString(CompanionClientConfig.MUSIC_FLAT.get()));
            p.setProperty("music.duckVanilla", Boolean.toString(CompanionClientConfig.MUSIC_DUCK.get()));
            p.setProperty("music.loop", CompanionClientConfig.MUSIC_LOOP.get());
            p.setProperty("music.deepScan", Boolean.toString(CompanionClientConfig.MUSIC_DEEP.get()));
            p.setProperty("music.modCaption", Boolean.toString(CompanionClientConfig.MOD_CAPTION.get()));
            File parent = f.getParentFile();
            if (parent != null && !parent.isDirectory()) parent.mkdirs();
            try (Writer w = new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8)) {
                p.store(w, "Xiaolizi launcher / companion shared settings");
            }
            lastStamp = f.lastModified();
        } catch (Throwable ignored) {
        }
    }

    // ---------------------------------------------------------------- 小工具

    private static Properties load() {
        File f = file();
        if (!f.isFile()) return null;
        try (InputStreamReader r = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
            Properties p = new Properties();
            p.load(r);
            return p;
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean bool(String v) {
        return v != null && ("true".equalsIgnoreCase(v.trim()) || "1".equals(v.trim()) || "on".equalsIgnoreCase(v.trim()));
    }

    private static int clampInt(String v, int min, int max, int fallback) {
        try {
            int n = (int) Math.round(Double.parseDouble(v.trim()));
            return Math.max(min, Math.min(max, n));
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static double clampDouble(String v, double min, double max, double fallback) {
        try {
            double n = Double.parseDouble(v.trim());
            return Math.max(min, Math.min(max, n));
        } catch (Throwable t) {
            return fallback;
        }
    }

    /** 知道游戏目录时（客户端启动那一刻）顺手记住路径。 */
    public static void useGameDir(Minecraft mc) {
        try {
            if (file != null) return;
            File gd = mc.gameDirectory;
            if (gd != null) file = new File(gd, "launcher.properties");
        } catch (Throwable ignored) {
        }
    }
}
