package com.xiaolizi.companion.compat;

import com.xiaolizi.companion.CompanionClientConfig;
import com.xiaolizi.companion.CompanionSettingsScreen;
import net.caffeinemc.mods.sodium.api.config.ConfigEntryPoint;
import net.caffeinemc.mods.sodium.api.config.option.ControlValueFormatter;
import net.caffeinemc.mods.sodium.api.config.structure.BooleanOptionBuilder;
import net.caffeinemc.mods.sodium.api.config.structure.ConfigBuilder;
import net.caffeinemc.mods.sodium.api.config.structure.IntegerOptionBuilder;
import net.caffeinemc.mods.sodium.api.config.structure.ModOptionsBuilder;
import net.caffeinemc.mods.sodium.api.config.structure.OptionPageBuilder;
import net.caffeinemc.mods.sodium.api.config.structure.OptionGroupBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.common.ModConfigSpec.BooleanValue;
import net.neoforged.neoforge.common.ModConfigSpec.IntValue;

/**
 * 把 Xiaolizi's Companion 的常用设置挂进 Sodium 的视频设置界面。
 *
 * <p>NeoForge 的 Sodium 通过 mods.toml 里的
 * {@code sodium:config_api_user} 找到这个类；没有安装 Sodium 时这个类不会被加载，
 * 模组本身仍然可以正常工作。</p>
 */
public final class SodiumConfigIntegration implements ConfigEntryPoint {

    private static final String MOD_ID = "xiaolizicompanion";
    private static final String LANG = "xiaolizicompanion.sodium.";

    @Override
    public void registerConfigLate(ConfigBuilder builder) {
        ModOptionsBuilder mod = builder.registerOwnModOptions()
                .setName("Xiaolizi's Companion")
                .setVersion("1.4.1");

        OptionPageBuilder page = builder.createOptionPage()
                .setName(Component.translatable(LANG + "page"));

        page.addOptionGroup(interfaceGroup(builder));
        page.addOptionGroup(performanceGroup(builder));
        page.addOptionGroup(musicGroup(builder));
        page.addOptionGroup(titleGroup(builder));

        mod.addPage(page);
    }

    private static OptionGroupBuilder interfaceGroup(ConfigBuilder b) {
        return b.createOptionGroup()
                .setName(Component.translatable(LANG + "group.interface"))
                .addOption(boolOpt(b, "light", "xiaolizicompanion.configuration.video.light",
                        CompanionClientConfig.LIGHT, false))
                .addOption(boolOpt(b, "simple", "xiaolizicompanion.configuration.video.simple",
                        CompanionClientConfig.SIMPLE, false))
                .addOption(b.createBooleanOption(id("legacy_style"))
                        .setName(Component.translatable(LANG + "legacy_style"))
                        .setTooltip(Component.translatable(LANG + "legacy_style.tooltip"))
                        .setDefaultValue(false)
                        .setStorageHandler(SodiumConfigIntegration::save)
                        .setBinding(v -> {
                            CompanionClientConfig.STYLE.set(v ? "vanilla" : "modern");
                            save();
                        }, () -> "vanilla".equals(CompanionClientConfig.STYLE.get())))
                .addOption(intOpt(b, "ui_radius", "xiaolizicompanion.configuration.video.uiRadius",
                        CompanionClientConfig.UI_RADIUS, 0, 24, 1, null));
    }

    private static OptionGroupBuilder performanceGroup(ConfigBuilder b) {
        return b.createOptionGroup()
                .setName(Component.translatable(LANG + "group.performance"))
                .addOption(intOpt(b, "render_range", "xiaolizicompanion.configuration.video.renderRange",
                        CompanionClientConfig.RENDER_RANGE, 0, 256, 4,
                        v -> v <= 0 ? Component.translatable("options.off") : Component.literal(Integer.toString(v))))
                .addOption(boolOpt(b, "extreme", "xiaolizicompanion.configuration.video.extreme",
                        CompanionClientConfig.EXTREME, false))
                .addOption(boolOpt(b, "super_extreme", "xiaolizicompanion.configuration.video.superExtreme",
                        CompanionClientConfig.SUPER_EXTREME, false))
                .addOption(b.createIntegerOption(id("gamma"))
                        .setName(Component.translatable("xiaolizicompanion.configuration.video.gamma"))
                        .setTooltip(Component.translatable("xiaolizicompanion.configuration.video.gamma.tooltip"))
                        .setDefaultValue(100)
                        .setRange(0, 100, 1)
                        .setStorageHandler(SodiumConfigIntegration::save)
                        .setValueFormatter(v -> Component.literal(v + "%"))
                        .setBinding(v -> {
                            CompanionClientConfig.GAMMA.set(v / 100.0);
                            save();
                        }, () -> (int) Math.round(CompanionClientConfig.GAMMA.get() * 100)));
    }

