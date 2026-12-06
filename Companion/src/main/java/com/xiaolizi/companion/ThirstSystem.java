package com.xiaolizi.companion;

import com.mojang.serialization.Codec;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.Difficulty;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Server-authoritative thirst, river-water gathering and water-boiling support. */
public final class ThirstSystem {

    public static final int MAX_THIRST = 20;
    /** 以饥饿条 30 秒 / 20 秒掉 1 点为基准；口渴速度是它的 5/7，所以 42 秒 / 28 秒掉 1 点。 */
    private static final int NORMAL_THIRST_TICKS = 600 * 7 / 5;
    private static final int HARD_THIRST_TICKS = 400 * 7 / 5;
    private static final int DEHYDRATION_THRESHOLD = 6;
    private static final int SEVERE_THRESHOLD = 2;
    private static final Identifier DEHYDRATION_ATTACK_SPEED =
            Identifier.fromNamespaceAndPath(XiaoliziCompanion.MODID, "dehydration_attack_speed");
    private static final Identifier DEHYDRATION_ATTACK_DAMAGE =
            Identifier.fromNamespaceAndPath(XiaoliziCompanion.MODID, "dehydration_attack_damage");
    private static final Identifier DEHYDRATION_MOVEMENT =
            Identifier.fromNamespaceAndPath(XiaoliziCompanion.MODID, "dehydration_movement");
    private static final long DIRECT_DRINK_COOLDOWN = 30;
    private static final Map<UUID, Long> NEXT_DIRECT_DRINK = new HashMap<>();
    private static final Map<UUID, Integer> DEHYDRATION_LEVEL = new HashMap<>();
    private static final Identifier RAW_WATER_ID =
            Identifier.fromNamespaceAndPath(XiaoliziCompanion.MODID, "river_water_bottle");
    private static final Identifier BOILED_WATER_ID =
            Identifier.fromNamespaceAndPath(XiaoliziCompanion.MODID, "boiled_water_bottle");
    private static final Identifier HYDRATION_POTION_ID =
            Identifier.fromNamespaceAndPath(XiaoliziCompanion.MODID, "hydration_potion");
    private static final Identifier HYDRATION_SHORT_POTION_ID =
            Identifier.fromNamespaceAndPath(XiaoliziCompanion.MODID, "hydration_potion_short");
    private static final Identifier HYDRATION_LONG_POTION_ID =
            Identifier.fromNamespaceAndPath(XiaoliziCompanion.MODID, "hydration_potion_long");
    private static final ResourceKey<MobEffect> HYDRATION_EFFECT_KEY = ResourceKey.create(
            Registries.MOB_EFFECT,
            Identifier.fromNamespaceAndPath(XiaoliziCompanion.MODID, "hydration"));
    private static final int HYDRATION_SHORT_TICKS = 5 * 20;
    private static final int HYDRATION_NORMAL_TICKS = 60 * 20;
    private static final int HYDRATION_LONG_TICKS = 3 * 60 * 20;

    private static AttachmentType<Integer> thirstAttachment;
    private static DrinkableWaterBottle rawWaterBottle;
    private static DrinkableWaterBottle boiledWaterBottle;

    private ThirstSystem() {
    }

    public static void register(RegisterEvent event) {
        if (event.getRegistryKey().equals(Registries.ITEM)) {
            event.register(Registries.ITEM, RAW_WATER_ID,
                    () -> rawWaterBottle = new DrinkableWaterBottle(false, ResourceKey.create(Registries.ITEM, RAW_WATER_ID)));
            event.register(Registries.ITEM, BOILED_WATER_ID,
                    () -> boiledWaterBottle = new DrinkableWaterBottle(true, ResourceKey.create(Registries.ITEM, BOILED_WATER_ID)));
            event.register(Registries.ITEM, HYDRATION_POTION_ID,
                    () -> new HydrationPotionItem(ResourceKey.create(Registries.ITEM, HYDRATION_POTION_ID),
                            HYDRATION_NORMAL_TICKS));
            event.register(Registries.ITEM, HYDRATION_SHORT_POTION_ID,
                    () -> new HydrationPotionItem(ResourceKey.create(Registries.ITEM, HYDRATION_SHORT_POTION_ID),
                            HYDRATION_SHORT_TICKS));
            event.register(Registries.ITEM, HYDRATION_LONG_POTION_ID,
                    () -> new HydrationPotionItem(ResourceKey.create(Registries.ITEM, HYDRATION_LONG_POTION_ID),
                            HYDRATION_LONG_TICKS));
        } else if (event.getRegistryKey().equals(Registries.MOB_EFFECT)) {
            event.register(Registries.MOB_EFFECT, HYDRATION_EFFECT_KEY.identifier(), HydrationEffect::new);
        } else if (event.getRegistryKey().equals(NeoForgeRegistries.Keys.ATTACHMENT_TYPES)) {
            Identifier key = Identifier.fromNamespaceAndPath(XiaoliziCompanion.MODID, "thirst");
            event.register(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, key,
                    () -> thirstAttachment = AttachmentType.builder(() -> MAX_THIRST)
                            .serialize(Codec.INT.fieldOf("thirst"))
                            .sync(ByteBufCodecs.VAR_INT)
                            .build());
        }
    }

