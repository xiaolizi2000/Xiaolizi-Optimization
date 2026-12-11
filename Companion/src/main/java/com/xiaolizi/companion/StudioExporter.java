package com.xiaolizi.companion;

import org.jcodec.api.FrameGrab;
import org.jcodec.api.awt.AWTSequenceEncoder;
import org.jcodec.common.io.NIOUtils;
import org.jcodec.common.io.SeekableByteChannel;
import org.jcodec.common.model.Picture;
import org.jcodec.scale.AWTUtil;

import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleConsumer;

/**
 * 时间线 → H.264 MP4。
 *
 * <p>JCodec 只负责画面。音频先混成 WAV，如果用户已经选了 ffmpeg，
 * 就把 WAV 作为 AAC 音轨合进同一个 MP4；否则退回同名 WAV 侧车文件。</p>
 */
public final class StudioExporter {

    private StudioExporter() {
    }

    public static File export(StudioProject project, File out, DoubleConsumer progress) throws Exception {
        StudioProject p = project.copy();
        p.fix();
        int fps = Math.max(12, Math.min(60, p.outFps()));
        int width = Math.max(16, (int) p.outWidth());
        int height = Math.max(16, (int) p.outHeight());
        if (width % 2 != 0) width++;
        if (height % 2 != 0) height++;
        double start = p.rangeStart();
        double end = p.rangeEnd();
        double duration = Math.max(0.1, end - start);
        int total = Math.max(1, (int) Math.ceil(duration * fps));
        boolean ff = StudioFfmpeg.ready();
        File videoOut = ff ? tempVideo(out) : out;

        List<Seq> seqs = new ArrayList<>();
        for (StudioProject.Clip c : p.clips) {
            StudioProject.Media m = p.findMedia(c.mediaId);
            if (m != null && "video".equals(m.type)) seqs.add(new Seq(c, m));
        }
        AWTSequenceEncoder enc = AWTSequenceEncoder.createSequenceEncoder(videoOut, fps);
        try {
            for (int i = 0; i < total; i++) {
                double t = start + i / (double) fps;
                Map<String, BufferedImage> supplied = new HashMap<>();
                for (Seq s : seqs) {
                    if (t < s.clip.start || t >= s.clip.start + s.clip.length) continue;
                    BufferedImage img = s.at(t);
                    if (img != null) supplied.put(s.clip.id, img);
                }
                BufferedImage img = StudioRenderer.render(p, t, width, height, supplied);
                enc.encodeImage(img);
                if (progress != null) progress.accept((i + 1) / (double) total * (ff ? 0.9 : 1.0));
            }
            enc.finish();
        } finally {
            for (Seq s : seqs) s.close();
        }

        boolean audio = StudioAudio.hasAudio(p);
        File wav = null;
        if (audio) {
            try {
                wav = StudioAudio.exportWav(p, start, end, StudioAudio.sidecarFor(out));
            } catch (Throwable t) {
                System.out.println("[xl-export] wav failed: " + t);
                audio = false;
            }
        }

        if (!ff) return out;

        if (progress != null) progress.accept(0.93);
        try {
            if (audio && wav != null && wav.isFile()) {
                StudioFfmpeg.mux(videoOut, wav, out);
                delete(videoOut);
                delete(wav);
            } else {
                move(videoOut, out);
            }
            if (progress != null) progress.accept(1.0);
            return out;
        } catch (Throwable t) {
            // 合成失败也要保住已经编码好的画面，避免整次导出白做。
            try {
                if (videoOut != out) move(videoOut, out);
            } catch (Throwable ignored) {
            }
            throw t;
        }
    }

    private static File tempVideo(File out) {
        String name = out.getName();
        if (name.toLowerCase(java.util.Locale.ROOT).endsWith(".mp4")) {
            name = name.substring(0, name.length() - 4);
        }
        return new File(out.getParentFile(), name + ".video.mp4");
    }

    private static void move(File from, File to) throws Exception {
        java.nio.file.Files.move(from.toPath(), to.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    private static void delete(File f) {
        try {
            java.nio.file.Files.deleteIfExists(f.toPath());
        } catch (Throwable ignored) {
        }
    }

    /** 每个视频片段只顺序解码一次，避免导出时每帧都从头 seek。 */
    private static final class Seq {
        final StudioProject.Clip clip;
        final SeekableByteChannel ch;
        final FrameGrab grab;
        final double srcFps;
        int decoded;
        Picture last;

        Seq(StudioProject.Clip clip, StudioProject.Media media) throws Exception {
            this.clip = clip;
            this.ch = NIOUtils.readableChannel(media.file().toFile());
            this.grab = FrameGrab.createFrameGrab(ch);
            double fps = 30;
            if (grab.getVideoTrack() != null && grab.getVideoTrack().getMeta() != null) {
                double dur = grab.getVideoTrack().getMeta().getTotalDuration();
                int frames = grab.getVideoTrack().getMeta().getTotalFrames();
                if (dur > 0 && frames > 0) fps = Math.max(1, frames / dur);
            }
            this.srcFps = fps;
        }

        BufferedImage at(double t) {
            try {
                double src = clip.srcIn + (t - clip.start) * clip.speed;
                int want = (int) Math.round(Math.max(0, src) * srcFps);
                while (decoded <= want) {
                    Picture pic = grab.getNativeFrame();
                    if (pic == null) break;
                    last = pic;
                    decoded++;
                }
                return last == null ? null : AWTUtil.toBufferedImage(last);
            } catch (Throwable t2) {
                return last == null ? null : AWTUtil.toBufferedImage(last);
            }
        }

        void close() {
            try {
                ch.close();
            } catch (Throwable ignored) {
            }
        }
    }
}
