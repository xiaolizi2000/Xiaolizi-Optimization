package com.xiaolizi.companion.mixin;

import com.xiaolizi.companion.I18n;
import net.minecraft.client.gui.Font;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** 量宽度时也翻，避免中文按原宽度排版、译文却被画到框外。 */
@Mixin(Font.class)
public class FontMixin {

    @ModifyVariable(method = "width(Ljava/lang/String;)I", at = @At("HEAD"), argsOnly = true, index = 1)
    private String xl$width(String text) {
        return I18n.tr(text);
    }
}
