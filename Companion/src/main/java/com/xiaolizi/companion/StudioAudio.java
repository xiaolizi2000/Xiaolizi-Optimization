package com.xiaolizi.companion;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 音频导出：有 ffmpeg 时，把时间线上的音频素材、以及视频自带的音轨
 * 混成 44.1kHz / 16bit / 双声道 WAV，再由 {@link StudioFfmpeg} 合进 MP4。
 *
 * <p>没有 ffmpeg 时仍然只导出显式音频素材，作为导出面板里的降级路径。</p>
 */
public final class StudioAudio {

    private static final int RATE = 44100;

    private StudioAudio() {
    }

    public static boolean hasAudio(StudioProject p) {
        for (StudioProject.Clip c : p.clips) {
            if (c == null || c.muted) continue;
            if (c.track >= 0 && c.track < p.trackMute.length && p.trackMute[c.track]) continue;
            StudioProject.Media m = p.findMedia(c.mediaId);
            if (m == null) continue;
            if ("audio".equals(m.type)) return true;
            if ("video".equals(m.type) && StudioFfmpeg.ready()) {
                Path f = m.file();
                if (f != null && StudioFfmpeg.hasAudioStream(f)) return true;
            }
        }
        return false;
    }

    public static File sidecarFor(File mp4) {
        String name = mp4.getName();
        int dot = name.lastIndexOf('.');
        if (dot > 0) name = name.substring(0, dot);
        return new File(mp4.getParentFile(), name + ".wav");
    }

    /** 把音轨片段混成一个 44.1kHz / 16bit / 双声道 WAV。 */
    public static File exportWav(StudioProject p, double start, double end, File out) throws Exception {
        int frames = Math.max(1, (int) Math.round((end - start) * RATE));
        short[] mix = new short[frames * 2];
        List<Path> temps = new ArrayList<>();
        try {
            for (StudioProject.Clip c : p.clips) {
                if (c == null || c.muted) continue;
                if (c.track >= 0 && c.track < p.trackMute.length && p.trackMute[c.track]) continue;
                StudioProject.Media m = p.findMedia(c.mediaId);
                if (m == null) continue;
                Path f = m.file();
                if (f == null || !Files.isRegularFile(f)) continue;

                if ("audio".equals(m.type)) {
                    mixClip(mix, c, start, end, f.toFile(), false);
                } else if ("video".equals(m.type) && StudioFfmpeg.ready()) {
                    double clipStart = Math.max(start, c.start);
                    double clipEnd = Math.min(end, c.start + c.length);
                    if (clipEnd <= clipStart) continue;
                    if (!StudioFfmpeg.hasAudioStream(f)) continue;
                    try {
                        Path tmp = StudioProject.cacheDir().resolve("audio-" + c.id + "-" + System.nanoTime() + ".wav");
                        Files.createDirectories(tmp.getParent());
                        StudioFfmpeg.extractAudio(f, c.srcIn, Math.max(0.01, c.length * Math.max(0.05, c.speed)), tmp, c.speed);
                        temps.add(tmp);
                        mixClip(mix, c, start, end, tmp.toFile(), true);
                    } catch (Throwable t) {
                        System.out.println("[xl-audio] video track failed: " + t);
                    }
                }
            }
            byte[] bytes = new byte[mix.length * 2];
            for (int i = 0; i < mix.length; i++) {
                bytes[i * 2] = (byte) (mix[i] & 0xFF);
                bytes[i * 2 + 1] = (byte) ((mix[i] >> 8) & 0xFF);
            }
            AudioFormat fmt = new AudioFormat(AudioFormat.Encoding.PCM_SIGNED, RATE, 16, 2, 4, RATE, false);
            try (AudioInputStream ais = new AudioInputStream(new ByteArrayInputStream(bytes), fmt, frames)) {
                Files.createDirectories(out.getParentFile().toPath());
                AudioSystem.write(ais, javax.sound.sampled.AudioFileFormat.Type.WAVE, out);
            }
        } finally {
            for (Path t : temps) {
                try {
                    Files.deleteIfExists(t);
                } catch (Throwable ignored) {
                }
            }
        }
        return out;
    }

    private static void mixClip(short[] mix, StudioProject.Clip c,
                                double start, double end, File file, boolean fromZero) {
        double clipStart = Math.max(start, c.start);
        double clipEnd = Math.min(end, c.start + c.length);
        if (clipEnd <= clipStart) return;
        try (AudioInputStream raw = AudioSystem.getAudioInputStream(file)) {
            AudioFormat base = raw.getFormat();
            AudioFormat target = new AudioFormat(AudioFormat.Encoding.PCM_SIGNED, RATE, 16, 2, 4, RATE, false);
            try (AudioInputStream in = AudioSystem.getAudioInputStream(target, raw)) {
                double skipSec = fromZero
                        ? (clipStart - c.start)
                        : c.srcIn + (clipStart - c.start) * c.speed;
                int skipFrames = (int) Math.max(0, Math.round(skipSec * RATE));
                long skipped = 0;
                long skipBytes = (long) skipFrames * 4;
                while (skipped < skipBytes) {
                    long n = in.skip(skipBytes - skipped);
                    if (n <= 0) break;
                    skipped += n;
                }
                byte[] buf = new byte[4096];
                int baseFrame = (int) Math.round((clipStart - start) * RATE * 2);
                int pos = baseFrame;
                int read;
                while ((read = in.read(buf)) > 0 && pos < mix.length) {
                    for (int i = 0; i + 1 < read; i += 2) {
                        int sample = (buf[i] & 0xFF) | (buf[i + 1] << 8);
                        double t = clipStart + (pos - baseFrame) / 2.0 / RATE;
                        if (t > c.start + c.length) break;
                        double vol = c.volume * c.sample(Math.max(0, Math.min(c.length, t - c.start)))[6];
                        int v = (int) Math.round(sample * vol);
                        int sum = mix[pos] + v;
                        mix[pos] = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, sum));
                        pos++;
                        if (pos >= mix.length) break;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }
}
