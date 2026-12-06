package com.optimizecore.mixin;

import com.xiaolizi.companion.CompanionClientConfig;
import com.xiaolizi.companion.Paint;
import com.xiaolizi.companion.RpgTitleLayout;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractButton.class)
public abstract class TitleGlassButtonMixin {

    @Inject(method = "extractDefaultSprite", at = @At("HEAD"), cancellable = true)
    private void xiaolizi$renderGlassButton(GuiGraphicsExtractor graphics, CallbackInfo callback) {
        if (!RpgTitleLayout.isTitleScreenActive() || !CompanionClientConfig.TITLE_GLASS_BUTTONS.get()) return;

        AbstractWidget button = (AbstractWidget) (Object) this;
        int opacity = CompanionClientConfig.TITLE_GLASS_OPACITY.get();
        int alpha = Math.min(220, 36 + opacity * 2);
        int x = button.getX();
        int y = button.getY();
        int width = button.getWidth();
        int height = button.getHeight();
        boolean highlighted = button.isHoveredOrFocused();

        Paint.roundRect(graphics, x, y, width, height, 5,
                Paint.withAlpha(highlighted ? 0x31464A : 0x182126, highlighted ? Math.min(235, alpha + 24) : alpha));
        Paint.roundRect(graphics, x + 1, y + 1, width - 2, Math.max(1, height / 3), 4,
                Paint.withAlpha(0xFFFFFF, highlighted ? 34 : 18));
        Paint.stroke(graphics, x, y, width, height, 5,
                Paint.withAlpha(highlighted ? 0xD7F8E8 : 0xC5D8D1, highlighted ? 170 : 96));
        callback.cancel();
    }
}
