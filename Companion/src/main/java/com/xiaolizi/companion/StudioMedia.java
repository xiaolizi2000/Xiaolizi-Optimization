package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;

import org.jcodec.api.FrameGrab;
import org.jcodec.common.io.NIOUtils;
import org.jcodec.common.io.SeekableByteChannel;
import org.jcodec.common.model.Picture;
import org.jcodec.common.model.Size;
import org.jcodec.scale.AWTUtil;

import javax.imageio.ImageIO;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 外部素材：拷贝进项目、探测尺寸/时长、按秒取帧。
 *
 * <p>视频走 JCodec，不依赖系统 ffmpeg；JCodec 支持 H.264/H.265 的 MP4/MOV，
 * 不支持 AV1/WebM 等，遇到不支持的编码会直接把错误显示在素材栏。</p>
 */
public final class StudioMedia {

    private static final Map<String, BufferedImage> FRAME_CACHE = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, BufferedImage> eldest) {
            return size() > 24;
        }
    };

    private StudioMedia() {
    }

    public static boolean supported(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".mp4") || n.endsWith(".mov") || n.endsWith(".m4v")
                || n.endsWith(".webm") || n.endsWith(".mkv") || n.endsWith(".avi")
                || n.endsWith(".av1") || n.endsWith(".ts") || n.endsWith(".m2ts")
                || n.endsWith(".flv") || n.endsWith(".mpg") || n.endsWith(".mpeg")
                || n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg")
                || n.endsWith(".gif") || n.endsWith(".webp")
                || n.endsWith(".wav") || n.endsWith(".mp3") || n.endsWith(".ogg")
                || n.endsWith(".m4a") || n.endsWith(".aac") || n.endsWith(".flac")
                || n.endsWith(".wma");
    }

    /** 导入一个外部文件：复制到项目 media 目录，探测元数据，生成缩略图。 */
    public static StudioProject.Media importFile(StudioProject project, Path source) throws Exception {
        if (source == null || !Files.isRegularFile(source)) throw new IllegalArgumentException("文件不存在");
        String name = source.getFileName().toString();
        if (!supported(name)) throw new IllegalArgumentException("不支持的格式：" + name);
        Files.createDirectories(StudioProject.mediaDir());
        Files.createDirectories(StudioProject.cacheDir());

        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot >= 0) ext = name.substring(dot).toLowerCase(Locale.ROOT);
        String id = StudioProject.newId();
        String safe = name.replaceAll("[\\\\/:*?\"<>|]", "_");
        Path target = StudioProject.mediaDir().resolve(id + "_" + safe);
        Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);

        StudioProject.Media m = new StudioProject.Media();
        m.id = id;
        m.name = name;
        m.path = target.toAbsolutePath().toString();
        m.bytes = Files.size(target);
        String lower = name.toLowerCase(Locale.ROOT);

        if (lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                || lower.endsWith(".gif") || lower.endsWith(".webp")) {
            m.type = "image";
            BufferedImage img = ImageIO.read(target.toFile());
            if (img != null) {
                m.width = img.getWidth();
                m.height = img.getHeight();
            }
            m.duration = 5.0;
            m.thumb = thumbnail(m, img, 0).toString();
        } else if (lower.endsWith(".wav") || lower.endsWith(".mp3") || lower.endsWith(".ogg")
                || lower.endsWith(".m4a") || lower.endsWith(".aac") || lower.endsWith(".flac")
                || lower.endsWith(".wma")) {
            m.type = "audio";
            m.width = 1280;
            m.height = 720;
            double dur = probeAudio(target);
            if (dur <= 0 && StudioFfmpeg.ready()) {
                try {
                    Path proxy = proxyPath(id, ".wav");
                    StudioFfmpeg.toWav(target, proxy);
                    m.path = proxy.toAbsolutePath().toString();
                    m.bytes = Files.size(proxy);
                    dur = probeAudio(proxy);
                } catch (Throwable t) {
                    System.out.println("[xl-import] audio proxy failed: " + t);
                }
            }
            m.duration = dur > 0 ? dur : 5.0;
            m.thumb = "";
        } else {
            m.type = "video";
            boolean decoded = false;
            try {
                probeVideo(m, target);
                BufferedImage first = frame(m, 0.15);
                if (first != null) {
                    m.thumb = thumbnail(m, first, 0).toString();
                    decoded = true;
                }
            } catch (Throwable t) {
                System.out.println("[xl-import] jcodec probe failed, try ffmpeg: " + t);
            }
            if (!decoded) {
                if (!StudioFfmpeg.ready()) {
                    throw new IllegalArgumentException("无法解码该视频（可能是 AV1/WebM）；先在导出面板选择 ffmpeg 文件夹");
                }
                Path proxy = proxyPath(id, ".mp4");
                StudioFfmpeg.makeProxy(target, proxy, 1920, true);
                m.path = proxy.toAbsolutePath().toString();
                m.bytes = Files.size(proxy);
                double[] info = StudioFfmpeg.probe(proxy);
                m.width = info[1] > 0 ? (int) info[1] : 1280;
                m.height = info[2] > 0 ? (int) info[2] : 720;
                m.duration = info[0] > 0.05 ? info[0] : 5.0;
                BufferedImage first = frame(m, 0.15);
                if (first == null) throw new IllegalArgumentException("ffmpeg 转码后仍然无法读取该视频");
                m.thumb = thumbnail(m, first, 0).toString();
            }
            if (m.duration < 0.2) m.duration = 5.0;
        }
        m.fix();
        return m;
    }

    private static double probeAudio(Path file) {
        try (AudioInputStream in = AudioSystem.getAudioInputStream(file.toFile())) {
            AudioFormat fmt = in.getFormat();
            if (fmt != null && fmt.getFrameRate() > 0) {
                return Math.max(0.1, in.getFrameLength() / fmt.getFrameRate());
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private static Path proxyPath(String id, String ext) throws Exception {
        Path dir = StudioProject.cacheDir().resolve("proxy");
        Files.createDirectories(dir);
        return dir.resolve(id + "_proxy" + ext);
    }

    private static void probeVideo(StudioProject.Media m, Path file) throws Exception {        try (SeekableByteChannel ch = NIOUtils.readableChannel(file.toFile())) {
            FrameGrab grab = FrameGrab.createFrameGrab(ch);
            Size dim = grab.getMediaInfo() == null ? null : grab.getMediaInfo().getDim();
            if (dim != null) {
                m.width = Math.max(1, dim.getWidth());
                m.height = Math.max(1, dim.getHeight());
            }
            if (grab.getVideoTrack() != null && grab.getVideoTrack().getMeta() != null) {
                m.duration = Math.max(0.05, grab.getVideoTrack().getMeta().getTotalDuration());
            }
        }
    }

    /** 按素材内秒数取一帧；带一个 24 帧的 LRU，拖动播放头时不至于每帧都重解码。 */
    public static BufferedImage frame(StudioProject.Media m, double sec) {
        if (m == null) return null;
        Path f = m.file();
        if (f == null) return null;
        if ("image".equals(m.type)) {
            String key = m.id + ":img";
            synchronized (FRAME_CACHE) {
                BufferedImage hit = FRAME_CACHE.get(key);
                if (hit != null) return hit;
            }
            try {
                BufferedImage img = ImageIO.read(f.toFile());
                if (img != null) {
                    synchronized (FRAME_CACHE) {
                        FRAME_CACHE.put(key, img);
                    }
                }
                return img;
            } catch (Throwable t) {
                return null;
            }
        }
        if (!"video".equals(m.type)) return null;
        double clamped = Math.max(0.10, Math.min(Math.max(0.10, m.duration - 0.001), sec));
        int frameNo = (int) Math.floor(clamped * 30.0);
        String key = m.id + ":" + frameNo;
        synchronized (FRAME_CACHE) {
            BufferedImage hit = FRAME_CACHE.get(key);
            if (hit != null) return hit;
        }
        try {
            Picture pic = FrameGrab.getFrameAtSec(f.toFile(), clamped);
            BufferedImage img = pic == null ? null : AWTUtil.toBufferedImage(pic);
            if (img != null) {
                synchronized (FRAME_CACHE) {
                    FRAME_CACHE.put(key, img);
                }
            }
            return img;
        } catch (Throwable t) {
            return null;
        }
    }

    public static BufferedImage thumbnail(StudioProject.Media m) {
        if (m == null || m.thumb == null || m.thumb.isBlank()) return null;
        try {
            return ImageIO.read(Path.of(m.thumb).toFile());
        } catch (Throwable t) {
            return null;
        }
    }

    private static Path thumbnail(StudioProject.Media m, BufferedImage src, double sec) throws Exception {
        BufferedImage base = src;
        if (base == null) base = frame(m, sec);
        if (base == null) return Path.of("");
        int tw = 320;
        int th = Math.max(1, (int) Math.round(tw * (double) base.getHeight() / Math.max(1, base.getWidth())));
        BufferedImage out = new BufferedImage(tw, th, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(base, 0, 0, tw, th, null);
        g.dispose();
        Path p = StudioProject.cacheDir().resolve(m.id + ".png");
        ImageIO.write(out, "png", p.toFile());
        return p;
    }

    /** 当前工程里是否已经有同名/同路径素材，避免重复导入。 */
    public static StudioProject.Media existing(StudioProject project, Path source) {
        String abs = source.toAbsolutePath().toString();
        for (StudioProject.Media m : project.media) {
            if (m != null && abs.equals(m.path)) return m;
        }
        return null;
    }

    private static final Map<String, int[]> WAVE_CACHE = new LinkedHashMap<>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, int[]> eldest) {
            return size() > 8;
        }
    };

    /** 音频波形峰值，0..100；只对 Java Sound 能解码的格式有效。 */
    public static int[] waveform(StudioProject.Media m, int buckets) {
        if (m == null || !"audio".equals(m.type)) return null;
        String key = m.id + ":" + buckets;
        synchronized (WAVE_CACHE) {
            int[] hit = WAVE_CACHE.get(key);
            if (hit != null) return hit;
        }
        Path f = m.file();
        if (f == null) return null;
        try (AudioInputStream raw = AudioSystem.getAudioInputStream(f.toFile())) {
            AudioFormat target = new AudioFormat(AudioFormat.Encoding.PCM_SIGNED, 8000, 16, 1, 2, 8000, false);
            try (AudioInputStream in = AudioSystem.getAudioInputStream(target, raw)) {
                byte[] bytes = in.readAllBytes();
                int n = Math.max(1, buckets);
                int[] out = new int[n];
                int frames = Math.max(1, bytes.length / 2);
                for (int i = 0; i < n; i++) {
                    int a = (int) ((long) frames * i / n);
                    int b = (int) ((long) frames * (i + 1) / n);
                    int peak = 0;
                    for (int j = a; j < b; j++) {
                        int v = Math.abs((bytes[j * 2] & 0xFF) | (bytes[j * 2 + 1] << 8));
                        if (v > peak) peak = v;
                    }
                    out[i] = Math.min(100, peak * 100 / 32768);
                }
                synchronized (WAVE_CACHE) {
                    WAVE_CACHE.put(key, out);
                }
                return out;
            }
        } catch (Throwable t) {
            return null;
        }
    }

    public static void clear() {
        synchronized (FRAME_CACHE) {
            FRAME_CACHE.clear();
        }
        synchronized (WAVE_CACHE) {
            WAVE_CACHE.clear();
        }
    }

    public static String sizeText(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024L * 1024) return String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(Locale.ROOT, "%.1f MB", bytes / 1048576.0);
        return String.format(Locale.ROOT, "%.2f GB", bytes / 1073741824.0);
    }
}