    private static OptionGroupBuilder musicGroup(ConfigBuilder b) {
        return b.createOptionGroup()
                .setName(Component.translatable(LANG + "group.music"))
                .addOption(boolOpt(b, "music_enabled", "xiaolizicompanion.configuration.music.enabled",
                        CompanionClientConfig.MUSIC, true))
                .addOption(intOpt(b, "music_volume", "xiaolizicompanion.configuration.music.volume",
                        CompanionClientConfig.MUSIC_VOLUME, 0, 100, 1,
                        v -> Component.literal(v + "%")))
                .addOption(boolOpt(b, "flat_bar", "xiaolizicompanion.configuration.music.flatBar",
                        CompanionClientConfig.MUSIC_FLAT, true))
                .addOption(boolOpt(b, "duck_vanilla", "xiaolizicompanion.configuration.music.duckVanilla",
                        CompanionClientConfig.MUSIC_DUCK, true))
                .addOption(boolOpt(b, "deep_scan", "xiaolizicompanion.configuration.music.deepScan",
                        CompanionClientConfig.MUSIC_DEEP, false))
                .addOption(boolOpt(b, "mod_caption", "xiaolizicompanion.configuration.music.modCaption",
                        CompanionClientConfig.MOD_CAPTION, true));
    }

    private static OptionGroupBuilder titleGroup(ConfigBuilder b) {
        return b.createOptionGroup()
                .setName(Component.translatable(LANG + "group.title"))
                .addOption(boolOpt(b, "title_glass_buttons",
                        "xiaolizicompanion.configuration.music.titleGlassButtons",
                        CompanionClientConfig.TITLE_GLASS_BUTTONS, true))
                .addOption(intOpt(b, "title_dim", "xiaolizicompanion.configuration.music.titleDim",
                        CompanionClientConfig.TITLE_DIM, 0, 120, 1, null))
                .addOption(intOpt(b, "title_glass_opacity",
                        "xiaolizicompanion.configuration.music.titleGlassOpacity",
                        CompanionClientConfig.TITLE_GLASS_OPACITY, 20, 95, 1,
                        v -> Component.literal(v + "%")))
                .addOption(b.createExternalButtonOption(id("open_settings"))
                        .setName(Component.translatable(LANG + "open"))
                        .setTooltip(Component.translatable(LANG + "open.tooltip"))
                        .setScreenConsumer(parent ->
                                Minecraft.getInstance().setScreenAndShow(new CompanionSettingsScreen(parent))));
    }

    private static BooleanOptionBuilder boolOpt(ConfigBuilder b, String path, String labelKey,
                                                 BooleanValue value,
                                                 boolean defaultValue) {
        return b.createBooleanOption(id(path))
                .setName(Component.translatable(labelKey))
                .setTooltip(Component.translatable(labelKey + ".tooltip"))
                .setDefaultValue(defaultValue)
                .setStorageHandler(SodiumConfigIntegration::save)
                .setBinding(v -> {
                    value.set(v);
                    save();
                }, value::get);
    }

    private static IntegerOptionBuilder intOpt(ConfigBuilder b, String path, String labelKey,
                                                IntValue value,
                                                int min, int max, int step,
                                                ControlValueFormatter formatter) {
        IntegerOptionBuilder opt = b.createIntegerOption(id(path))
                .setName(Component.translatable(labelKey))
                .setTooltip(Component.translatable(labelKey + ".tooltip"))
                .setDefaultValue(value.getDefault())
                .setRange(min, max, step)
                .setStorageHandler(SodiumConfigIntegration::save)
                .setValueFormatter(formatter != null ? formatter
                        : v -> Component.literal(Integer.toString(v)))
                .setBinding(v -> {
                    value.set(v);
                    save();
                }, value::get);
        return opt;
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, "sodium/" + path);
    }

    private static void save() {
        try {
            CompanionClientConfig.SPEC.save();
        } catch (Throwable ignored) {
        }
    }
}
