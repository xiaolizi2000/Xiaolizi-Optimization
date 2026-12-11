package com.optimizecore.mixin;

import com.xiaolizi.companion.CompanionConfig;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 给披风加一层「风」：在原版披风摆动量上叠正弦波，走路时幅度更大，
 * 站着也有轻微飘动，看起来比原版更灵。
 */
@Mixin(AvatarRenderer.class)
public class AvatarCapeWaveMixin {

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
            at = @At("TAIL"), require = 0)
    private void xl$capeWave(Avatar entity, AvatarRenderState state, float partialTick, CallbackInfo ci) {
        if (!CompanionConfig.kidsCape()) return;
        float tick = state.ageInTicks + partialTick;
        float speed = Math.min(1.0F, state.walkAnimationSpeed * 1.4F);
        float amp = 0.05F + speed * 0.22F;
        float sway = (float) Math.sin(tick * 0.32F + entity.getId() * 0.85F);
        state.capeFlap += sway * amp;
        state.capeLean += (float) Math.sin(tick * 0.21F + 1.3F) * (0.015F + speed * 0.03F);
        state.capeLean2 += (float) Math.cos(tick * 0.26F + entity.getId() * 0.5F) * 0.012F;
    }
}
