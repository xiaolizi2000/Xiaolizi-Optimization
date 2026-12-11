package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Opens a native image/video picker without blocking the game thread. */
public final class TitleBackgroundPicker {

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("xiaolizi-title-background-picker");
    private static volatile boolean open;
    private static volatile String lastError;

    private TitleBackgroundPicker() {
    }

    public static boolean busy() {
        return open;
    }

    /** 上一次弹窗失败的原因；成功或取消时是 null。 */
    public static String lastError() {
        return lastError;
    }

    public static void open(Callback callback) {
        if (open) return;
        open = true;
        lastError = null;
        Thread picker = new Thread(() -> {
            File selected = null;
            try {
                try {
                    selected = pickWithPowerShell();
                } catch (Exception e) {
                    lastError = "系统选择框打不开";
                    LOG.warn("[xl-title] Windows 背景选择框不可用，改用 Java 文件选择器", e);
                    selected = pickWithSwing();
                }
                if (selected != null) lastError = null;
            } catch (RuntimeException e) {
                lastError = "系统选择框打不开";
                LOG.warn("[xl-title] 打开背景文件选择器失败", e);
            } finally {
                open = false;
                try {
                    Files.deleteIfExists(outputFile());
                    Files.deleteIfExists(new File(System.getProperty("java.io.tmpdir", "."),
                            "xiaolizi-title-background.ps1").toPath());
                } catch (Exception e) {
                    LOG.warn("[xl-title] 无法清理背景选择器临时文件", e);
                }
            }
            File result = selected;
            Minecraft mc = Minecraft.getInstance();
            if (mc != null) mc.execute(() -> callback.accept(result));
        }, "xl-title-background-picker");
        picker.setDaemon(true);
        picker.start();
    }

    private static File pickWithPowerShell() throws Exception {
        File output = outputFile().toFile();
        Files.deleteIfExists(output.toPath());
        File scriptFile = new File(System.getProperty("java.io.tmpdir", "."), "xiaolizi-title-background.ps1");
        File configured = new File(CompanionClientConfig.TITLE_BACKGROUND.get());
        File start = configured.isFile() ? configured.getParentFile() : Minecraft.getInstance().gameDirectory;
        String outPath = output.getAbsolutePath().replace("'", "''");
        String startPath = start.getAbsolutePath().replace("'", "''");
        String script = String.join("\r\n",
                "$ErrorActionPreference = 'Stop'",
                "Add-Type -AssemblyName System.Windows.Forms | Out-Null",
                "$o = New-Object System.Windows.Forms.Form",
                "$o.FormBorderStyle = 'None'",
                "$o.ShowInTaskbar = $false",
                "$o.TopMost = $true",
                "$o.Opacity = 0",
                "$o.StartPosition = 'CenterScreen'",
                "$o.Size = New-Object System.Drawing.Size(1,1)",
                "$o.Show()",
                "$d = New-Object System.Windows.Forms.OpenFileDialog",
                "$d.Title = '选择标题背景'",
                "$d.Filter = '背景图片或视频 (*.png;*.jpg;*.jpeg;*.bmp;*.mp4)|*.png;*.jpg;*.jpeg;*.bmp;*.mp4|所有文件 (*.*)|*.*'",
                "$d.CheckFileExists = $true",
                "$d.InitialDirectory = '" + startPath + "'",
                "if ($d.ShowDialog($o) -eq [System.Windows.Forms.DialogResult]::OK) {",
                "  [IO.File]::WriteAllText('" + outPath + "', $d.FileName)",
                "} else {",
                "  [IO.File]::WriteAllText('" + outPath + "', '')",
                "}",
                "$o.Close()");
        byte[] body = script.getBytes(StandardCharsets.UTF_8);
        byte[] content = new byte[body.length + 3];
        content[0] = (byte) 0xEF;
        content[1] = (byte) 0xBB;
        content[2] = (byte) 0xBF;
        System.arraycopy(body, 0, content, 3, body.length);
        Files.write(scriptFile.toPath(), content);

        Process process = new ProcessBuilder("powershell", "-NoProfile", "-ExecutionPolicy", "Bypass",
                "-STA", "-File", scriptFile.getAbsolutePath()).redirectErrorStream(true).start();
        process.getInputStream().readAllBytes();
        if (process.waitFor() != 0) throw new IllegalStateException("PowerShell 背景选择框退出失败");
        if (!output.isFile()) throw new IllegalStateException("PowerShell 背景选择框未返回结果");
        String path = Files.readString(output.toPath(), StandardCharsets.UTF_8).trim();
        return path.isEmpty() ? null : new File(path);
    }

    private static File pickWithSwing() {
        javax.swing.JFileChooser chooser = new javax.swing.JFileChooser();
        chooser.setDialogTitle("选择标题背景");
        chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(
                "PNG / JPG / BMP / MP4", "png", "jpg", "jpeg", "bmp", "mp4"));
        File current = new File(CompanionClientConfig.TITLE_BACKGROUND.get());
        if (current.isFile()) chooser.setCurrentDirectory(current.getParentFile());
        return chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION
                ? chooser.getSelectedFile() : null;
    }

    private static java.nio.file.Path outputFile() {
        return new File(System.getProperty("java.io.tmpdir", "."), "xiaolizi-title-background.txt").toPath();
    }

    @FunctionalInterface
    public interface Callback {
        void accept(File file);
    }
}
