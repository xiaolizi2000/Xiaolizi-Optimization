package com.xiaolizi.companion;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 连锁挖掘：按 ` 打开后，挖掉一块，同种方块相连的那一片一起掉。
 *
 * <p>规则对齐主流连锁模组（VeinMiner / OreExcavation / Vein Mining）：</p>
 * <ul>
 *   <li>只有“当前手持工具能正常挖下这一块”才连锁——徒手挖石头、木镐挖钻石，
 *       跟原版一样不掉落，也就不连锁，避免凭空刷出掉落物。</li>
 *   <li>每多挖一块都走 {@link net.minecraft.server.level.ServerPlayerGameMode#destroyBlock}，
 *       因此掉落（时运/精准采集）、经验、音效粒子、统计、饥饿消耗、工具耐久、
 *       其它模组的破坏事件，全都和手动挖一块完全一致。</li>
 *   <li>工具耐久不足以再挖一块（含即将损坏）就停下；“不消耗耐久”打开时整片
 *       结束后把耐久还原成挖第一块之前的值。</li>
 *   <li>带方块实体的方块（箱子、刷怪笼）、挖不动的方块（基岩、屏障）跳过。</li>
 * </ul>
 */
public final class ChainMiner {

    private static final org.slf4j.Logger LOG = com.mojang.logging.LogUtils.getLogger();

    /** 上限硬顶：设置里最多也只能到 200。 */
    public static final int MAX_BLOCKS = 200;

    /** 当前开着连锁的玩家（服务端）。 */
    private static final Set<UUID> ON = new HashSet<>();

    /** 连锁里再触发破坏事件时直接退出，免得自己套自己。 */
    private static final ThreadLocal<Boolean> BUSY = ThreadLocal.withInitial(() -> false);

    private ChainMiner() {
    }

    public static boolean isOn(ServerPlayer player) {
        return player != null && ON.contains(player.getUUID());
    }

    public static void set(ServerPlayer player, boolean on) {
        if (player == null) return;
        if (on) ON.add(player.getUUID());
        else ON.remove(player.getUUID());
        try {
            LOG.info("[xl-chain] 服务端状态 → " + on + "（" + player.getName().getString() + "）");
        } catch (Throwable ignored) {
        }
    }

    public static void toggle(ServerPlayer player) {
        if (player != null) set(player, !isOn(player));
    }

    /** 玩家挖掉一块之后（事件在方块还在的时候触发），把相连的那一片一起处理掉。 */
    public static void onBreak(BreakBlockEvent event) {
        try {
            if (!(event.getPlayer() instanceof ServerPlayer player)) return;
            if (!CompanionConfig.chainEnabled() || !isOn(player)) return;
            if (!(event.getLevel() instanceof ServerLevel level)) return;
            // 蹲着挖 = 这一次不要连锁，方便只拆一块
            if (player.isShiftKeyDown()) return;
            if (BUSY.get()) return;
            BUSY.set(true);
            try {
                handle(level, player, event.getPos(), event.getState());
            } finally {
                BUSY.set(false);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void handle(ServerLevel level, ServerPlayer player, BlockPos origin, BlockState originState) {
        if (originState == null || originState.isAir()) return;
        Block block = originState.getBlock();
        if (originState.getDestroySpeed(level, origin) < 0) return;

        boolean creative = player.isCreative();
        ItemStack tool = player.getMainHandItem();
        // 工具不对（徒手挖石头、木镐挖钻石）就不连锁：原版这一块本来就没掉落
        if (!creative && !tool.isCorrectToolForDrops(originState)) return;

        int limit = Math.min(MAX_BLOCKS, CompanionConfig.chainLimit());
        if (limit <= 1) return;

        List<BlockPos> targets = collect(level, origin, block, limit);
        if (targets.isEmpty()) return;

        boolean free = CompanionConfig.chainFreeDurability() && !creative;
        int savedDamage = tool.isDamageableItem() ? tool.getDamageValue() : 0;
        // 不耗耐久：先把耐久顶满，结束后再还原，避免中途损坏拿不回来
        if (free && tool.isDamageableItem()) tool.setDamageValue(0);

        int broken = 0;
        try {
            for (BlockPos pos : targets) {
                if (level.getBlockState(pos).getBlock() != block) continue;
                ItemStack hand = player.getMainHandItem();
                if (hand.isEmpty() && !creative) break;
                // 耐久只剩 1 点就停手，别把工具最后一个耐久用在这片连锁上
                if (!free && !creative && hand.isDamageableItem()
                        && hand.getMaxDamage() - hand.getDamageValue() <= 1) {
                    break;
                }
                // 原版管线：能不能挖下来、掉什么、给不给经验、耗不耗耐久都由它判定
                if (!player.gameMode.destroyBlock(pos)) continue;
                broken++;
            }
        } finally {
            if (free && tool.isDamageableItem() && player.getMainHandItem() == tool) {
                tool.setDamageValue(Math.min(savedDamage, Math.max(0, tool.getMaxDamage() - 1)));
            }
        }
        if (broken == 0) return;
        try {
            player.sendOverlayMessage(Component.literal("连锁 " + (broken + 1) + " 块"));
        } catch (Throwable ignored) {
        }
    }

    /** 自检用：数一下 origin 附近的掉落物，验证徒手不会凭空掉东西。 */
    static int countDrops(ServerLevel level, BlockPos origin, double radius) {
        return level.getEntitiesOfClass(ItemEntity.class,
                new net.minecraft.world.phys.AABB(origin).inflate(radius)).size();
    }

    /** 自检用：清掉 origin 附近的掉落物，避免上一轮的数字串到下一轮。 */
    static void clearDrops(ServerLevel level, BlockPos origin, double radius) {
        for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class,
                new net.minecraft.world.phys.AABB(origin).inflate(radius))) {
            e.discard();
        }
    }

    /** 从 origin 向外做广度优先，只捡同种方块，最多 limit-1 块（origin 那块算原版挖的）。 */
    private static List<BlockPos> collect(ServerLevel level, BlockPos origin, Block block, int limit) {
        List<BlockPos> found = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(origin);
        seen.add(origin);
        while (!queue.isEmpty() && found.size() < limit - 1) {
            BlockPos current = queue.poll();
            for (Direction dir : Direction.values()) {
                BlockPos next = current.relative(dir);
                if (!seen.add(next)) continue;
                if (!level.isLoaded(next)) continue;
                BlockState state = level.getBlockState(next);
                if (state.getBlock() != block) continue;
                if (state.getDestroySpeed(level, next) < 0) continue;
                if (level.getBlockEntity(next) != null) continue;
                found.add(next);
                queue.add(next);
                if (found.size() >= limit - 1) break;
            }
        }
        return found;
    }
}
