package com.xiaolizi.companion;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 剪辑室项目：时间线、五类轨道、外部素材、关键帧与导出设置。
 *
 * <p>数据是纯 JSON，不绑定 Minecraft 的保存系统：项目跟着 config 走，
 * 拷到别的机器也能继续剪。</p>
 */
public final class StudioProject {

    public static final int TRACK_V1 = 0;
    public static final int TRACK_V2 = 1;
    public static final int TRACK_TEXT = 2;
    public static final int TRACK_CAM = 3;
    public static final int TRACK_AUDIO = 4;
    public static final int TRACK_COUNT = 5;
    public static final String[] TRACK_NAMES = {"主画面", "叠加层", "字幕", "相机", "音频"};

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public int version = 2;
    public String name = "未命名项目";
    public int fps = 30;
    public int width = 1280;
    public int height = 720;
    public double duration = 12.0;
    public List<Media> media = new ArrayList<>();
    public List<Clip> clips = new ArrayList<>();
    public List<Cam> camera = new ArrayList<>();
    public boolean[] trackMute = new boolean[TRACK_COUNT];
    public boolean[] trackLock = new boolean[TRACK_COUNT];

    /** 导出设置：0 表示跟随工程画布。 */
    public int exportWidth = 0;
    public int exportHeight = 0;
    public int exportFps = 0;
    public int exportQuality = 1; // 0 流畅 / 1 标准 / 2 高清
    public double rangeIn = 0;
    public double rangeOut = 0;

    public static Path root() {
        return Minecraft.getInstance().gameDirectory.toPath()
                .resolve("config").resolve("xiaolizi-studio");
    }

    public static Path mediaDir() {
        return root().resolve("media");
    }

    public static Path cacheDir() {
        return root().resolve("cache");
    }

    public static Path exportDir() {
        return root().resolve("exports");
    }

    public static Path projectFile() {
        return root().resolve("project.json");
    }

