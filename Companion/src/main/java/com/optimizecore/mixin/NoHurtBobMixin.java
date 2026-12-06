package com.optimizecore.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 受伤不再"屏幕抖一下"。
 *
 * <p>原版受伤会给相机加一个短促的 tilt + 位移（{@code bobHurt}），
 * 高刷屏上表现为画面猛地一斜，和"闪光"叠在一起非常晃眼。
 * 这里直接跳过这段相机扰动，受伤只剩血量和音效反馈。</p>
 */
@Mixin(GameRenderer.class)
public abstract class NoHurtBobMixin {

    @Inject(method = "bobHurt", at = @At("HEAD"), cancellable = true, require = 0)
    private void optimizecore$noHurtBob(CameraRenderState camera, PoseStack pose, CallbackInfo ci) {
        ci.cancel();
    }
}
