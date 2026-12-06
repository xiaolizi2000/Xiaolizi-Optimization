package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;

/**
 * 作弊工具：一键无敌 + 飞行 + 夜视。
 *
 * <p>只在客户端本地生效，不改变世界规则、不写存档里的作弊标记，
 * 所以单人档里用也不需要先开"允许作弊"。关掉时会把飞行和无敌还原，
 * 不会留下"飞到天上掉下来"的坑。</p>
 */
public final class CheatTools {

    private static boolean active = false;
    private static boolean oldMayFly = false;
    private static boolean oldFlying = false;
    private static boolean oldInvulnerable = false;

    private CheatTools() {
    }

    public static boolean active() {
        return active;
    }

    public static String toggle(Minecraft mc) {
        if (active) {
            disable(mc);
            return "作弊工具已关闭：飞行/无敌已还原";
        }
        enable(mc);
        return "作弊工具已开启：无敌 + 飞行 + 夜视";
    }

    public static void enable(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null) return;
        if (!active) {
            oldMayFly = p.getAbilities().mayfly;
            oldFlying = p.getAbilities().flying;
            oldInvulnerable = p.isPermanentlyInvulnerable();
        }
        active = true;
        p.getAbilities().mayfly = true;
        p.getAbilities().invulnerable = true;
        p.setPermanentlyInvulnerable(true);
        p.onUpdateAbilities();
        p.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 20 * 600, 0, false, false, false));
    }

    public static void disable(Minecraft mc) {
        active = false;
        LocalPlayer p = mc.player;
        if (p == null) return;
        p.getAbilities().mayfly = oldMayFly;
        p.getAbilities().flying = oldMayFly && oldFlying;
        p.getAbilities().invulnerable = oldInvulnerable;
        p.setPermanentlyInvulnerable(oldInvulnerable);
        p.onUpdateAbilities();
        p.removeEffect(MobEffects.NIGHT_VISION);
    }

    /** 每 tick 保活：夜视会到期、飞行可能被登录状态重置。 */
    public static void tick(Minecraft mc) {
        if (!active || mc.player == null) return;
        LocalPlayer p = mc.player;
        if (p.getAbilities().mayfly && p.isPermanentlyInvulnerable()) {
            MobEffectInstance nv = p.getEffect(MobEffects.NIGHT_VISION);
            if (nv == null || nv.getDuration() < 200) {
                p.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 20 * 600, 0, false, false, false));
            }
            return;
        }
        enable(mc);
    }
}

