package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Lightweight survival warnings shared by the HUD and practical-tools panel. */
public final class SurvivalTools {

    private SurvivalTools() {
    }

    public static List<String> warnings(Minecraft mc) {
        List<String> warnings = new ArrayList<>();
        if (!CompanionConfig.survivalAlerts() || mc.player == null) return warnings;

        float health = mc.player.getHealth();
        if (health <= 6.0F) warnings.add(String.format("生命值偏低 %.0f/%.0f", health, mc.player.getMaxHealth()));
        int food = mc.player.getFoodData().getFoodLevel();
        if (food <= 6) warnings.add("饥饿值偏低 " + food + "/20");

        ItemStack held = mc.player.getMainHandItem();
        if (!held.isEmpty() && held.isDamageableItem()) {
            int remaining = held.getMaxDamage() - held.getDamageValue();
            int percent = (int) Math.floor(100.0 * remaining / held.getMaxDamage());
            if (percent <= 15) warnings.add("手持 " + held.getHoverName().getString() + " 耐久 " + percent + "%");
        }
        return warnings;
    }

    public static String status(Minecraft mc) {
        if (!CompanionConfig.survivalAlerts()) return "提醒已关闭，点击开启";
        List<String> warnings = warnings(mc);
        return warnings.isEmpty() ? "状态正常，低血量、饥饿与手持物品低耐久提醒已启用"
                : String.join("，", warnings);
    }
}
