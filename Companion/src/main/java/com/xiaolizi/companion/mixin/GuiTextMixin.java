package com.xiaolizi.companion.mixin;

import com.xiaolizi.companion.I18n;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 在绘制入口处把中文原文换成当前语言。
 * 只替换「纯字符串」和「纯文本 Component」，不会碰玩家聊天、物品名或带翻译键的原版文本。
 */
@Mixin(GuiGraphicsExtractor.class)
public class GuiTextMixin {

    @ModifyVariable(method = "text(Lnet/minecraft/client/gui/Font;Ljava/lang/String;III)V",
            at = @At("HEAD"), argsOnly = true, index = 2)
    private String xl$text(String text) {
        return I18n.tr(text);
    }

    @ModifyVariable(method = "text(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)V",
            at = @At("HEAD"), argsOnly = true, index = 2)
    private String xl$textShadow(String text) {
        return I18n.tr(text);
    }

    @ModifyVariable(method = "centeredText(Lnet/minecraft/client/gui/Font;Ljava/lang/String;III)V",
            at = @At("HEAD"), argsOnly = true, index = 2)
    private String xl$centered(String text) {
        return I18n.tr(text);
    }

    @ModifyVariable(method = "text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)V",
            at = @At("HEAD"), argsOnly = true, index = 2)
    private Component xl$component(Component text) {
        return I18n.component(text);
    }

    @ModifyVariable(method = "text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIIZ)V",
            at = @At("HEAD"), argsOnly = true, index = 2)
    private Component xl$componentShadow(Component text) {
        return I18n.component(text);
    }

    @ModifyVariable(method = "textWithBackdrop(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIII)V",
            at = @At("HEAD"), argsOnly = true, index = 2)
    private Component xl$backdrop(Component text) {
        return I18n.component(text);
    }
}
