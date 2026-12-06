package com.xiaolizi.companion;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

/**
 * 文件相关的小工具：人看的体积、拖进来的文件怎么落盘、怎么用系统资源管理器打开。
 *
 * <p>只依赖 JDK，不碰游戏类，方便单独测。所有方法都吞异常并把原因回给界面显示，
 * 不让一次复制失败把游戏带走。</p>
 */
public final class FileUtil {

    private FileUtil() {
    }

    /** 1536 → "1.5 KB"，给列表右侧显示。 */
    public static String size(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double k = bytes / 1024.0;
        if (k < 1024) return String.format(Locale.ROOT, "%.1f KB", k);
        double m = k / 1024.0;
        if (m < 1024) return String.format(Locale.ROOT, "%.1f MB", m);
        return String.format(Locale.ROOT, "%.2f GB", m / 1024.0);
    }

    public static boolean isAudio(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".mp3") || n.endsWith(".lrc");
    }

    public static boolean isArchive(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".zip") || n.endsWith(".tar.gz") || n.endsWith(".tgz")
                || n.endsWith(".jar") || n.endsWith(".exe") || n.endsWith(".7z") || n.endsWith(".rar");
    }

    /**
     * 把拖进窗口的文件复制到目标目录；同名就自动加 (2)、(3)，不覆盖玩家已有的东西。
     *
     * @return null 表示成功，否则是给人看的原因
     */
    public static String copyInto(Path source, File dir) {
        try {
            File src = source.toFile();
            if (!dir.isDirectory() && !dir.mkdirs()) return "建不了文件夹：" + dir.getName();
            if (src.isDirectory()) return copyTree(src, dir);
            File target = unique(new File(dir, src.getName()));
            try (InputStream in = Files.newInputStream(source);
                 OutputStream out = Files.newOutputStream(target.toPath())) {
                in.transferTo(out);
            }
            return null;
        } catch (Throwable t) {
            return "复制失败：" + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
        }
    }

    private static String copyTree(File srcDir, File dstDir) {
        File target = new File(dstDir, srcDir.getName());
        int n = 2;
        while (target.exists()) {
            target = new File(dstDir, srcDir.getName() + " (" + n++ + ")");
        }
        if (!target.mkdirs()) return "建不了文件夹：" + target.getName();
        File[] kids = srcDir.listFiles();
        if (kids != null) {
            for (File k : kids) {
                String err = copyInto(k.toPath(), target);
                if (err != null) return err;
            }
        }
        return null;
    }

    private static File unique(File f) {
        if (!f.exists()) return f;
        String name = f.getName();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 2; i < 1000; i++) {
            File alt = new File(f.getParentFile(), base + " (" + i + ")" + ext);
            if (!alt.exists()) return alt;
        }
        return f;
    }

    /** 用系统资源管理器打开（文件夹会直接进去，文件会用默认程序打开）。 */
    public static boolean openInSystem(File f) {
        if (f == null) return false;
        try {
            if (java.awt.Desktop.isDesktopSupported()) {
                java.awt.Desktop d = java.awt.Desktop.getDesktop();
                if (d.isSupported(java.awt.Desktop.Action.OPEN)) {
                    d.open(f);
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            ProcessBuilder pb;
            if (os.contains("win")) pb = new ProcessBuilder("explorer.exe", f.getAbsolutePath());
            else if (os.contains("mac")) pb = new ProcessBuilder("open", f.getAbsolutePath());
            else pb = new ProcessBuilder("xdg-open", f.getAbsolutePath());
            pb.start();
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 目录体积（只算一层，太深的跳过），给列表右侧显示。 */
    public static long dirSize(File dir) {
        File[] fs = dir.listFiles();
        if (fs == null) return 0;
        long sum = 0;
        for (File f : fs) {
            if (f.isFile()) sum += f.length();
        }
        return sum;
    }

    /** 只保留路径最后一段（用于标题栏显示）。 */
    public static String shortPath(File dir) {
        try {
            String p = dir.getAbsolutePath();
            if (p.length() <= 48) return p;
            return "…" + p.substring(p.length() - 46);
        } catch (Throwable t) {
            return "";
        }
    }

    static void move(Path from, Path to) {
        try {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) {
        }
    }
}
