package com.xiaolizi.companion;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.gamerules.GameRules;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

/**
 * 尸体系统：注册实体、接管玩家死亡、把背包与经验塞进尸体。
 */
public final class CorpseSystem {

    private static final Identifier CORPSE_ID =
            Identifier.fromNamespaceAndPath(XiaoliziCompanion.MODID, "corpse");
    private static final ResourceKey<EntityType<?>> CORPSE_KEY =
            ResourceKey.create(Registries.ENTITY_TYPE, CORPSE_ID);

    public static EntityType<CorpseEntity> CORPSE;

    private CorpseSystem() {
    }

    public static void register(IEventBus modBus) {
        modBus.addListener(CorpseSystem::onRegister);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(CorpseSystem::onDeath);
    }

    private static void onRegister(RegisterEvent event) {
        if (!event.getRegistryKey().equals(Registries.ENTITY_TYPE)) return;
        // 26.3 的注册表在构造阶段已经冻结，实体类型必须等到 RegisterEvent 里再造。
        CORPSE = EntityType.Builder.<CorpseEntity>of(CorpseEntity::new, MobCategory.MISC)
                .sized(0.9F, 0.35F)
                .clientTrackingRange(10)
                .build(CORPSE_KEY);
        event.register(Registries.ENTITY_TYPE, CORPSE_ID, () -> CORPSE);
    }

    private static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!CompanionConfig.corpseEnabled()) return;
        if (!(player.level() instanceof ServerLevel level)) return;
        // 开了 keepInventory 就没有「掉东西」这回事，别硬造尸体
        if (level.getGameRules().get(GameRules.KEEP_INVENTORY)) return;

        CorpseEntity corpse = new CorpseEntity(CORPSE, level);
        corpse.setup(player.getGameProfile().name(), player.getUUID(),
                level.getGameTime() + Math.max(1, CompanionConfig.corpseMinutes()) * 60L * 20L);
        corpse.snapTo(player.getX(), player.getY(), player.getZ(), player.getYRot(), 0.0F);

        int slot = 0;
        // 背包 36 格
        for (ItemStack stack : player.getInventory().getNonEquipmentItems()) {
            if (slot >= 36) break;
            corpse.items.set(slot++, stack.copy());
        }
        // 护甲 + 主副手，依次放到 36 之后
        for (EquipmentSlot equipment : EquipmentSlot.values()) {
            if (slot >= CorpseEntity.SLOTS) break;
            ItemStack stack = player.getItemBySlot(equipment);
            if (stack.isEmpty()) continue;
            corpse.items.set(slot++, stack.copy());
            player.setItemSlot(equipment, ItemStack.EMPTY);
        }

        corpse.storedXp = player.totalExperience;
        // 清空原版掉落源：背包、装备、经验
        player.getInventory().clearContent();
        player.experienceLevel = 0;
        player.experienceProgress = 0.0F;
        player.totalExperience = 0;

        level.addFreshEntity(corpse);
        System.out.println("[xl-corpse] " + player.getGameProfile().name()
                + " 的遗体已放在 " + corpse.blockPosition()
                + "，存放物品 " + corpse.items.stream().filter(s -> !s.isEmpty()).count()
                + " 件，经验 " + corpse.storedXp
                + "，存活 " + CompanionConfig.corpseMinutes() + " 分钟");
    }
}
