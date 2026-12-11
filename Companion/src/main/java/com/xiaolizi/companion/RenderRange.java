package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.server.level.ParticleStatus;

/**
 * 自定义渲染范围：只让玩家周围这么多格之内的区块、生物、方块实体和粒子参与渲染与加载。
 *
 * <p>实现方式是改原版自己的三个设置，不碰渲染管线：
 * 视距（区块，1 区块 = 16 格）、模拟距离（决定生物与方块刻在多大范围里活着）、粒子。
 * 这样 F3 和选项界面看到的数值是真在变，退出世界会把玩家原来的值还回去。
 * 0 = 关闭。软渲染或老机器上把它设成 32~48 格，是最立竿见影的一档。</p>
 */
public final class RenderRange {

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("xiaolizi-companion/range");

    public static final int[] STEPS = {0, 32, 48, 64, 96, 128};

    private static boolean applied;
    private static int baseRender = -1;
    private static int baseSim = -1;
    private static ParticleStatus baseParticles;
    private static double baseEntityDistance = -1;
    private static int lastRange = -1;

    private RenderRange() {
    }

    public static int range() {
        try {
            return Math.max(0, CompanionClientConfig.RENDER_RANGE.get());
        } catch (Throwable ignored) {
            return 0;
        }
    }

    public static String label() {
        int r = range();
        return r <= 0 ? "关闭" : r + " 格";
    }

    /** 单击循环：关 → 32 → 48 → 64 → 96 → 128 → 关。 */
    public static String cycle() {
        try {
            int cur = range();
            int next = STEPS[0];
            for (int i = 0; i < STEPS.length; i++) {
                if (STEPS[i] == cur) {
                    next = STEPS[(i + 1) % STEPS.length];
                    break;
                }
            }
            CompanionClientConfig.RENDER_RANGE.set(next);
            CompanionClientConfig.SPEC.save();
            if (next == 0) restoreNow(Minecraft.getInstance());
            else lastRange = -1;
        } catch (Throwable ignored) {
        }
        return label();
    }

    /** 每 tick 调；只在值真的变了的时候写选项，不折腾。 */
    public static void tick(Minecraft mc) {
        if (mc == null || mc.options == null) return;
        if (SuperExtreme.enabled()) {
            if (applied) restoreNow(mc);
            return;
        }
        int r = range();
        if (r <= 0) {
            if (applied) restoreNow(mc);
            return;
        }
        if (mc.level == null || mc.player == null) {
            if (applied) restoreNow(mc);
            return;
        }
        Options o = mc.options;
        if (!applied) {
            baseRender = o.renderDistance().get();
            baseSim = o.simulationDistance().get();
            baseParticles = o.particles().get();
            try {
                baseEntityDistance = o.entityDistanceScaling().get();
            } catch (Throwable ignored) {
                baseEntityDistance = -1;
            }
            applied = true;
            lastRange = -1;
        }
        if (r == lastRange) return;
        lastRange = r;
        int chunks = Math.max(2, Math.min(32, (r + 15) / 16));
        setIfChanged(o.renderDistance(), Math.min(baseRender, chunks));
        // 模拟距离有合法值下限（小值会被原版直接拒绝），取偶数并且不放大玩家原来的设置。
        int sim = Math.max(6, chunks);
        if ((sim & 1) != 0) sim++;
        setIfChanged(o.simulationDistance(), Math.min(baseSim, sim));
        if (baseParticles == ParticleStatus.ALL) setIfChanged(o.particles(), ParticleStatus.DECREASED);
        // 实体只在这个范围内出现：视野外的怪、掉落物、盔甲架都不再画。
        if (baseEntityDistance > 0.5) setIfChanged(o.entityDistanceScaling(), 0.5);
        LOG.info("[xl-range] {} 格 → 视距 {} 区块 / 模拟 {} 区块", r, o.renderDistance().get(), o.simulationDistance().get());
    }

    public static void restoreNow(Minecraft mc) {
        if (mc == null || mc.options == null || !applied) {
            applied = false;
            return;
        }
        Options o = mc.options;
        setIfChanged(o.renderDistance(), baseRender);
        setIfChanged(o.simulationDistance(), baseSim);
        setIfChanged(o.particles(), baseParticles);
        if (baseEntityDistance > 0) setIfChanged(o.entityDistanceScaling(), baseEntityDistance);
        applied = false;
        lastRange = -1;
    }

    private static <T> void setIfChanged(net.minecraft.client.OptionInstance<T> option, T value) {
        try {
            if (!java.util.Objects.equals(option.get(), value)) option.set(value);
        } catch (Throwable ignored) {
        }
    }
}