    public static StudioProject load() {
        StudioProject p = null;
        try {
            Path f = projectFile();
            if (Files.isRegularFile(f)) {
                try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
                    p = GSON.fromJson(r, StudioProject.class);
                }
            }
        } catch (Throwable ignored) {
        }
        if (p == null) p = new StudioProject();
        p.fix();
        return p;
    }

    public static StudioProject load(Path file) {
        StudioProject p = null;
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p = GSON.fromJson(r, StudioProject.class);
        } catch (Throwable ignored) {
        }
        if (p == null) p = new StudioProject();
        p.fix();
        return p;
    }

    public void fix() {
        if (version <= 0) version = 2;
        if (name == null || name.isBlank()) name = "未命名项目";
        if (fps < 12) fps = 30;
        if (fps > 60) fps = 60;
        if (width < 320) width = 1280;
        if (height < 180) height = 720;
        if (duration < 1) duration = 12;
        if (media == null) media = new ArrayList<>();
        if (clips == null) clips = new ArrayList<>();
        if (camera == null) camera = new ArrayList<>();
        if (trackMute == null || trackMute.length != TRACK_COUNT) trackMute = new boolean[TRACK_COUNT];
        if (trackLock == null || trackLock.length != TRACK_COUNT) trackLock = new boolean[TRACK_COUNT];
        if (exportQuality < 0 || exportQuality > 2) exportQuality = 1;
        if (exportWidth < 0) exportWidth = 0;
        if (exportHeight < 0) exportHeight = 0;
        if (exportFps < 0) exportFps = 0;
        if (rangeIn < 0) rangeIn = 0;
        if (rangeOut < 0) rangeOut = 0;
        for (Media m : media) m.fix();
        for (Clip c : clips) c.fix();
    }

    public void save() {
        try {
            Files.createDirectories(root());
            Files.createDirectories(mediaDir());
            Files.createDirectories(cacheDir());
            Files.createDirectories(exportDir());
            try (Writer w = Files.newBufferedWriter(projectFile(), StandardCharsets.UTF_8)) {
                GSON.toJson(this, w);
            }
        } catch (Throwable ignored) {
        }
    }

    public void saveAs(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        try (Writer w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            GSON.toJson(this, w);
        }
    }

    public StudioProject copy() {
        return GSON.fromJson(GSON.toJson(this), StudioProject.class);
    }

    public String toJson() {
        return GSON.toJson(this);
    }

    public static StudioProject fromJson(String json) {
        StudioProject p = null;
        try {
            p = GSON.fromJson(json, StudioProject.class);
        } catch (Throwable ignored) {
        }
        if (p == null) p = new StudioProject();
        p.fix();
        return p;
    }

    public Media findMedia(String id) {
        if (id == null) return null;
        for (Media m : media) if (id.equals(m.id)) return m;
        return null;
    }

    public Clip findClip(String id) {
        if (id == null) return null;
        for (Clip c : clips) if (id.equals(c.id)) return c;
        return null;
    }

    public double end() {
        double e = Math.max(1.0, duration);
        for (Clip c : clips) e = Math.max(e, c.start + c.length);
        return e;
    }

    public double outWidth() {
        int w = exportWidth > 0 ? exportWidth : width;
        return Math.max(16, w % 2 == 0 ? w : w + 1);
    }

    public double outHeight() {
        int h = exportHeight > 0 ? exportHeight : height;
        return Math.max(16, h % 2 == 0 ? h : h + 1);
    }

    public int outFps() {
        return exportFps > 0 ? exportFps : fps;
    }

    public double rangeStart() {
        return Math.max(0, Math.min(end() - 0.1, rangeIn));
    }

    public double rangeEnd() {
        double e = end();
        if (rangeOut <= rangeIn + 0.05) return e;
        return Math.max(rangeStart() + 0.1, Math.min(e, rangeOut));
    }

    public static String newId() {
        return Long.toString(System.nanoTime(), 36);
    }

    // ---------------------------------------------------------------- 数据

    public static final class Media {
        public String id = newId();
        public String name = "素材";
        public String type = "video";     // video / image / audio
        public String path = "";
        public String thumb = "";
        public int width = 1280;
        public int height = 720;
        public double duration = 5.0;
        public long bytes;

        public void fix() {
            if (id == null || id.isBlank()) id = newId();
            if (name == null || name.isBlank()) name = "素材";
            if (type == null || type.isBlank()) type = "video";
            if (path == null) path = "";
            if (thumb == null) thumb = "";
            if (width < 1) width = 1280;
            if (height < 1) height = 720;
            if (duration < 0.05) duration = 5.0;
        }

        public Path file() {
            try {
                return Path.of(path);
            } catch (Throwable t) {
                return null;
            }
        }
    }

    /** 一个关键帧：时间相对片段起点，所有可动画属性一起记录。 */
    public static final class Kf {
        public double t = 0;
        public double x = 0;
        public double y = 0;
        public double w = 1;
        public double h = 1;
        public double opacity = 1;
        public double rotation = 0;
        public double volume = 1;

        public Kf() {
        }

        public Kf(double t, Clip c) {
            this.t = t;
            this.x = c.x;
            this.y = c.y;
            this.w = c.w;
            this.h = c.h;
            this.opacity = c.opacity;
            this.rotation = c.rotation;
            this.volume = c.volume;
        }
    }

    public static final class Clip {
        public String id = newId();
        public String mediaId = "";
        public int track = TRACK_V1;
        public double start = 0;      // 秒
        public double length = 4;     // 秒
        public double srcIn = 0;      // 素材入点，秒
        public double speed = 1;      // 0.25 - 4
        public double x = 0;          // 画面坐标，0..1
        public double y = 0;
        public double w = 1;
        public double h = 1;
        public double opacity = 1;
        public double rotation = 0;
        public int filter = 0;        // 0 原片 / 1 黑白 / 2 暖色 / 3 冷色 / 4 褪色 / 5 高对比 / 6 低饱和 / 7 复古 / 8 夜景 / 9 胶片 / 10 鲜亮
        public double fadeIn = 0;
        public double fadeOut = 0;
        public String text = "";
        public int fontSize = 48;
        public int textColor = 0xFFFFFFFF;
        public int align = 1;         // 0 左 / 1 中 / 2 右
        public int textBg = 0;        // 0 无 / 1 黑条 / 2 圆角底
        public int textStroke = 0;    // 0 无 / 1 描边 / 2 阴影
        public int textAnim = 0;      // 0 无 / 1 淡入 / 2 上浮 / 3 打字机
        public int transitionIn = 0;  // 0 无 / 1 淡入 / 2 左滑 / 3 右滑 / 4 上滑 / 5 缩放 / 6 擦除
        public int transitionOut = 0;
        public double transitionDur = 0.35;
        public double volume = 1;
        public boolean muted;
        public int blend = 0;         // 0 正常 / 1 滤色 / 2 正片叠底 / 3 叠加
        public double corner = 0;     // 圆角，0..0.5（相对短边）
        public List<Kf> keys = new ArrayList<>();

        public void fix() {
            if (id == null || id.isBlank()) id = newId();
            if (mediaId == null) mediaId = "";
            if (track < 0 || track >= TRACK_COUNT) track = TRACK_V1;
            if (start < 0) start = 0;
            if (length < 0.1) length = 0.1;
            if (srcIn < 0) srcIn = 0;
            if (speed < 0.25) speed = 0.25;
            if (speed > 4) speed = 4;
            if (w < 0.01) w = 0.01;
            if (h < 0.01) h = 0.01;
            if (opacity < 0) opacity = 0;
            if (opacity > 1) opacity = 1;
            if (fadeIn < 0) fadeIn = 0;
            if (fadeOut < 0) fadeOut = 0;
            if (fontSize < 8) fontSize = 48;
            if (textColor == 0) textColor = 0xFFFFFFFF;
            if (text == null) text = "";
            if (textBg < 0 || textBg > 2) textBg = 0;
            if (textStroke < 0 || textStroke > 2) textStroke = 0;
            if (textAnim < 0 || textAnim > 3) textAnim = 0;
            if (transitionIn < 0 || transitionIn > 6) transitionIn = 0;
            if (transitionOut < 0 || transitionOut > 6) transitionOut = 0;
            if (transitionDur < 0.05) transitionDur = 0.35;
            if (volume < 0) volume = 0;
            if (volume > 2) volume = 2;
            if (blend < 0 || blend > 3) blend = 0;
            if (corner < 0) corner = 0;
            if (corner > 0.5) corner = 0.5;
            if (keys == null) keys = new ArrayList<>();
            keys.removeIf(k -> k == null);
            for (Kf k : keys) {
                if (k.t < 0) k.t = 0;
            }
            keys.sort((a, b) -> Double.compare(a.t, b.t));
        }

        public boolean isText() {
            return track == TRACK_TEXT;
        }

        public boolean isAudio() {
            return track == TRACK_AUDIO;
        }

        public Clip copy() {
            return GSON.fromJson(GSON.toJson(this), Clip.class);
        }

        /** 关键帧插值：返回 {x,y,w,h,opacity,rotation,volume}。 */
        public double[] sample(double local) {
            if (keys == null || keys.isEmpty()) {
                return new double[]{x, y, w, h, opacity, rotation, volume};
            }
            Kf a = null;
            Kf b = null;
            for (Kf k : keys) {
                if (k.t <= local) a = k;
                if (k.t >= local) {
                    b = k;
                    break;
                }
            }
            if (a == null && b == null) return new double[]{x, y, w, h, opacity, rotation, volume};
            if (a == null) a = b;
            if (b == null) b = a;
            double span = b.t - a.t;
            double f = span <= 0.0001 ? 1 : (local - a.t) / span;
            f = Math.max(0, Math.min(1, f));
            return new double[]{
                    a.x + (b.x - a.x) * f,
                    a.y + (b.y - a.y) * f,
                    a.w + (b.w - a.w) * f,
                    a.h + (b.h - a.h) * f,
                    a.opacity + (b.opacity - a.opacity) * f,
                    a.rotation + (b.rotation - a.rotation) * f,
                    a.volume + (b.volume - a.volume) * f
            };
        }
    }

    public static final class Cam {
        public double t = 0;
        public double x;
        public double y;
        public double z;
        public float yaw;
        public float pitch;
        public float fov = 70;

        public void fix() {
            if (t < 0) t = 0;
            if (fov < 10) fov = 70;
            if (fov > 130) fov = 130;
        }
    }
}
