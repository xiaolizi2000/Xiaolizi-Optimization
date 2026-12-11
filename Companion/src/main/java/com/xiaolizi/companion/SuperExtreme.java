package com.xiaolizi.companion;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.GraphicsPreset;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.PrioritizeChunkUpdates;
import net.minecraft.client.TextureFilteringMethod;
import net.minecraft.server.level.ParticleStatus;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

/**
 * 超高速：把原版画质压到合法下限，并把常见性能/视觉模组的配置文件一起改成最低档。
 *
 * <p>和「极限降载」不同，这一档是持久设置：开启后不会因为退出世界自动还原，适合低配机
 * 常驻。原版选项立刻生效；Sodium、Sodium Extra、EntityCulling、ImmediatelyFast、MoreCulling、
 * BadOptimizations、Distant Horizons、LambDynamicLights、EMF/ETF、OptimizeCore 这些模组的
 * 配置文件会先备份再写入，重启游戏后完全生效。关掉开关会把原版选项和模组配置一起还原。</p>
 */
public final class SuperExtreme {

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("xiaolizi-companion/super-extreme");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static final String[] MOD_CONFIGS = {
            "sodium-options.json",
            "sodium-extra-options.json",
            "entityculling.json",
            "immediatelyfast.json",
            "moreculling.toml",
            "badoptimizations.txt",
            "DistantHorizons.toml",
            "lambdynlights.toml",
            "entity_model_features.json",
            "entity_texture_features.json",
            "optimizecore.json"
    };

    private static boolean applied;
    private static boolean presetApplied;
    private static boolean modsApplied;
    private static int checkTimer;

    private SuperExtreme() {
    }

