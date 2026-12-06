package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;

import java.awt.FileDialog;
import java.awt.Frame;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * 用 Windows 自己的文件选择框挑一首歌。
 *
 * <p>Minecraft 是 GLFW + LWJGL 全屏窗口，直接在里面起 AWT 弹窗经常被压在游戏后面、
 * 甚至整块失败，所以主路是叫一个 PowerShell 起来开 {@code System.Windows.Forms.OpenFileDialog}
 * （就是资源管理器里"打开"那个框），结果写进临时文件再读回来；只有那条路彻底不通时才退回 AWT。</p>
 *
 * <p>整件过程在后台线程里跑，回调一定回到游戏线程。</p>
 */
public final class MusicPicker {

    private static volatile boolean open;
    private static volatile String lastError;

    private MusicPicker() {
    }

    public static boolean busy() {
        return open;
    }

    /** 上一次弹窗失败的原因；成功或取消时是 null。 */
    public static String lastError() {
        return lastError;
    }

    /** 弹窗选歌；选完（或取消）回调一次，回调在游戏线程上跑，file 为 null 表示没选。 */
    public static void open(Result back) {
        if (open) return;
        open = true;
        lastError = null;
        Thread t = new Thread(() -> {
            File picked = null;
            try {
                picked = pickByShell();
                if (picked == null && lastError == null) {
                    // PowerShell 这条路没结果也没报错 = 用户自己取消了，不必再弹一次
                }
                if (picked == null && lastError != null) {
                    picked = pickByAwt();
                }
            } catch (Throwable e) {
                lastError = "系统选择框打不开";
                picked = null;
            } finally {
                open = false;
            }
            File f = picked;
            Minecraft mc = Minecraft.getInstance();
            if (mc != null) {
                mc.execute(() -> back.accept(f));
            }
        }, "xl-music-picker");
        t.setDaemon(true);
        t.start();
    }

    /** 弹窗选文件夹（设置里「设置音乐文件夹」用）；回调同样回到游戏线程，null 表示没选。 */
    public static void openFolder(Result back) {
        if (open) return;
        open = true;
        lastError = null;
        Thread t = new Thread(() -> {
            File picked = null;
            try {
                picked = pickFolderByShell();
                if (picked == null && lastError != null) picked = pickFolderBySwing();
            } catch (Throwable e) {
                lastError = "系统选择框打不开";
                picked = null;
            } finally {
                open = false;
            }
            File f = picked;
            Minecraft mc = Minecraft.getInstance();
            if (mc != null) {
                mc.execute(() -> back.accept(f));
            }
        }, "xl-folder-picker");
        t.setDaemon(true);
        t.start();
    }

    private static File pickFolderByShell() {
        File tmpDir = new File(System.getProperty("java.io.tmpdir", "."));
        File out = new File(tmpDir, "xiaolizi-pickdir.txt");
        File ps1 = new File(tmpDir, "xiaolizi-pickdir.ps1");
        try {
            out.delete();
            File music = MusicPlayer.folder();
            String start = music != null ? music.getAbsolutePath() : "";
            String outPath = out.getAbsolutePath().replace("'", "''");
            String script = String.join("\r\n",
                    "$ErrorActionPreference = 'Stop'",
                    "Add-Type -AssemblyName System.Windows.Forms | Out-Null",
                    "Add-Type -AssemblyName System.Drawing | Out-Null",
                    "$o = New-Object System.Windows.Forms.Form",
                    "$o.FormBorderStyle = 'None'",
                    "$o.ShowInTaskbar = $false",
                    "$o.TopMost = $true",
                    "$o.Opacity = 0",
                    "$o.StartPosition = 'CenterScreen'",
                    "$o.Size = New-Object System.Drawing.Size(1,1)",
                    "$o.Show()",
                    "$d = New-Object System.Windows.Forms.FolderBrowserDialog",
                    "$d.Description = '选择音乐文件夹'",
                    "$d.ShowNewFolderButton = $true",
                    start.isEmpty() ? "" : "if (Test-Path -LiteralPath '" + start.replace("'", "''") + "') { $d.SelectedPath = '" + start.replace("'", "''") + "' }",
                    "if ($d.ShowDialog($o) -eq [System.Windows.Forms.DialogResult]::OK) {",
                    "  [IO.File]::WriteAllText('" + outPath + "', $d.SelectedPath)",
                    "} else {",
                    "  [IO.File]::WriteAllText('" + outPath + "', '')",
                    "}",
                    "$o.Close()");
            byte[] body = script.getBytes(StandardCharsets.UTF_8);
            byte[] bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
            byte[] all = new byte[bom.length + body.length];
            System.arraycopy(bom, 0, all, 0, bom.length);
            System.arraycopy(body, 0, all, bom.length, body.length);
            Files.write(ps1.toPath(), all);

            Process p = new ProcessBuilder("powershell", "-NoProfile", "-ExecutionPolicy", "Bypass",
                    "-STA", "-File", ps1.getAbsolutePath())
                    .redirectErrorStream(true)
                    .start();
            p.getInputStream().readAllBytes();
            p.waitFor();

            if (!out.isFile()) {
                lastError = "系统选择框打不开";
                return null;
            }
            String text = Files.readString(out.toPath(), StandardCharsets.UTF_8).trim();
            if (text.isEmpty()) return null;
            File f = new File(text);
            return f.isDirectory() ? f : null;
        } catch (Throwable e) {
            lastError = "系统选择框打不开";
            return null;
        } finally {
            try {
                out.delete();
            } catch (Throwable ignored) {
            }
        }
    }

