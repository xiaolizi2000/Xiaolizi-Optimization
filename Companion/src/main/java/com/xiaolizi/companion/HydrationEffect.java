package com.xiaolizi.companion;

import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;

/** 补水：持续回复口渴值，并在此期间阻止口渴下降。 */
public final class HydrationEffect extends MobEffect {

    public HydrationEffect() {
        super(MobEffectCategory.BENEFICIAL, 0x3FB6D8);
    }
}