    public static boolean enabled() {
        try {
            return CompanionClientConfig.SUPER_EXTREME.get();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static String label() {
        if (!enabled()) return "关";
        return applied ? "开" : "开 · 重启后满档";
    }

    public static void toggle() {
        Minecraft mc = Minecraft.getInstance();
        boolean next = !enabled();
        try {
            CompanionClientConfig.SUPER_EXTREME.set(next);
            CompanionClientConfig.SPEC.save();
        } catch (Throwable ignored) {
        }
        checkTimer = 0;
        if (next) {
            // 和极限降载互斥：先把极限降载的原值还回去，再抓超高速的基线。
            try {
                if (Extreme.enabled()) {
                    CompanionClientConfig.EXTREME.set(false);
                    CompanionClientConfig.SPEC.save();
                    Extreme.tick(mc);
                }
            } catch (Throwable ignored) {
            }
            RenderRange.restoreNow(mc);
            PerfGovernor.restoreNow(mc);
            apply(mc, true);
        } else {
            restore(mc);
        }
    }

    /** 每 tick 调，排在 PerfGovernor / RenderRange / Extreme 之后，超高速说了算。 */
    public static void tick(Minecraft mc) {
        if (mc == null || mc.options == null) return;
        if (!enabled()) {
            if (applied) restore(mc);
            return;
        }
        if (!applied) {
            apply(mc, true);
            return;
        }
        if (++checkTimer >= 20) {
            checkTimer = 0;
            apply(mc, false);
        }
    }

    private static void apply(Minecraft mc, boolean first) {
        if (mc == null || mc.options == null) return;
        try {
            Options o = mc.options;
            if (first && !backupExists(mc)) capture(mc);
            int changed = applyOptions(o);
            if (first && !modsApplied) {
                applyModConfigs(mc);
                modsApplied = true;
            }
            applied = true;
            if (changed > 0) {
                try {
                    o.save();
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ex) {
            LOG.warn("[xl-turbo] 应用失败", ex);
        }
    }

    private static int applyOptions(Options o) {
        int changed = 0;
        if (!presetApplied) {
            set(o.graphicsPreset(), GraphicsPreset.FAST);
            presetApplied = true;
            changed++;
        }
        // 视距 2 区块、模拟距离 5 区块是原版允许的最低值。
        changed += set(o.renderDistance(), 2) ? 1 : 0;
        changed += set(o.simulationDistance(), 5) ? 1 : 0;
        changed += set(o.particles(), ParticleStatus.MINIMAL) ? 1 : 0;
        changed += set(o.cloudStatus(), CloudStatus.OFF) ? 1 : 0;
        changed += set(o.cloudRange(), 0) ? 1 : 0;
        changed += set(o.weatherRadius(), 0) ? 1 : 0;
        changed += set(o.ambientOcclusion(), false) ? 1 : 0;
        changed += set(o.entityShadows(), false) ? 1 : 0;
        changed += set(o.vignette(), false) ? 1 : 0;
        changed += set(o.improvedTransparency(), false) ? 1 : 0;
        changed += set(o.cutoutLeaves(), false) ? 1 : 0;
        changed += set(o.biomeBlendRadius(), 0) ? 1 : 0;
        changed += set(o.menuBackgroundBlurriness(), 0) ? 1 : 0;
        changed += set(o.screenEffectScale(), 0.0) ? 1 : 0;
        changed += set(o.fovEffectScale(), 0.0) ? 1 : 0;
        changed += set(o.darknessEffectScale(), 0.0) ? 1 : 0;
        changed += set(o.entityDistanceScaling(), 0.5) ? 1 : 0;
        changed += set(o.chunkSectionFadeInTime(), 0.0) ? 1 : 0;
        changed += set(o.mipmapLevels(), 0) ? 1 : 0;
        changed += set(o.maxAnisotropyBit(), 0) ? 1 : 0;
        changed += set(o.textureFiltering(), TextureFilteringMethod.NONE) ? 1 : 0;
        changed += set(o.prioritizeChunkUpdates(), PrioritizeChunkUpdates.NONE) ? 1 : 0;
        changed += set(o.glintStrength(), 0.0) ? 1 : 0;
        changed += set(o.glintSpeed(), 0.0) ? 1 : 0;
        return changed;
    }

    private static <T> boolean set(net.minecraft.client.OptionInstance<T> option, T value) {
        try {
            if (!java.util.Objects.equals(option.get(), value)) {
                option.set(value);
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static void capture(Minecraft mc) {
        try {
            Options o = mc.options;
            JsonObject json = new JsonObject();
            json.addProperty("renderDistance", o.renderDistance().get());
            json.addProperty("simulationDistance", o.simulationDistance().get());
            json.addProperty("particles", o.particles().get().name());
            json.addProperty("cloudStatus", o.cloudStatus().get().name());
            json.addProperty("cloudRange", o.cloudRange().get());
            json.addProperty("weatherRadius", o.weatherRadius().get());
            json.addProperty("ambientOcclusion", o.ambientOcclusion().get());
            json.addProperty("entityShadows", o.entityShadows().get());
            json.addProperty("vignette", o.vignette().get());
            json.addProperty("improvedTransparency", o.improvedTransparency().get());
            json.addProperty("cutoutLeaves", o.cutoutLeaves().get());
            json.addProperty("biomeBlendRadius", o.biomeBlendRadius().get());
            json.addProperty("menuBackgroundBlurriness", o.menuBackgroundBlurriness().get());
            json.addProperty("screenEffectScale", o.screenEffectScale().get());
            json.addProperty("fovEffectScale", o.fovEffectScale().get());
            json.addProperty("darknessEffectScale", o.darknessEffectScale().get());
            json.addProperty("entityDistanceScaling", o.entityDistanceScaling().get());
            json.addProperty("chunkSectionFadeInTime", o.chunkSectionFadeInTime().get());
            json.addProperty("mipmapLevels", o.mipmapLevels().get());
            json.addProperty("maxAnisotropyBit", o.maxAnisotropyBit().get());
            json.addProperty("textureFiltering", o.textureFiltering().get().name());
            json.addProperty("prioritizeChunkUpdates", o.prioritizeChunkUpdates().get().name());
            json.addProperty("glintStrength", o.glintStrength().get());
            json.addProperty("glintSpeed", o.glintSpeed().get());
            json.addProperty("graphicsPreset", o.graphicsPreset().get().name());
            File f = optionsFile(mc);
            f.getParentFile().mkdirs();
            Files.writeString(f.toPath(), GSON.toJson(json), StandardCharsets.UTF_8);
        } catch (Throwable ex) {
            LOG.warn("[xl-turbo] 备份原版选项失败", ex);
        }
    }

    private static void restore(Minecraft mc) {
        if (mc == null || mc.options == null) {
            applied = false;
            presetApplied = false;
            modsApplied = false;
            return;
        }
        try {
            File f = optionsFile(mc);
            if (f.isFile()) {
                JsonObject json = JsonParser.parseString(Files.readString(f.toPath(), StandardCharsets.UTF_8)).getAsJsonObject();
                Options o = mc.options;
                set(o.renderDistance(), json.get("renderDistance").getAsInt());
                set(o.simulationDistance(), json.get("simulationDistance").getAsInt());
                set(o.particles(), ParticleStatus.valueOf(json.get("particles").getAsString()));
                set(o.cloudStatus(), CloudStatus.valueOf(json.get("cloudStatus").getAsString()));
                set(o.cloudRange(), json.get("cloudRange").getAsInt());
                set(o.weatherRadius(), json.get("weatherRadius").getAsInt());
                set(o.ambientOcclusion(), json.get("ambientOcclusion").getAsBoolean());
                set(o.entityShadows(), json.get("entityShadows").getAsBoolean());
                set(o.vignette(), json.get("vignette").getAsBoolean());
                set(o.improvedTransparency(), json.get("improvedTransparency").getAsBoolean());
                set(o.cutoutLeaves(), json.get("cutoutLeaves").getAsBoolean());
                set(o.biomeBlendRadius(), json.get("biomeBlendRadius").getAsInt());
                set(o.menuBackgroundBlurriness(), json.get("menuBackgroundBlurriness").getAsInt());
                set(o.screenEffectScale(), json.get("screenEffectScale").getAsDouble());
                set(o.fovEffectScale(), json.get("fovEffectScale").getAsDouble());
                set(o.darknessEffectScale(), json.get("darknessEffectScale").getAsDouble());
                set(o.entityDistanceScaling(), json.get("entityDistanceScaling").getAsDouble());
                set(o.chunkSectionFadeInTime(), json.get("chunkSectionFadeInTime").getAsDouble());
                set(o.mipmapLevels(), json.get("mipmapLevels").getAsInt());
                set(o.maxAnisotropyBit(), json.get("maxAnisotropyBit").getAsInt());
                set(o.textureFiltering(), TextureFilteringMethod.valueOf(json.get("textureFiltering").getAsString()));
                set(o.prioritizeChunkUpdates(), PrioritizeChunkUpdates.valueOf(json.get("prioritizeChunkUpdates").getAsString()));
                set(o.glintStrength(), json.get("glintStrength").getAsDouble());
                set(o.glintSpeed(), json.get("glintSpeed").getAsDouble());
                set(o.graphicsPreset(), GraphicsPreset.valueOf(json.get("graphicsPreset").getAsString()));
                o.save();
                Files.deleteIfExists(f.toPath());
            }
        } catch (Throwable ex) {
            LOG.warn("[xl-turbo] 还原原版选项失败", ex);
        }
        restoreModConfigs(mc);
        applied = false;
        presetApplied = false;
        modsApplied = false;
        LOG.info("[xl-turbo] 已关闭并还原");
    }

    // ---------------------------------------------------------- 模组配置

    private static void applyModConfigs(Minecraft mc) {
        try {
            File dir = configDir(mc);
            if (!dir.isDirectory()) return;
            modifyJson(new File(dir, "sodium-options.json"), json -> {
                JsonObject q = obj(json, "quality");
                set(q, "hidden_fluid_culling", true);
                set(q, "improved_fluid_shaping", false);
                set(q, "use_closest_point_entity_sort", true);
                set(q, "pixel_filtering_mode", "NEAREST");
                JsonObject p = obj(json, "performance");
                set(p, "chunk_builder_threads", 0);
                set(p, "chunk_build_defer_mode", "ALWAYS");
                set(p, "animate_only_visible_textures", true);
                set(p, "use_entity_culling", true);
                set(p, "use_fog_occlusion", true);
                set(p, "use_spherical_render_fog", false);
                set(p, "use_block_face_culling", true);
                set(p, "use_no_error_g_l_context", true);
                set(p, "quad_splitting_mode", "SAFE");
            });
            modifyJson(new File(dir, "sodium-extra-options.json"), json -> {
                JsonObject a = obj(json, "animation_settings");
                for (String k : new String[]{"animation", "water", "lava", "fire", "portal", "block_animations", "sculk_sensor"}) {
                    set(a, k, false);
                }
                JsonObject p = obj(json, "particle_settings");
                set(p, "particles", false);
                set(p, "rain_splash", false);
                set(p, "block_break", false);
                set(p, "block_breaking", false);
                JsonObject d = obj(json, "detail_settings");
                for (String k : new String[]{"sky", "sun", "moon", "stars", "rain_snow", "biome_colors", "sky_colors"}) {
                    set(d, k, false);
                }
                JsonObject r = obj(json, "render_settings");
                for (String k : new String[]{"light_updates", "item_frame", "armor_stand", "painting", "piston",
                        "beacon_beam", "enchanting_table_book", "item_frame_name_tag", "player_name_tag"}) {
                    set(r, k, false);
                }
                JsonObject e = obj(json, "extra_settings");
                set(e, "prevent_shaders", true);
                set(e, "toasts", false);
                set(e, "advancement_toast", false);
                set(e, "recipe_toast", false);
                set(e, "system_toast", false);
                set(e, "tutorial_toast", false);
                set(e, "show_f_p_s_extended", false);
            });
            modifyJson(new File(dir, "entityculling.json"), json -> {
                set(json, "safeMode", true);
                set(json, "renderNametagsThroughWalls", false);
                set(json, "tracingDistance", 32);
                set(json, "sleepDelay", 20);
                set(json, "hitboxLimit", 20);
                set(json, "tickCulling", true);
                set(json, "skipEntityCulling", false);
                set(json, "skipBlockEntityCulling", false);
                set(json, "blockEntityFrustumCulling", true);
                set(json, "solidLeaves", true);
            });
            modifyJson(new File(dir, "immediatelyfast.json"), json -> {
                set(json, "enhanced_batching", true);
                set(json, "font_atlas_resizing", true);
                set(json, "font_atlas_size", 512);
                set(json, "map_atlas_generation", true);
                set(json, "map_atlas_size", 1024);
                set(json, "skip_text_translucency_sorting", true);
                set(json, "fast_text_lookup", true);
                set(json, "avoid_redundant_framebuffer_switching", true);
                set(json, "batch_animated_item_updates", true);
                set(json, "experimental_sign_text_buffering", true);
            });
            modifyJson(new File(dir, "entity_model_features.json"), json -> {
                set(json, "animationLODDistance", 4);
                set(json, "retainDetailOnLowFps", false);
                set(json, "retainDetailOnLargerMobs", false);
                set(json, "onlyClientPlayerModel", true);
            });
            modifyJson(new File(dir, "entity_texture_features.json"), json -> {
                set(json, "enableCustomTextures", false);
                set(json, "enableCustomBlockEntities", false);
                set(json, "enableEmissiveTextures", false);
                set(json, "enableEnchantedTextures", false);
                set(json, "enableEmissiveBlockEntities", false);
                set(json, "enableArmorAndTrims", false);
                set(json, "enableFullBodyWardenTextures", false);
            });
            modifyJson(new File(dir, "optimizecore.json"), json -> {
                set(json, "itemMergeIntervalTicks", 20);
                set(json, "itemMergeRadius", 4.0);
                set(json, "itemMergeMaxEntities", 128);
                set(json, "aiThrottleDistance", 24.0);
                set(json, "aiThrottleSkipRate", 5);
                set(json, "entityCullDistance", 32.0);
                set(json, "particleBudgetPerTick", 200);
            });
            modifyText(new File(dir, "moreculling.toml"), text -> text
                    .replaceAll("(?m)^(\\s*itemFrameLODRange\\s*=\\s*)[^\\r\\n]*", "$14")
                    .replaceAll("(?m)^(\\s*itemFrame3FaceCullingRange\\s*=\\s*)[^\\r\\n]*", "$11.0")
                    .replaceAll("(?m)^(\\s*leavesCullingMode\\s*=\\s*)[^\\r\\n]*", "$1\"FAST\"")
                    .replaceAll("(?m)^(\\s*leavesCullingAmount\\s*=\\s*)[^\\r\\n]*", "$14")
                    .replaceAll("(?m)^(\\s*solidLeaves\\s*=\\s*)[^\\r\\n]*", "$1true"));
            modifyText(new File(dir, "badoptimizations.txt"), text -> text
                    .replaceAll("(?m)^(\\s*lightmap_time_change_needed_for_update\\s*:\\s*)[^\\r\\n]*", "$1200")
                    .replaceAll("(?m)^(\\s*skycolor_time_change_needed_for_update\\s*:\\s*)[^\\r\\n]*", "$110")
                    .replaceAll("(?m)^(\\s*show_f3_text\\s*:\\s*)[^\\r\\n]*", "$1false")
                    .replaceAll("(?m)^(\\s*log_config\\s*:\\s*)[^\\r\\n]*", "$1false"));
            modifyText(new File(dir, "lambdynlights.toml"), text -> text
                    .replaceAll("(?m)^(\\s*mode\\s*=\\s*)[^\\r\\n]*", "$1\"off\"")
                    .replaceAll("(?m)^(\\s*chunk_rebuild_scheduler\\s*=\\s*)[^\\r\\n]*", "$1\"culling\""));
            modifyText(new File(dir, "DistantHorizons.toml"), text -> text
                    .replaceAll("(?m)^(\\s*realTimeUpdateDistanceRadiusInChunks\\s*=\\s*)[^\\r\\n]*", "$10")
                    .replaceAll("(?m)^(\\s*numberOfThreads\\s*=\\s*)[^\\r\\n]*", "$11")
                    .replaceAll("(?m)^(\\s*threadRunTimeRatio\\s*=\\s*)[^\\r\\n]*", "$1\"0.1\"")
                    .replaceAll("(?m)^(\\s*generationRequestRateLimit\\s*=\\s*)[^\\r\\n]*", "$11")
                    .replaceAll("(?m)^(\\s*enableRealTimeUpdates\\s*=\\s*)[^\\r\\n]*", "$1false")
                    .replaceAll("(?m)^(\\s*enableAntiAliasing\\s*=\\s*)[^\\r\\n]*", "$1false")
                    .replaceAll("(?m)^(\\s*enableSsao\\s*=\\s*)[^\\r\\n]*", "$1false")
                    .replaceAll("(?m)^(\\s*enableCloudRendering\\s*=\\s*)[^\\r\\n]*", "$1false")
                    .replaceAll("(?m)^(\\s*enableBeaconRendering\\s*=\\s*)[^\\r\\n]*", "$1false")
                    .replaceAll("(?m)^(\\s*enableGenericRendering\\s*=\\s*)[^\\r\\n]*", "$1false")
                    .replaceAll("(?m)^(\\s*enableDhFog\\s*=\\s*)[^\\r\\n]*", "$1false")
                    .replaceAll("(?m)^(\\s*maxHorizontalResolution\\s*=\\s*)[^\\r\\n]*", "$1\"CHUNK\"")
                    .replaceAll("(?m)^(\\s*verticalQuality\\s*=\\s*)[^\\r\\n]*", "$1\"HEIGHT_MAP\"")
                    .replaceAll("(?m)^(\\s*lodBiomeBlending\\s*=\\s*)[^\\r\\n]*", "$10")
                    .replaceAll("(?m)^(\\s*maxTexturedLodDetailLevel\\s*=\\s*)[^\\r\\n]*", "$10")
                    .replaceAll("(?m)^(\\s*enableTexturedLods\\s*=\\s*)[^\\r\\n]*", "$1false")
                    .replaceAll("(?m)^(\\s*increaseQualityWhenZoomedIn\\s*=\\s*)[^\\r\\n]*", "$1false")
                    .replaceAll("(?m)^(\\s*maxZoomQualityIncrease\\s*=\\s*)[^\\r\\n]*", "$10")
                    .replaceAll("(?m)^(\\s*ditherDhFade\\s*=\\s*)[^\\r\\n]*", "$1false")
                    .replaceAll("(?m)^(\\s*lodChunkRenderDistanceRadius\\s*=\\s*)[^\\r\\n]*", "$164"));
            LOG.info("[xl-turbo] 已写入 {} 个模组配置（重启后完全生效）", MOD_CONFIGS.length);
        } catch (Throwable ex) {
            LOG.warn("[xl-turbo] 写模组配置失败", ex);
        }
    }

    private static void restoreModConfigs(Minecraft mc) {
        try {
            File dir = configDir(mc);
            File backupDir = backupDir(mc);
            if (!backupDir.isDirectory()) return;
            for (String name : MOD_CONFIGS) {
                File bak = new File(backupDir, name);
                if (!bak.isFile()) continue;
                File target = new File(dir, name);
                Files.copy(bak.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
                Files.deleteIfExists(bak.toPath());
            }
            LOG.info("[xl-turbo] 已还原模组配置");
        } catch (Throwable ex) {
            LOG.warn("[xl-turbo] 还原模组配置失败", ex);
        }
    }

    private static void modifyJson(File file, java.util.function.Consumer<JsonObject> edit) {
        if (!file.isFile()) return;
        try {
            JsonObject json = JsonParser.parseString(Files.readString(file.toPath(), StandardCharsets.UTF_8)).getAsJsonObject();
            backup(file);
            edit.accept(json);
            Files.writeString(file.toPath(), GSON.toJson(json), StandardCharsets.UTF_8);
        } catch (Throwable ex) {
            LOG.warn("[xl-turbo] 改 {} 失败", file.getName(), ex);
        }
    }

    private static void modifyText(File file, java.util.function.UnaryOperator<String> edit) {
        if (!file.isFile()) return;
        try {
            String text = Files.readString(file.toPath(), StandardCharsets.UTF_8);
            String next = edit.apply(text);
            if (next.equals(text)) return;
            backup(file);
            Files.writeString(file.toPath(), next, StandardCharsets.UTF_8);
        } catch (Throwable ex) {
            LOG.warn("[xl-turbo] 改 {} 失败", file.getName(), ex);
        }
    }

    private static JsonObject obj(JsonObject root, String key) {
        JsonElement e = root.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : root;
    }

    private static void set(JsonObject json, String key, boolean value) {
        if (json.has(key)) json.addProperty(key, value);
    }

    private static void set(JsonObject json, String key, int value) {
        if (json.has(key)) json.addProperty(key, value);
    }

    private static void set(JsonObject json, String key, double value) {
        if (json.has(key)) json.addProperty(key, value);
    }

    private static void set(JsonObject json, String key, String value) {
        if (json.has(key)) json.addProperty(key, value);
    }

    private static void backup(File target) {
        if (!target.isFile()) return;
        try {
            File dir = new File(target.getParentFile(), "xiaolizi-super-extreme");
            dir.mkdirs();
            File bak = new File(dir, target.getName());
            if (!bak.isFile()) Files.copy(target.toPath(), bak.toPath(), StandardCopyOption.COPY_ATTRIBUTES);
        } catch (Throwable ignored) {
        }
    }

    private static File configDir(Minecraft mc) {
        return new File(mc.gameDirectory, "config");
    }

    private static File backupDir(Minecraft mc) {
        return new File(configDir(mc), "xiaolizi-super-extreme");
    }

    private static File optionsFile(Minecraft mc) {
        return new File(backupDir(mc), "options-backup.json");
    }

    private static boolean backupExists(Minecraft mc) {
        return optionsFile(mc).isFile();
    }
}
