package com.xiaolizi.companion;

import org.jcodec.api.FrameGrab;
import org.jcodec.common.io.NIOUtils;
import org.jcodec.common.io.SeekableByteChannel;
import org.jcodec.common.model.Picture;
import org.jcodec.scale.AWTUtil;

import java.awt.image.BufferedImage;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 预览播放的解码线程。
 *
 * <p>播放时不能每帧重新调 FrameGrab.getFrameAtSec：那会把整段视频从头解码一遍，
 * 越播越卡。这里只开一次 FrameGrab，按顺序丢弃不需要的源帧，把合成结果以 12fps
 * 缓存在播放头前方，渲染线程只负责取最近的一帧。</p>
 */
final class StudioPlayback {

    private static final int OUT_FPS = 12;
    private static final int MAX_AHEAD = 30;
    private static final int W = 320;
    private static final int H = 180;

    private final StudioProject project;
    private final double start;
    private final Map<Integer, BufferedImage> frames = new ConcurrentHashMap<>();
    private volatile boolean running = true;
    private volatile int playKey;
    private Thread thread;
    private StudioProject.Clip clip;
    private double srcFps = 30;

    StudioPlayback(StudioProject project, double start) {
        this.project = project;
        this.start = Math.max(0, start);
        this.playKey = key(start);
        this.clip = pickClip(start);
    }

    private StudioProject.Clip pickClip(double at) {
        for (StudioProject.Clip c : project.clips) {
            if (c == null || c.track != StudioProject.TRACK_V1) continue;
            StudioProject.Media m = project.findMedia(c.mediaId);
            if (m == null || !"video".equals(m.type)) continue;
            if (at >= c.start && at < c.start + c.length) return c;
        }
        return null;
    }

    private static int key(double t) {
        return (int) Math.round(t * OUT_FPS);
    }

    boolean hasVideo() {
        return clip != null;
    }

    void setPlayhead(double t) {
        playKey = key(t);
        if (playKey < 0) playKey = 0;
    }

    BufferedImage frameAt(double t) {
        int k = key(t);
        int best = -1;
        for (int kk : frames.keySet()) {
            if (kk <= k && kk > best) best = kk;
        }
        return best >= 0 ? frames.get(best) : null;
    }

    void start() {
        if (clip == null) return;
        thread = new Thread(this::produce, "xl-studio-playback");
        thread.setDaemon(true);
        thread.start();
    }

    void stop() {
        running = false;
        if (thread != null) thread.interrupt();
        thread = null;
        frames.clear();
    }

    private void produce() {
        StudioProject.Media m = project.findMedia(clip.mediaId);
        if (m == null) return;
        try (SeekableByteChannel ch = NIOUtils.readableChannel(m.file().toFile())) {
            FrameGrab grab = FrameGrab.createFrameGrab(ch);
            if (grab.getVideoTrack() != null && grab.getVideoTrack().getMeta() != null) {
                double dur = grab.getVideoTrack().getMeta().getTotalDuration();
                int total = grab.getVideoTrack().getMeta().getTotalFrames();
                if (dur > 0 && total > 0) srcFps = Math.max(1, total / dur);
            }
            double begin = Math.max(start, clip.start);
            grab.seekToSecondPrecise(Math.max(0, clip.srcIn));
            int decoded = 0;
            Picture last = null;
            double t = begin;
            double end = Math.min(project.end(), clip.start + clip.length);
            while (running && t < end) {
                if (frames.size() >= MAX_AHEAD && key(t) > playKey + MAX_AHEAD - 4) {
                    Thread.sleep(30);
                    continue;
                }
                double src = clip.srcIn + (t - clip.start) * clip.speed;
                int want = (int) Math.round(src * srcFps);
                Picture pic = null;
                while (decoded <= want && running) {
                    Picture p = grab.getNativeFrame();
                    if (p == null) break;
                    pic = p;
                    last = p;
                    decoded++;
                }
                if (pic == null) pic = last;
                if (pic == null) break;
                BufferedImage frame = AWTUtil.toBufferedImage(pic);
                BufferedImage out = StudioRenderer.render(project, t, W, H, Map.of(clip.mediaId, frame));
                frames.put(key(t), out);
                int cutoff = playKey - 4;
                if (frames.size() > 8) frames.keySet().removeIf(k -> k < cutoff);
                t += 1.0 / OUT_FPS;
            }
        } catch (Throwable t) {
            System.out.println("[xl-play] stopped: " + t);
        }
    }
}