    private static File pickFolderBySwing() {
        File picked = null;
        try {
            javax.swing.JFileChooser fc = new javax.swing.JFileChooser();
            fc.setDialogTitle("选择音乐文件夹");
            fc.setFileSelectionMode(javax.swing.JFileChooser.DIRECTORIES_ONLY);
            File music = MusicPlayer.folder();
            if (music != null && music.isDirectory()) fc.setCurrentDirectory(music);
            if (fc.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) {
                picked = fc.getSelectedFile();
            }
            lastError = null;
        } catch (Throwable e) {
            lastError = "系统选择框打不开";
        }
        return picked != null && picked.isDirectory() ? picked : null;
    }

    /**
     * 叫 PowerShell 开系统对话框。
     *
     * @return 选中的文件；用户取消返回 null 且不设 lastError；这条路不通返回 null 并设 lastError
     */
    private static File pickByShell() {
        File tmpDir = new File(System.getProperty("java.io.tmpdir", "."));
        File out = new File(tmpDir, "xiaolizi-pick.txt");
        File ps1 = new File(tmpDir, "xiaolizi-pick.ps1");
        try {
            out.delete();
            String start = "F:\\音乐";
            File music = MusicPlayer.folder();
            if (music != null && music.isDirectory()) start = music.getAbsolutePath();
            String outPath = out.getAbsolutePath().replace("'", "''");
            String script = String.join("\r\n",
                    "$ErrorActionPreference = 'Stop'",
                    "Add-Type -AssemblyName System.Windows.Forms | Out-Null",
                    "Add-Type -AssemblyName System.Drawing | Out-Null",
                    // 隐形置顶小窗当 owner：不然对话框会开在游戏窗口后面，看着就像"打不开"
                    "$o = New-Object System.Windows.Forms.Form",
                    "$o.FormBorderStyle = 'None'",
                    "$o.ShowInTaskbar = $false",
                    "$o.TopMost = $true",
                    "$o.Opacity = 0",
                    "$o.StartPosition = 'CenterScreen'",
                    "$o.Size = New-Object System.Drawing.Size(1,1)",
                    "$o.Show()",
                    "$d = New-Object System.Windows.Forms.OpenFileDialog",
                    "$d.Title = '选择音乐'",
                    "$d.Filter = '音乐 (*.mp3)|*.mp3|所有文件 (*.*)|*.*'",
                    "$d.CheckFileExists = $true",
                    "$d.InitialDirectory = '" + start.replace("'", "''") + "'",
                    "if ($d.ShowDialog($o) -eq [System.Windows.Forms.DialogResult]::OK) {",
                    "  [IO.File]::WriteAllText('" + outPath + "', $d.FileName)",
                    "} else {",
                    "  [IO.File]::WriteAllText('" + outPath + "', '')",
                    "}",
                    "$o.Close()");
            // PowerShell 5.1 读 UTF-8 要 BOM，否则中文标题会乱码
            byte[] body = script.getBytes(StandardCharsets.UTF_8);
            byte[] bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
            byte[] all = new byte[bom.length + body.length];
            System.arraycopy(bom, 0, all, 0, bom.length);
            System.arraycopy(body, 0, all, bom.length, body.length);
            Files.write(ps1.toPath(), all);

            Process p = new ProcessBuilder("powershell", "-NoProfile", "-ExecutionPolicy", "Bypass",
                    "-STA", "-File", ps1.getAbsolutePath())
                    .redirectErrorStream(true)
                    .start();
            p.getInputStream().readAllBytes();
            p.waitFor();

            if (!out.isFile()) {
                lastError = "系统选择框打不开";
                return null;
            }
            String text = Files.readString(out.toPath(), StandardCharsets.UTF_8).trim();
            if (text.isEmpty()) return null;          // 用户点了取消
            File f = new File(text);
            return f.isFile() ? f : null;
        } catch (Throwable e) {
            lastError = "系统选择框打不开";
            return null;
        } finally {
            try {
                out.delete();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 退路：AWT 自带的文件对话框。 */
    private static File pickByAwt() {
        File picked = null;
        try {
            Frame frame = new Frame("Xiaolizi");
            frame.setAlwaysOnTop(true);
            FileDialog dlg = new FileDialog(frame, "选择音乐", FileDialog.LOAD);
            dlg.setVisible(true);
            String dir = dlg.getDirectory();
            String name = dlg.getFile();
            if (dir != null && name != null && !name.isBlank()) {
                File f = new File(dir, name);
                if (f.isFile()) picked = f;
            }
            dlg.dispose();
            frame.dispose();
        } catch (Throwable e) {
            lastError = "系统选择框打不开";
        }
        if (picked != null) lastError = null;
        return picked;
    }

    @FunctionalInterface
    public interface Result {
        void accept(File file);
    }
}
