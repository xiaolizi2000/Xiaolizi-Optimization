package com.xiaolizi.companion;

import net.minecraft.client.CloudStatus;
import net.minecraft.client.GraphicsPreset;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.server.level.ParticleStatus;

/**
 * 极限降载：把原版里所有"每帧都要算、但对画面只是锦上添花"的东西一次关掉。
 *
 * <p>关掉的是环境光遮蔽（逐顶点光照）、实体阴影、云、雾化暗角、屏幕扭曲特效、
 * 透明改进排序、生物群系颜色混合，粒子降到最少，实体距离缩到一半，视距压到 4 区块。
 * 这些全是原版自己的选项，所以 F3 和选项界面看到的数值是真在变；退出世界或关掉开关
 * 会把玩家原来的值原样还回去。</p>
 */
public final class Extreme {

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("xiaolizi-companion/extreme");

    private static boolean applied;
    private static boolean presetApplied;
    private static int checkTimer;

    private static boolean baseVignette;
    private static boolean baseAo;
    private static boolean baseShadows;
    private static boolean baseTransparency;
    private static int baseBlend;
    private static int baseBlur;
    private static int baseRender;
    private static int baseSim;
    private static double baseScreenEffect;
    private static double baseEntityDistance;
    private static CloudStatus baseClouds;
    private static ParticleStatus baseParticles;
    private static GraphicsPreset basePreset;

    private Extreme() {
    }

    public static boolean enabled() {
        try {
            return CompanionClientConfig.EXTREME.get();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static String label() {
        return enabled() ? "开" : "关";
    }

    public static void toggle() {
        try {
            boolean next = !enabled();
            if (next && SuperExtreme.enabled()) SuperExtreme.toggle();
            CompanionClientConfig.EXTREME.set(next);
            CompanionClientConfig.SPEC.save();
            checkTimer = 0;
        } catch (Throwable ignored) {
        }
    }

    /** 每 tick 调，排在 PerfGovernor / RenderRange 之后，极限档说了算。 */
    public static void tick(Minecraft mc) {
        if (mc == null || mc.options == null) return;
        if (SuperExtreme.enabled()) {
            if (applied) restore(mc);
            return;
        }
        if (!enabled() || mc.level == null) {
            if (applied) restore(mc);
            return;
        }
        if (!applied) {
            capture(mc.options);
            applyTo(mc.options);
            applied = true;
            LOG.info("[xl-extreme] 已开启：AO/阴影/云/特效/粒子 全关，视距 4 区块");
            return;
        }
        // 别的东西（原版选项界面、其他降载）改回去的话，每秒校正一次。
        if (++checkTimer >= 20) {
            checkTimer = 0;
            applyTo(mc.options);
        }
    }

    public static void restore(Minecraft mc) {
        if (!applied || mc == null || mc.options == null) {
            applied = false;
            presetApplied = false;
            return;
        }
        Options o = mc.options;
        set(o.vignette(), baseVignette);
        set(o.ambientOcclusion(), baseAo);
        set(o.entityShadows(), baseShadows);
        set(o.improvedTransparency(), baseTransparency);
        set(o.biomeBlendRadius(), baseBlend);
        set(o.menuBackgroundBlurriness(), baseBlur);
        set(o.screenEffectScale(), baseScreenEffect);
        set(o.entityDistanceScaling(), baseEntityDistance);
        set(o.cloudStatus(), baseClouds);
        set(o.particles(), baseParticles);
        set(o.renderDistance(), baseRender);
        set(o.simulationDistance(), baseSim);
        try {
            if (basePreset != null) o.graphicsPreset().set(basePreset);
        } catch (Throwable ignored) {
        }
        applied = false;
        presetApplied = false;
        LOG.info("[xl-extreme] 已还原");
    }

    private static void capture(Options o) {
        baseVignette = o.vignette().get();
        baseAo = o.ambientOcclusion().get();
        baseShadows = o.entityShadows().get();
        baseTransparency = o.improvedTransparency().get();
        baseBlend = o.biomeBlendRadius().get();
        baseBlur = o.menuBackgroundBlurriness().get();
        baseScreenEffect = o.screenEffectScale().get();
        baseEntityDistance = o.entityDistanceScaling().get();
        baseClouds = o.cloudStatus().get();
        baseParticles = o.particles().get();
        baseRender = o.renderDistance().get();
        baseSim = o.simulationDistance().get();
        try {
            basePreset = o.graphicsPreset().get();
        } catch (Throwable ignored) {
            basePreset = null;
        }
    }

    private static void applyTo(Options o) {
        int changed = 0;
        // 原版 FAST 预设只套一次：它会把视距、粒子、云一口气改回自己的默认值，
        // 之后我们又逐项压到更低，预设状态就会变回「自定义」。每秒再套一次
        // 就等于每秒把视距在 8 和 4 之间来回搬一次——区块整块重建，画面一直闪。
        if (!presetApplied) {
            try {
                if (o.graphicsPreset().get() != GraphicsPreset.FAST) {
                    o.graphicsPreset().set(GraphicsPreset.FAST);
                    changed++;
                }
            } catch (Throwable ignored) {
            }
            presetApplied = true;
        }
        if (set(o.vignette(), false)) changed++;
        if (set(o.ambientOcclusion(), false)) changed++;
        if (set(o.entityShadows(), false)) changed++;
        if (set(o.improvedTransparency(), false)) changed++;
        if (set(o.biomeBlendRadius(), 0)) changed++;
        if (set(o.menuBackgroundBlurriness(), 0)) changed++;
        if (set(o.screenEffectScale(), 0.0)) changed++;
        if (set(o.entityDistanceScaling(), 0.5)) changed++;
        if (set(o.cloudStatus(), CloudStatus.OFF)) changed++;
        if (set(o.particles(), ParticleStatus.MINIMAL)) changed++;
        if (!XiaoliziMapScreen.mapOpen() && set(o.renderDistance(), Math.max(2, Math.min(baseRender, 4)))) changed++;
        int sim = Math.max(6, Math.min(baseSim, 6));
        if ((sim & 1) != 0) sim++;
        if (set(o.simulationDistance(), sim)) changed++;
        // 只有真被动过才说话，免得每秒刷一行、也方便判断"画面在闪"是不是这里引起的
        if (changed > 0) LOG.info("[xl-extreme] 校正 {} 项（每秒巡检）", changed);
    }

    private static <T> boolean set(net.minecraft.client.OptionInstance<T> option, T value) {
        try {
            if (!java.util.Objects.equals(option.get(), value)) {
                option.set(value);
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }
}
