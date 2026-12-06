package com.optimizecore.mixin;

import com.optimizecore.client.ParticleBudget;
import net.minecraft.client.particle.ParticleEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 客户端粒子上限。
 *
 * 大量粒子（爆炸、岩浆、药水云、雪球雨）是低端显卡卡顿的主因之一。
 * 这里只在粒子创建入口做一次计数，超预算的粒子直接不创建，
 * 比事后裁剪已存在的粒子便宜得多。
 *
 * require = 0：26.3 的粒子系统在 1.21.2 之后经过重构，若 add 方法签名变化，
 * 本注入会被跳过而不是崩溃。
 */
@Mixin(ParticleEngine.class)
public abstract class ParticleEngineMixin {

    @Inject(method = "add", at = @At("HEAD"), cancellable = true, require = 0)
    private void optimizecore$capParticles(CallbackInfo ci) {
        if (com.optimizecore.Compat.sodium()) return;
        if (ParticleBudget.reject()) {
            ci.cancel();
        }
    }
}