    public static void tick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (player.level().isClientSide() || thirstAttachment == null || !(player instanceof ServerPlayer)) return;
        if (!active(player)) {
            clearDehydration(player);
            return;
        }
        Difficulty difficulty = player.level().getDifficulty();
        int interval = difficulty == Difficulty.HARD ? HARD_THIRST_TICKS : NORMAL_THIRST_TICKS;
        int current = attachmentHolder(player).getData(thirstAttachment);
        Holder<MobEffect> hydration = hydrationEffect(player);
        if (player.hasEffect(hydration)) {
            // “补水”效果持续期间：每 20 tick +1，口渴不掉
            if (player.tickCount % 20 == 0 && current < MAX_THIRST) {
                current++;
                setThirst(player, current);
            }
        } else if (player.isEyeInFluid(FluidTags.WATER)) {
            // 头浸在水里也能补水：每 2 秒 +1
            if (player.tickCount % 40 == 0 && current < MAX_THIRST) {
                current++;
                setThirst(player, current);
            }
        } else if (player.tickCount % interval == 0 && current > 0) {
            current--;
            setThirst(player, current);
        }
        updateDehydration(player, current);
        if (current == 0 && player.tickCount % 100 == 0) {
            player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 120, 0, false, false, true));
        }
    }

    /**
     * 口渴低于 30% 进入“缺水”，低于 10% 进入“严重缺水”。
     * 直接改攻击速度 / 攻击伤害 / 移动速度三个属性，不依赖自定义图标。
     */
    private static void updateDehydration(Player player, int thirst) {
        int level = thirst <= SEVERE_THRESHOLD ? 2 : thirst <= DEHYDRATION_THRESHOLD ? 1 : 0;
        double attackSpeed = level == 2 ? -0.25 : level == 1 ? -0.12 : 0.0;
        double attackDamage = level == 2 ? -0.30 : level == 1 ? -0.15 : 0.0;
        double movement = level == 2 ? -0.10 : level == 1 ? -0.05 : 0.0;
        applyModifier(player, Attributes.ATTACK_SPEED, DEHYDRATION_ATTACK_SPEED, attackSpeed);
        applyModifier(player, Attributes.ATTACK_DAMAGE, DEHYDRATION_ATTACK_DAMAGE, attackDamage);
        applyModifier(player, Attributes.MOVEMENT_SPEED, DEHYDRATION_MOVEMENT, movement);

        int old = DEHYDRATION_LEVEL.getOrDefault(player.getUUID(), 0);
        if (level != old) {
            DEHYDRATION_LEVEL.put(player.getUUID(), level);
            if (level == 1) {
                player.sendOverlayMessage(Component.literal(
                        "缺水：攻击速度 -12%，攻击伤害 -15%，移动速度 -5%"));
            } else if (level == 2) {
                player.sendOverlayMessage(Component.literal(
                        "严重缺水：攻击速度 -25%，攻击伤害 -30%，移动速度 -10%"));
            } else if (old > 0) {
                player.sendOverlayMessage(Component.literal("补水完成，缺水状态解除"));
            }
        }
        if (level == 2 && player.tickCount % 80 == 0) {
            player.addEffect(new MobEffectInstance(MobEffects.MINING_FATIGUE, 100, 0, false, false, true));
        }
    }

    private static void applyModifier(Player player, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute,
                                      Identifier id, double amount) {
        AttributeInstance instance = player.getAttribute(attribute);
        if (instance == null) return;
        if (amount == 0.0) {
            instance.removeModifier(id);
        } else {
            instance.addOrUpdateTransientModifier(new AttributeModifier(
                    id, amount, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    private static void clearDehydration(Player player) {
        applyModifier(player, Attributes.ATTACK_SPEED, DEHYDRATION_ATTACK_SPEED, 0.0);
        applyModifier(player, Attributes.ATTACK_DAMAGE, DEHYDRATION_ATTACK_DAMAGE, 0.0);
        applyModifier(player, Attributes.MOVEMENT_SPEED, DEHYDRATION_MOVEMENT, 0.0);
        DEHYDRATION_LEVEL.remove(player.getUUID());
    }

    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();
        Level level = event.getLevel();
        if (level.isClientSide() || !(player instanceof ServerPlayer) || !isRiverSource(level, event.getPos())) return;

        ItemStack held = event.getItemStack();
        if (held.is(Items.GLASS_BOTTLE)) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            held.shrink(1);
            give(player, new ItemStack(rawWaterBottle));
            player.sendOverlayMessage(Component.literal("取得河水，饮用可能引起恶心；可在熔炉或营火中煮沸"));
            return;
        }
        if (!held.isEmpty()) return;

        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        long now = level.getGameTime();
        long allowedAt = NEXT_DIRECT_DRINK.getOrDefault(player.getUUID(), 0L);
        if (now < allowedAt) return;
        NEXT_DIRECT_DRINK.put(player.getUUID(), now + DIRECT_DRINK_COOLDOWN);
        drinkUntreatedWater(player, 4);
    }

    private static boolean isRiverSource(Level level, net.minecraft.core.BlockPos pos) {
        if (!level.getBiome(pos).is(BiomeTags.IS_RIVER)) return false;
        BlockState block = level.getBlockState(pos);
        FluidState fluid = block.getFluidState();
        return fluid.isSource() && fluid.is(Fluids.WATER);
    }

    public static void drinkUntreatedWater(Player player, int amount) {
        if (player.level().isClientSide()) return;
        restore(player, amount);
        if (player.getRandom().nextFloat() < 0.6F) {
            player.addEffect(new MobEffectInstance(MobEffects.NAUSEA, 200, 0, false, true, true));
            player.sendOverlayMessage(Component.literal("生河水不洁净！感到恶心"));
        } else {
            player.sendOverlayMessage(Component.literal("喝下了生河水，下次最好先煮沸"));
        }
    }

    /** 喝下药水后获得“补水”效果；效果持续期间持续回复口渴，且口渴不掉。 */
    public static void startHydration(Player player, int durationTicks) {
        if (player.level().isClientSide() || thirstAttachment == null) return;
        int ticks = Math.max(20, durationTicks);
        player.addEffect(new MobEffectInstance(hydrationEffect(player), ticks, 0, false, true, true));
        player.sendOverlayMessage(Component.literal("补水：持续 " + durationLabel(ticks)));
    }

    private static String durationLabel(int ticks) {
        int seconds = Math.max(1, ticks / 20);
        if (seconds < 60) return seconds + " 秒";
        int minutes = seconds / 60;
        int rest = seconds % 60;
        return rest == 0 ? minutes + " 分钟" : minutes + " 分 " + rest + " 秒";
    }

    private static Holder<MobEffect> hydrationEffect(Player player) {
        return player.level().registryAccess().lookupOrThrow(Registries.MOB_EFFECT)
                .getOrThrow(HYDRATION_EFFECT_KEY);
    }

    public static void restore(Player player, int amount) {
        if (player.level().isClientSide() || thirstAttachment == null) return;
        Difficulty difficulty = player.level().getDifficulty();
        if ((difficulty != Difficulty.NORMAL && difficulty != Difficulty.HARD)
                || player.isCreative() || player.isSpectator()) return;
        int current = attachmentHolder(player).getData(thirstAttachment);
        setThirst(player, Math.min(MAX_THIRST, current + Math.max(0, amount)));
    }

    private static void setThirst(Player player, int value) {
        int clamped = Math.max(0, Math.min(MAX_THIRST, value));
        IAttachmentHolder holder = attachmentHolder(player);
        if (holder.getData(thirstAttachment) == clamped) return;
        holder.setData(thirstAttachment, clamped);
        holder.syncData(thirstAttachment);
        updateDehydration(player, clamped);
    }

    public static int thirst(Player player) {
        if (thirstAttachment == null || player == null) return MAX_THIRST;
        return attachmentHolder(player).getData(thirstAttachment);
    }

    private static IAttachmentHolder attachmentHolder(Player player) {
        return (IAttachmentHolder) (Object) player;
    }

    public static String hudLine(net.minecraft.client.Minecraft mc) {
        // 联机到没装本模组的服务器时，客户端没有服务端数据，别显示一个永远 20/20 的假口渴值
        if (mc.player == null || mc.level == null || !mc.hasSingleplayerServer() || !active(mc.player)) return "";
        int value = thirst(mc.player);
        String suffix = value <= SEVERE_THRESHOLD ? "（严重缺水）"
                : value <= DEHYDRATION_THRESHOLD ? "（缺水）" : "";
        if (mc.player.hasEffect(hydrationEffect(mc.player))) suffix = "（补水）" + suffix;
        return "口渴 " + value + "/" + MAX_THIRST + suffix;
    }

    /** 10 个小水滴，位置和原版饥饿条一样；每滴代表 2 点，奇数时显示半滴。 */
    public static void renderHud(net.minecraft.client.gui.GuiGraphicsExtractor g, net.minecraft.client.Minecraft mc) {
        if (mc.player == null || mc.level == null || !mc.hasSingleplayerServer() || !active(mc.player)) return;
        int value = thirst(mc.player);
        int right = g.guiWidth() / 2 + 91;
        int top = g.guiHeight() - 49;
        if (mc.player.getAirSupply() < mc.player.getMaxAirSupply()) top -= 10;
        for (int i = 0; i < 10; i++) {
            int amount = Math.max(0, Math.min(2, value - i * 2));
            drawDrop(g, right - i * 8 - 9, top, amount);
        }
    }

    private static void drawDrop(net.minecraft.client.gui.GuiGraphicsExtractor g, int x, int y, int amount) {
        int outline = 0xFF08262E;
        int empty = 0xFF16333A;
        int fill = 0xFF3FB6D8;
        int shine = 0xFFA9E9F5;
        for (int row = 0; row < 8; row++) {
            for (int col = 0; col < 8; col++) {
                if (DROP_SHAPE[row].charAt(col) == '#') {
                    g.fill(x + col, y + row, x + col + 1, y + row + 1, outline);
                } else if (DROP_INNER[row].charAt(col) == '#') {
                    g.fill(x + col, y + row, x + col + 1, y + row + 1, empty);
                }
            }
        }
        if (amount <= 0) return;
        for (int row = 0; row < 8; row++) {
            for (int col = 0; col < 8; col++) {
                boolean outlinePixel = DROP_SHAPE[row].charAt(col) == '#';
                boolean innerPixel = DROP_INNER[row].charAt(col) == '#';
                if (!outlinePixel && !innerPixel) continue;
                // 半滴保留靠右的一半（含轮廓），不然只剩一个小色点；和右边整滴连在一起
                if (amount == 1 && col < 4) continue;
                if (amount == 1 || innerPixel) {
                    g.fill(x + col, y + row, x + col + 1, y + row + 1, fill);
                }
            }
        }
        if (amount == 2) {
            g.fill(x + 2, y + 2, x + 3, y + 3, shine);
            g.fill(x + 2, y + 3, x + 3, y + 4, shine);
        }
    }

    private static final String[] DROP_SHAPE = {
            "....##..",
            "...####.",
            "..######",
            ".#######",
            ".#######",
            ".#######",
            "..#####.",
            "...###.."
    };

    private static final String[] DROP_INNER = {
            "........",
            "....#...",
            "..####..",
            "..#####.",
            ".######.",
            ".######.",
            "..####..",
            "........"
    };

    public static boolean active(Player player) {
        if (player == null || player.level() == null) return false;
        Difficulty difficulty = player.level().getDifficulty();
        return (difficulty == Difficulty.NORMAL || difficulty == Difficulty.HARD)
                && !player.isCreative() && !player.isSpectator();
    }

    private static void give(Player player, ItemStack stack) {
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false, net.minecraft.util.Prediction.SERVER_ONLY);
        }
    }

    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || thirstAttachment == null) return;
        setThirst(player, MAX_THIRST);
        clearDehydration(player);
    }

    public static void onPlayerLogout(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        NEXT_DIRECT_DRINK.remove(event.getEntity().getUUID());
        DEHYDRATION_LEVEL.remove(event.getEntity().getUUID());
    }
}

