package com.optimizecore.client;

import com.optimizecore.OptimizeConfig;

/**
 * 客户端粒子预算。
 *
 * 渲染线程每 tick 记录已放行的粒子数，超过预算后直接丢弃新粒子。
 * 只在 ParticleEngine.add 的 HEAD 处做一次整数比较，开销可忽略。
 */
public final class ParticleBudget {

    private static int usedThisTick;

    private ParticleBudget() {
    }

    public static void resetForTick() {
        usedThisTick = 0;
    }

    /** 返回 true 表示这个粒子应该被丢弃 */
    public static boolean reject() {
        OptimizeConfig.Values cfg = OptimizeConfig.get();
        if (!cfg.particleCap) {
            return false;
        }
        int budget = cfg.particleBudgetPerTick;
        if (budget <= 0) {
            return false;
        }
        if (usedThisTick >= budget) {
            return true;
        }
        usedThisTick++;
        return false;
    }
}
