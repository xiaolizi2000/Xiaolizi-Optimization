package com.xiaolizi.companion;

import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.util.Util;

/**
 * 原版性能自动降载（纯事件实现，不碰渲染管线、不用 mixin）。
 *
 * <p>思路很朴素：每秒看一眼帧率，连续掉帧就降一档画质，稳住了再慢慢还回来。
 * 降的顺序按"视觉损失从小到大"排：粒子 → 实体阴影 → 云 → 视距 → 模拟距离 → 再砍视距。
 * 每一档都是改原版 {@link Options} 里的真实设置，游戏里 F3 和选项界面看到的数值会跟着变，
 * 退出世界时自动还原成玩家自己设的值。</p>
 */
public final class PerfGovernor {

    private static final int MAX_LEVEL = 6;
    private static final long SAMPLE_MS = 1000L;
    private static final long MIN_GAP_MS = 4000L;
    private static final long RECOVER_GAP_MS = 12000L;

    private static int level = 0;
    private static int baseRender = -1;
    private static int baseSim = -1;
    private static ParticleStatus baseParticles;
    private static CloudStatus baseClouds;
    private static boolean baseShadows;
    private static boolean baselineReady = false;

    private static long lastSample = 0L;
    private static long lastChange = 0L;
    private static int belowStreak = 0;
    private static int aboveStreak = 0;
    private static String lastAction = "";
    private static long lastActionAt = 0L;

    private PerfGovernor() {
    }

    /** 每 tick 调用，内部自己按秒采样。 */
    public static void tick(Minecraft mc) {
        if (Extreme.enabled() || SuperExtreme.enabled()) return;
        if (mc == null || mc.options == null) return;
        if (!CompanionConfig.perfAuto()) {
            if (level > 0) {
                level = 0;
                restore(mc.options);
                baselineReady = false;
            }
            return;
        }
        if (mc.level == null || mc.player == null) {
            // 退出世界：把玩家自己的设置还回去，别污染 options.txt
            if (level > 0) {
                level = 0;
                restore(mc.options);
                baselineReady = false;
                note("已还原画质设置");
            }
            return;
        }
        if (!baselineReady) {
            captureBaseline(mc.options);
        }

        long now = Util.getMillis();
        if (now - lastSample < SAMPLE_MS) return;
        lastSample = now;

        int fps = mc.getFps();
        int target = CompanionConfig.perfTarget();

        if (fps < target * 0.75f) {
            belowStreak++;
            aboveStreak = 0;
        } else if (fps > target * 1.05f) {
            aboveStreak++;
            belowStreak = 0;
        } else {
            belowStreak = 0;
            aboveStreak = 0;
        }

        if (belowStreak >= 3 && level < MAX_LEVEL && now - lastChange > MIN_GAP_MS) {
            level++;
            apply(mc.options, level);
            lastChange = now;
            belowStreak = 0;
            note("帧率 " + fps + "，降到第 " + level + " 档（" + describe(level) + "）");
        } else if (aboveStreak >= 8 && level > 0 && now - lastChange > RECOVER_GAP_MS) {
            level--;
            apply(mc.options, level);
            lastChange = now;
            aboveStreak = 0;
            note("帧率 " + fps + "，回到第 " + level + " 档");
        }
    }

    private static void captureBaseline(Options o) {
        baseRender = o.renderDistance().get();
        baseSim = o.simulationDistance().get();
        baseParticles = o.particles().get();
        baseClouds = o.cloudStatus().get();
        baseShadows = o.entityShadows().get();
        baselineReady = true;
    }

    /** 把第 level 档应用上去；只改和基线不同的项，玩家自己调过的更极端值会被保留。 */
    private static void apply(Options o, int lv) {
        if (!baselineReady) return;
        try {
            ParticleStatus particles = baseParticles;
            boolean shadows = baseShadows;
            CloudStatus clouds = baseClouds;
            int render = baseRender;
            int sim = baseSim;

            if (lv >= 1 && particles == ParticleStatus.ALL) particles = ParticleStatus.DECREASED;
            if (lv >= 2) {
                if (particles == ParticleStatus.DECREASED) particles = ParticleStatus.MINIMAL;
                shadows = false;
            }
            if (lv >= 3 && clouds != CloudStatus.OFF) clouds = CloudStatus.FAST;
            if (lv >= 4) {
                int min = Math.max(2, CompanionConfig.perfMinRender());
                render = Math.max(min, baseRender - 2);
            }
            if (lv >= 5) {
                // 模拟距离的下限比视距高，且小值会被原版拒掉，这里统一按偶数且不低于 6 走。
                int s = Math.max(6, baseSim - 2);
                if ((s & 1) != 0) s++;
                if (baseSim >= 6) sim = Math.min(baseSim, s);
            }
            if (lv >= 6) {
                int min = Math.max(2, CompanionConfig.perfMinRender());
                render = Math.max(min, baseRender - 4);
            }
            if (lv >= 3 && clouds != CloudStatus.OFF && lv >= 6) clouds = CloudStatus.OFF;

            setIfChanged(o.particles(), particles);
            setIfChanged(o.entityShadows(), shadows);
            setIfChanged(o.cloudStatus(), clouds);
            if (!XiaoliziMapScreen.mapOpen()) setIfChanged(o.renderDistance(), render);
            setIfChanged(o.simulationDistance(), sim);
        } catch (Throwable ignored) {
        }
    }

    private static <T> void setIfChanged(net.minecraft.client.OptionInstance<T> option, T value) {
        try {
            if (!java.util.Objects.equals(option.get(), value)) option.set(value);
        } catch (Throwable ignored) {
        }
    }

    private static void restore(Options o) {
        if (!baselineReady) return;
        try {
            setIfChanged(o.particles(), baseParticles);
            setIfChanged(o.entityShadows(), baseShadows);
            setIfChanged(o.cloudStatus(), baseClouds);
            setIfChanged(o.renderDistance(), baseRender);
            setIfChanged(o.simulationDistance(), baseSim);
        } catch (Throwable ignored) {
        }
    }

    public static String describe(int lv) {
        switch (lv) {
            case 1: return "粒子减少";
            case 2: return "粒子最少 + 关实体阴影";
            case 3: return "云改快速";
            case 4: return "视距 -2";
            case 5: return "模拟距离 -2";
            case 6: return "视距再 -2";
            default: return "原始画质";
        }
    }

    private static void note(String text) {
        lastAction = text;
        lastActionAt = Util.getMillis();
    }

    public static int level() {
        return level;
    }

    /** 立刻把画质还原成玩家自己的设置（关掉功能或切档时用）。 */
    public static void restoreNow(Minecraft mc) {
        if (mc == null || mc.options == null) return;
        if (!baselineReady) {
            level = 0;
            return;
        }
        restore(mc.options);
        level = 0;
        baselineReady = false;
        note("已还原画质设置");
    }

    public static String lastAction() {
        return lastAction;
    }

    /** 最近 8 秒内发生的动作，用来在 HUD 上提示一句。 */
    public static String recentAction() {
        return Util.getMillis() - lastActionAt < 8000L ? lastAction : "";
    }

    public static String statusLine(Minecraft mc) {
        if (!CompanionConfig.perfAuto()) return "自动降载：关";
        int fps = mc == null ? 0 : mc.getFps();
        return "自动降载：第 " + level + " 档，目标 " + CompanionConfig.perfTarget() + " FPS，当前 " + fps;
    }
}
