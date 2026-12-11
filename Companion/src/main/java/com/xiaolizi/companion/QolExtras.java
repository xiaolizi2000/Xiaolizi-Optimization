package com.xiaolizi.companion;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 几个纯客户端就能用的小工具：
 * 死亡坐标播报、耐久告急提醒、坐标一键复制、附近箱子快速堆叠（服务端命令）。
 */
public final class QolExtras {

    private static final Map<String, Long> DURABILITY_WARNED = new HashMap<>();
    private static final long WARN_COOLDOWN = 30_000L;

    private QolExtras() {
    }

    // ------------------------------------------------------------ 死亡坐标

    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!CompanionConfig.deathCoords()) return;
        String coords = String.format("%.1f %.1f %.1f", player.getX(), player.getY(), player.getZ());
        Component message = Component.literal("☠ 你死在了 " + coords + "（点击这行复制坐标）")
                .withStyle(Style.EMPTY.withColor(ChatFormatting.RED)
                        .withClickEvent(new ClickEvent.CopyToClipboard(coords)));
        player.sendSystemMessage(message);
    }

    // ------------------------------------------------------------ 耐久提醒

    public static void tick(Minecraft mc) {
        int threshold = CompanionConfig.durabilityWarnPercent();
        if (threshold <= 0 || mc.player == null || mc.level == null) return;
        long now = System.currentTimeMillis();
        ItemStack worst = ItemStack.EMPTY;
        int worstPercent = 101;
        List<ItemStack> stacks = new ArrayList<>();
        for (ItemStack stack : mc.player.getInventory().getNonEquipmentItems()) stacks.add(stack);
        for (EquipmentSlot slot : EquipmentSlot.values()) stacks.add(mc.player.getItemBySlot(slot));
        for (ItemStack stack : stacks) {
            if (stack.isEmpty() || !stack.isDamageableItem()) continue;
            int max = stack.getMaxDamage();
            if (max <= 0) continue;
            int percent = (int) Math.round((max - stack.getDamageValue()) * 100.0 / max);
            if (percent > threshold) continue;
            if (percent < worstPercent) {
                worst = stack;
                worstPercent = percent;
            }
        }
        if (worst.isEmpty()) return;
        String key = worst.getItem().getDescriptionId() + "|" + worstPercent;
        long last = DURABILITY_WARNED.getOrDefault(key, 0L);
        if (now - last < WARN_COOLDOWN) return;
        DURABILITY_WARNED.put(key, now);
        mc.player.sendSystemMessage(Component.literal("⚠ " + worst.getHoverName().getString()
                + " 耐久只剩 " + worstPercent + "%").withStyle(ChatFormatting.YELLOW));
    }

    // ------------------------------------------------------------ 坐标复制

    public static void copyCoords(Minecraft mc) {
        if (mc.player == null) return;
        String text = String.format("%.1f %.1f %.1f", mc.player.getX(), mc.player.getY(), mc.player.getZ());
        mc.keyboardHandler.setClipboard(text);
        mc.player.sendSystemMessage(Component.literal("已复制坐标：" + text).withStyle(ChatFormatting.GREEN));
    }

    // ------------------------------------------------------------ 快速堆叠

    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("xlstack")
                .executes(ctx -> quickStack(ctx.getSource().getPlayerOrException(), 8))
                .then(Commands.argument("radius", IntegerArgumentType.integer(2, 24))
                        .executes(ctx -> quickStack(ctx.getSource().getPlayerOrException(),
                                IntegerArgumentType.getInteger(ctx, "radius")))));
    }

    private static int quickStack(ServerPlayer player, int radius) {
        Level level = player.level();
        List<Container> containers = new ArrayList<>();
        BlockPos from = player.blockPosition().offset(-radius, -radius, -radius);
        BlockPos to = player.blockPosition().offset(radius, radius, radius);
        for (BlockPos pos : BlockPos.betweenClosed(from, to)) {
            if (level.getBlockEntity(pos) instanceof Container container && !container.isEmpty()) {
                containers.add(container);
            }
        }
        if (containers.isEmpty()) {
            player.sendSystemMessage(Component.literal("附近 " + radius + " 格内没有可放入的箱子。")
                    .withStyle(ChatFormatting.GRAY));
            return 0;
        }
        int moved = 0;
        int touched = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.isEmpty()) continue;
            int max = Math.max(1, stack.getItem().getDefaultMaxStackSize());
            int before = stack.getCount();
            boolean used = false;
            for (Container container : containers) {
                if (stack.isEmpty()) break;
                for (int slot = 0; slot < container.getContainerSize() && !stack.isEmpty(); slot++) {
                    ItemStack target = container.getItem(slot);
                    if (target.isEmpty() || !ItemStack.isSameItemSameComponents(stack, target)) continue;
                    if (target.getCount() >= max) continue;
                    int amount = Math.min(stack.getCount(), max - target.getCount());
                    target.grow(amount);
                    stack.shrink(amount);
                    container.setItem(slot, target);
                    container.setChanged();
                    used = true;
                    moved += amount;
                }
            }
            if (used && stack.getCount() != before) {
                player.getInventory().setItem(i, stack.isEmpty() ? ItemStack.EMPTY : stack);
                touched++;
            }
        }
        int movedFinal = moved;
        int touchedFinal = touched;
        player.sendSystemMessage(Component.literal("快速堆叠：向 " + touchedFinal + " 组已有物品里放入 "
                + movedFinal + " 件").withStyle(ChatFormatting.GREEN));
        if (level instanceof ServerLevel server) {
            System.out.println("[xl-qol] " + player.getGameProfile().name() + " 快速堆叠 " + movedFinal
                    + " 件，涉及 " + touchedFinal + " 组");
        }
        return moved;
    }
}
