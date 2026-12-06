package com.xiaolizi.companion;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * 拆解规则：把一件成品拆回材料。
 *
 * <p>不依赖配方表——26.3 的合成配方在服务端，客户端拿不稳；这里按物品 id 的
 * "材质前缀 + 装备后缀" 直接算：返还原始材料的一半（向上取整），木棍之类的小件不返还。
 * 例：铁镐 3 铁 → 2 铁；钻石头盔 5 钻 → 3 钻石；金剑 2 金 → 1 金锭。</p>
 */
public final class SalvageRules {

    /** 一条产出。 */
    public record Out(Item item, int count) {
    }

    private SalvageRules() {
    }

    public static List<Out> salvageOf(ItemStack stack) {
        return salvageOf(stack, true);
    }

    /** 配方级的完整返还（工作台一键拆解用，再按耐久折算）。 */
    public static List<Out> salvageFull(ItemStack stack) {
        return salvageOf(stack, false);
    }

    /** 耐久剩余比例 0..1；不可损耗的物品算满。 */
    public static double durabilityFraction(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.isDamageableItem()) return 1.0;
        int max = stack.getMaxDamage();
        if (max <= 0) return 1.0;
        int left = max - stack.getDamageValue();
        return Math.max(0.0, Math.min(1.0, left / (double) max));
    }

    /**
     * 按耐久折算的拆解产出：满耐久给配方级整份，越用越少，最少每样给 1 个。
     * 例：铁镐（3 铁）满耐久 → 3 铁；剩 60% → 2 铁；只剩一丝 → 1 铁。
     */
    public static List<Out> salvageByDurability(ItemStack stack) {
        List<Out> full = salvageFull(stack);
        if (full.isEmpty()) return full;
        float f = (float) durabilityFraction(stack);
        List<Out> out = new ArrayList<>();
        for (Out o : full) {
            int c = Math.max(1, Math.min(o.count(), Math.round(o.count() * f)));
            out.add(new Out(o.item(), c));
        }
        return out;
    }

    private static List<Out> salvageOf(ItemStack stack, boolean half) {
        List<Out> out = new ArrayList<>();
        if (stack == null || stack.isEmpty()) return out;
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();

        // 特殊件先单独处理
        List<Out> special = special(path);
        if (special != null) return special;

        Item material = materialOf(path);
        if (material == null) return out;
        int base = baseCount(path);
        if (base <= 0) return out;

        int give = half ? (base + 1) / 2 : base;
        if (give >= base && !half) {
            out.add(new Out(material, base));
            return out;
        }
        if (give > 0 && give < base) out.add(new Out(material, give));
        return out;
    }

    public static boolean canSalvage(ItemStack stack) {
        return !salvageOf(stack).isEmpty();
    }

    private static Item materialOf(String path) {
        if (path.startsWith("wooden_")) return Items.OAK_PLANKS;
        if (path.startsWith("stone_")) return Items.COBBLESTONE;
        if (path.startsWith("iron_")) return Items.IRON_INGOT;
        if (path.startsWith("golden_")) return Items.GOLD_INGOT;
        if (path.startsWith("diamond_")) return Items.DIAMOND;
        if (path.startsWith("netherite_")) return Items.NETHERITE_SCRAP;
        if (path.startsWith("leather_")) return Items.LEATHER;
        if (path.startsWith("chainmail_")) return Items.IRON_INGOT;
        return null;
    }

    private static int baseCount(String path) {
        if (path.endsWith("_pickaxe")) return 3;
        if (path.endsWith("_axe")) return 3;
        if (path.endsWith("_shovel")) return 1;
        if (path.endsWith("_hoe")) return 2;
        if (path.endsWith("_sword")) return 2;
        if (path.endsWith("_helmet")) return 5;
        if (path.endsWith("_chestplate")) return 8;
        if (path.endsWith("_leggings")) return 7;
        if (path.endsWith("_boots")) return 4;
        return 0;
    }

    private static List<Out> special(String path) {
        List<Out> out = new ArrayList<>();
        switch (path) {
            case "bow" -> {
                out.add(new Out(Items.STRING, 2));
                out.add(new Out(Items.STICK, 1));
            }
            case "crossbow" -> {
                out.add(new Out(Items.STRING, 2));
                out.add(new Out(Items.IRON_INGOT, 1));
            }
            case "fishing_rod" -> {
                out.add(new Out(Items.STRING, 1));
                out.add(new Out(Items.STICK, 1));
            }
            case "shield" -> out.add(new Out(Items.OAK_PLANKS, 3));
            case "shears" -> out.add(new Out(Items.IRON_INGOT, 1));
            case "flint_and_steel" -> {
                out.add(new Out(Items.IRON_INGOT, 1));
                out.add(new Out(Items.FLINT, 1));
            }
            case "bucket" -> out.add(new Out(Items.IRON_INGOT, 2));
            case "anvil", "chipped_anvil", "damaged_anvil" -> out.add(new Out(Items.IRON_INGOT, 16));
            case "hopper" -> out.add(new Out(Items.IRON_INGOT, 3));
            case "cauldron" -> out.add(new Out(Items.IRON_INGOT, 3));
            case "minecart" -> out.add(new Out(Items.IRON_INGOT, 3));
            case "iron_bars" -> out.add(new Out(Items.IRON_INGOT, 3));
            case "rail" -> out.add(new Out(Items.IRON_INGOT, 3));
            case "compass" -> out.add(new Out(Items.IRON_INGOT, 2));
            case "clock" -> out.add(new Out(Items.GOLD_INGOT, 2));
            case "piston" -> {
                out.add(new Out(Items.IRON_INGOT, 1));
                out.add(new Out(Items.OAK_PLANKS, 2));
            }
            case "note_block" -> out.add(new Out(Items.OAK_PLANKS, 4));
            case "bookshelf" -> {
                out.add(new Out(Items.BOOK, 3));
                out.add(new Out(Items.OAK_PLANKS, 3));
            }
            case "enchanting_table" -> {
                out.add(new Out(Items.DIAMOND, 1));
                out.add(new Out(Items.OBSIDIAN, 2));
            }
            default -> {
                return null;
            }
        }
        return out;
    }
}
