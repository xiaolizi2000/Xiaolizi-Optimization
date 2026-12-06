package com.optimizecore.mixin;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 受伤后血条不再"闪白"。
 *
 * <p>原版扣血时会把 {@code healthBlinkTime} 往后推 20 tick，
 * 于是接下来一秒里心形每隔 3 tick 换成全白 sprite 闪一下 —— 截图里
 * 就是整排心突然发白。这里把 {@code extractHearts} 的 blink 参数钉成 false，
 * 心形只做"血量慢慢掉"的动画，不再闪。</p>
 */
@Mixin(Hud.class)
public abstract class NoHurtBlinkMixin {

    @ModifyVariable(method = "extractHearts", at = @At("HEAD"), argsOnly = true, index = 11, require = 0)
    private boolean optimizecore$noHeartBlink(boolean blink) {
        return false;
    }
}
