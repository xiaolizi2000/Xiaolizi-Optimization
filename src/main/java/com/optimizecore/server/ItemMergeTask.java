package com.optimizecore.server;

import com.optimizecore.OptimizeConfig;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * 掉落物合并。
 *
 * 原版只在「同一位置、同一 tick 内」合并掉落物，刷怪塔/农场倒出来的物品
 * 往往散成几十个实体，每个都要做重力和碰撞计算。这里以玩家为中心扫描一次，
 * 把半径内「同物品、同数据组件」的掉落物叠到一起，直接降低实体数量。
 */
public final class ItemMergeTask {

    private ItemMergeTask() {
    }

    public static void run(MinecraftServer server) {
        OptimizeConfig.Values cfg = OptimizeConfig.get();
        double radius = Math.max(1.0D, cfg.itemMergeRadius);
        int limit = Math.max(2, cfg.itemMergeMaxEntities);

        for (ServerLevel level : server.getAllLevels()) {
            for (Player player : level.players()) {
                List<ItemEntity> items = level.getEntitiesOfClass(
                        ItemEntity.class,
                        player.getBoundingBox().inflate(radius),
                        ItemMergeTask::isAlive);
                if (items.size() < 2) {
                    continue;
                }
                merge(items, limit);
            }
        }
    }

    private static boolean isAlive(ItemEntity entity) {
        return !entity.isRemoved() && entity.isAlive();
    }

    private static void merge(List<ItemEntity> items, int limit) {
        int size = Math.min(items.size(), limit);
        boolean[] consumed = new boolean[size];

        for (int i = 0; i < size; i++) {
            if (consumed[i]) {
                continue;
            }
            ItemEntity target = items.get(i);
            if (!isAlive(target)) {
                continue;
            }
            ItemStack targetStack = target.getItem();
            if (targetStack.isEmpty()) {
                continue;
            }
            int maxStack = targetStack.getMaxStackSize();
            if (maxStack <= 1) {
                continue; // 不可堆叠物品（工具、附魔书等）跳过
            }

            boolean merged = false;
            for (int j = i + 1; j < size; j++) {
                if (consumed[j] || targetStack.getCount() >= maxStack) {
                    continue;
                }
                ItemEntity other = items.get(j);
                if (!isAlive(other)) {
                    continue;
                }
                ItemStack otherStack = other.getItem();
                if (otherStack.isEmpty() || !ItemStack.isSameItemSameComponents(targetStack, otherStack)) {
                    continue;
                }

                int room = maxStack - targetStack.getCount();
                int move = Math.min(room, otherStack.getCount());
                if (move <= 0) {
                    continue;
                }

                targetStack.grow(move);
                otherStack.shrink(move);
                merged = true;
                consumed[j] = true;

                if (otherStack.isEmpty()) {
                    other.discard();
                } else {
                    other.setItem(otherStack);
                }
            }

            if (merged) {
                // 回写以触发客户端同步，否则客户端看到的数量不会变
                target.setItem(targetStack);
            }
        }
    }
}
