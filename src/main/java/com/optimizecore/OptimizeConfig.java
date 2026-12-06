package com.optimizecore;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.neoforged.fml.loading.FMLPaths;

/**
 * 极简配置：用 Gson 直接读写 config/optimizecore.json。
 * 不依赖 NeoForge Config API，避免不同版本间的 API 变动。
 */
public final class OptimizeConfig {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static Path configPath;
    private static Values values = new Values();

    private OptimizeConfig() {
    }

    public static Values get() {
        return values;
    }

    public static void load() {
        configPath = FMLPaths.CONFIGDIR.get().resolve("optimizecore.json");
        try {
            if (Files.exists(configPath)) {
                String json = Files.readString(configPath, StandardCharsets.UTF_8);
                Values loaded = GSON.fromJson(json, Values.class);
                if (loaded != null) {
                    values = loaded;
                }
            }
            save();
            OptimizeCore.LOGGER.info("OptimizeCore 配置已加载: {}", configPath);
        } catch (IOException e) {
            OptimizeCore.LOGGER.error("读取配置失败，使用默认值", e);
        }
    }

    public static void save() {
        if (configPath == null) {
            return;
        }
        try {
            Files.createDirectories(configPath.getParent());
            Files.writeString(configPath, GSON.toJson(values), StandardCharsets.UTF_8);
        } catch (IOException e) {
            OptimizeCore.LOGGER.error("写入配置失败", e);
        }
    }

    /** 配置项。字段名即 JSON 键名，改完重启游戏生效。 */
    public static final class Values {

        // ---- 掉落物合并（服务端）----
        /** 是否启用掉落物合并 */
        public boolean itemMerge = true;
        /** 多久执行一次，单位 tick（20 tick = 1 秒） */
        public int itemMergeIntervalTicks = 40;
        /** 以每个玩家为中心的处理半径（格） */
        public double itemMergeRadius = 8.0D;
        /** 单个玩家一次最多扫描多少个掉落物，防止高负载时抖动 */
        public int itemMergeMaxEntities = 256;

        // ---- 生物 AI 降频（服务端）----
        /** 是否启用远处生物 AI 降频 */
        public boolean aiThrottle = true;
        /** 距离最近玩家超过该值（格）时降频 */
        public double aiThrottleDistance = 48.0D;
        /** 降频后每 N tick 才跑一次 AI，1 = 关闭降频 */
        public int aiThrottleSkipRate = 3;

        // ---- 实体渲染剔除（客户端）----
        /** 是否剔除距离过远的实体渲染 */
        public boolean entityCull = true;
        /** 超过该距离（格）的实体不再参与渲染，<= 0 表示不剔除 */
        public double entityCullDistance = 64.0D;

        // ---- 粒子上限（客户端）----
        /** 是否启用粒子上限 */
        public boolean particleCap = true;
        /** 每个客户端 tick 最多新增多少粒子，<= 0 表示不限制 */
        public int particleBudgetPerTick = 1200;
    }
}
