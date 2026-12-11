package com.xiaolizi.companion;

import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.ModifyDefaultComponentsEvent;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * 普通物品堆到 99，武器装备也能叠（默认 16 个一组）。
 *
 * <p>耐久物品叠起来以后整叠共用一个耐久条：原版爆掉时扣掉 1 个、耐久仍停在最大值，
 * 这里每 tick 把「还剩至少 1 个、耐久已见底」的堆叠修满 —— 表现就是
 * 爆一把，自动换成叠里下一把新的。
 *
 * <p>装备槽真正爆空时（通常是最后一件），再从背包找同款补上。
 */
public final class GearStackSystem {

    private static final EquipmentSlot[] GEAR_SLOTS = {
            EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND,
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };

    private static boolean replacing;

    private GearStackSystem() {
    }

    public static void register(IEventBus modBus) {
        modBus.addListener(GearStackSystem::onModifyComponents);
        NeoForge.EVENT_BUS.addListener(GearStackSystem::onEquipmentChange);
        NeoForge.EVENT_BUS.addListener(GearStackSystem::onPlayerTick);
    }

    private static void onModifyComponents(ModifyDefaultComponentsEvent event) {
        int stackLimit = CompanionConfig.stackLimit();
        // 本来就成堆的物品（方块、食物、材料……）统一抬到 99
        event.modifyMatching(
                (item, components) -> components.getOrDefault(DataComponents.MAX_DAMAGE, 0) <= 0
                        && components.getOrDefault(DataComponents.MAX_STACK_SIZE, 1) > 1,
                (builder, lookup, item) -> builder.set(DataComponents.MAX_STACK_SIZE, stackLimit));
        // 26.3 的 Item.Properties 会直接拒绝「有耐久 + 可堆叠」，这里不能再改耐久物品的堆叠上限
        System.out.println("[xl-stack] 默认堆叠上限 " + stackLimit + "，装备保持 1 个（26.3 禁止耐久物品堆叠）");
    }

    /** 装备槽爆空的一瞬间补一件同款。 */
    private static void onEquipmentChange(LivingEquipmentChangeEvent event) {
        if (replacing) return;
        if (!CompanionConfig.gearAutoReplace()) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!event.getTo().isEmpty()) return;
        ItemStack from = event.getFrom();
        if (from.isEmpty() || !from.isDamageableItem()) return;
        // 只在「耐久已经见底」时补，手动脱装备不会触发
        if (from.getDamageValue() < from.getMaxDamage() - 1) return;

        ItemStack replacement = takeOne(player, from.getItem());
        if (replacement.isEmpty()) return;
        replacing = true;
        try {
            player.setItemSlot(event.getSlot(), replacement);
        } finally {
            replacing = false;
        }
    }

    /** 叠起来的装备爆掉一个后，把剩下那叠的耐久修满，等于换了一把新的。 */
    private static void onPlayerTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (!(player instanceof ServerPlayer serverPlayer)) return;
        if (serverPlayer.hasInfiniteMaterials()) return;

        boolean changed = false;
        for (int i = 0; i < 36; i++) {
            changed |= refreshStack(serverPlayer.getInventory().getItem(i));
        }
        for (EquipmentSlot slot : GEAR_SLOTS) {
            changed |= refreshStack(serverPlayer.getItemBySlot(slot));
        }
        if (changed) serverPlayer.getInventory().setChanged();
    }

    private static boolean refreshStack(ItemStack stack) {
        if (stack.isEmpty() || stack.getCount() < 1) return false;
        if (!stack.isDamageableItem()) return false;
        if (stack.getDamageValue() < stack.getMaxDamage()) return false;
        stack.setDamageValue(0);
        return true;
    }

    private static ItemStack takeOne(ServerPlayer player, Item wanted) {
        // 先找满耐久的同款，找不到再拿任意一件同款
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < 36; i++) {
                ItemStack stack = player.getInventory().getItem(i);
                if (stack.isEmpty() || stack.getItem() != wanted) continue;
                if (pass == 0 && stack.isDamaged()) continue;
                ItemStack one = stack.split(1);
                if (stack.isEmpty()) player.getInventory().setItem(i, ItemStack.EMPTY);
                return one;
            }
        }
        return ItemStack.EMPTY;
    }
}
