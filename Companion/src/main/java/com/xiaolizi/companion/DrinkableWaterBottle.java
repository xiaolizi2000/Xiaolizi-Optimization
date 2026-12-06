package com.xiaolizi.companion;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.resources.ResourceKey;

/** Custom single-use water bottle that restores thirst when its drink animation finishes. */
public final class DrinkableWaterBottle extends Item {

    private final boolean boiled;

    public DrinkableWaterBottle(boolean boiled, ResourceKey<Item> itemKey) {
        super(new Item.Properties().setId(itemKey).stacksTo(1));
        this.boiled = boiled;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        // 本模组只装客户端；连别人的服务器时服务端不认识这瓶水，别让客户端单方面播喝水动画
        if (level.isClientSide() && level.getServer() == null) return InteractionResult.PASS;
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
            if (boiled) {
                ThirstSystem.restore(player, 8);
            } else {
                ThirstSystem.drinkUntreatedWater(player, 6);
            }
        }
        return new ItemStack(Items.GLASS_BOTTLE);
    }
}
