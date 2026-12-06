package com.xiaolizi.companion;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/** 喝下后获得“补水”效果，持续回复口渴，且期间口渴不掉。 */
public final class HydrationPotionItem extends Item {

    private final int durationTicks;

    public HydrationPotionItem(ResourceKey<Item> itemKey, int durationTicks) {
        super(new Item.Properties().setId(itemKey).stacksTo(1));
        this.durationTicks = durationTicks;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        player.startUsingItem(hand);
        return InteractionResult.CONSUME;
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return 32;
    }

    @Override
    public ItemUseAnimation getUseAnimation(ItemStack stack) {
        return ItemUseAnimation.DRINK;
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (!level.isClientSide() && entity instanceof Player player) {
            ThirstSystem.startHydration(player, durationTicks);
        }
        return new ItemStack(Items.GLASS_BOTTLE);
    }
}
