package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;

/**
 * 亮度（伽马）：直接写原版 {@code options.gamma()}，26.3 每帧按它算 lightmap 亮度，
 * 改完当帧就生效。
 *
 * <p>范围固定 0..1（原版语义：0 全黑，1 最亮）。26.3 的亮度公式是
 * {@code brightness = max(0, gamma - darknessEffect)}，本身没有上限夹取，
 * 给到 1 以上会把画面推到过曝纯白，所以这里不再越过 1.0。</p>
 */
public final class Gamma {

    public static final double MAX = 1.0;

    private Gamma() {
    }

    public static double get() {
        try {
            return Minecraft.getInstance().options.gamma().get();
        } catch (Throwable ignored) {
            return 0.5;
        }
    }

    public static void apply(double v) {
        double c = Math.max(0, Math.min(v, MAX));
        try {
            Minecraft.getInstance().options.gamma().set(c);
        } catch (Throwable ignored) {
        }
    }

    /** 把当前值写进 options.txt（拖动过程中不写，松手时调一次）。 */
    public static void save() {
        try {
            Minecraft.getInstance().options.save();
        } catch (Throwable ignored) {
        }
    }
}
