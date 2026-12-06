package com.optimizecore.mixin;

import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 受伤不再"闪一下"：掐掉实体受伤时的红白 overlay。
 *
 * <p>26.3 里受伤的视觉反馈（玩家身上的附魔光、护甲、手持物、怪物的红闪）
 * 全部来自 {@code LivingEntityRenderer.getOverlayCoords} 返回的一张贴图 UV：
 * 受伤期间它返回 RED_OVERLAY_V，那一列纹理是"纯白 + 红光"，
 * 于是所有渲染层（包括附魔光效那一层）被整体提亮/染红，
 * 看起来就像"附魔效果闪了一下"。</p>
 *
 * <p>这里保留 whiteOverlayProgress（苦力怕膨胀时的白闪要用），
 * 只把"红"这一维固定成 false，受伤时就不再有任何 overlay。</p>
 */
@Mixin(LivingEntityRenderer.class)
public abstract class NoHurtFlashMixin {

    @Inject(method = "getOverlayCoords", at = @At("HEAD"), cancellable = true, require = 0)
    private static void optimizecore$noHurtOverlay(LivingEntityRenderState state, float whiteOverlayProgress,
                                                  CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(OverlayTexture.pack(OverlayTexture.u(whiteOverlayProgress), false));
    }
}
