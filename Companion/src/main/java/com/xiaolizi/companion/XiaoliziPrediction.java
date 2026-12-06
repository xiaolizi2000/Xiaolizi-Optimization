package com.xiaolizi.companion;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * 种子级地形预览：直接问服务端的区块生成器要高度和生物群系，
 * 不加载区块，也不依赖原版地图。Terralith 这类改世界生成的模组会自动生效，
 * 因为这里用的是它注册进服务端的 ChunkGenerator / BiomeSource。
 */
public final class XiaoliziPrediction {

    private static final int SIZE = 128;
    private static final int BATCH = 320;
    private static final Identifier TEXTURE_ID =
            Identifier.fromNamespaceAndPath("xiaolizi_companion", "seed_preview");

    private static volatile int requestId;
    private static volatile boolean running;
    private static volatile int progress;
    private static int activeCenterX;
    private static int activeCenterZ;
    private static int activeRadius = -1;

    private static volatile int readyCenterX;
    private static volatile int readyCenterZ;
    private static volatile int readyRadius = -1;
    private static volatile int readyVersion;
    private static int uploadedVersion;
    private static volatile int[] readyPixels;

    private static DynamicTexture texture;

    private XiaoliziPrediction() {
    }

    /** 地图界面调用：请求以 (cx,cz) 为中心、半径 radius 的预览。 */
    public static boolean request(Minecraft mc, int cx, int cz, int radius) {
        if (mc == null || mc.level == null) return false;
        if (!mc.isLocalServer()) return false;
        if (!"overworld".equals(mc.level.dimension().identifier().getPath())) return false;
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null || !server.isRunning()) return false;

        int step = Math.max(1, (int) Math.ceil(radius * 2.0 / (SIZE - 1)));
        if (readyRadius == radius && readyCenterX == cx && readyCenterZ == cz && readyPixels != null) {
            return true;
        }
        if (running && activeCenterX == cx && activeCenterZ == cz && activeRadius == radius) {
            return true;
        }
        int id = ++requestId;
        running = true;
        progress = 0;
        activeCenterX = cx;
        activeCenterZ = cz;
        activeRadius = radius;
        ResourceKey<Level> key = mc.level.dimension();
        server.execute(() -> start(server, key, id, cx, cz, radius, step));
        return true;
    }

    private static void start(MinecraftServer server, ResourceKey<Level> key, int id,
                              int cx, int cz, int radius, int step) {
        if (id != requestId) return;
        ServerLevel level = server.getLevel(key);
        if (level == null) {
            running = false;
            return;
        }
        try {
            ChunkGenerator generator = level.getChunkSource().getGenerator();
            RandomState randomState = level.getChunkSource().randomState();
            Job job = new Job(server, level, generator, randomState, id, cx, cz, radius, step,
                    generator.getSeaLevel(), generator.getMinY());
            step(job);
        } catch (Throwable t) {
            running = false;
            progress = -1;
        }
    }

    private static void step(Job job) {
        if (job.id != requestId || !job.server.isRunning()) {
            if (job.id == requestId) running = false;
            return;
        }
        int total = SIZE * SIZE;
        int end = Math.min(total, job.cursor + BATCH);
        for (; job.cursor < end; job.cursor++) {
            int index = job.cursor;
            int ix = index % SIZE;
            int iz = index / SIZE;
            int wx = job.centerX + (ix - SIZE / 2) * job.step;
            int wz = job.centerZ + (iz - SIZE / 2) * job.step;
            int height = job.generator.getBaseHeight(wx, wz, Heightmap.Types.OCEAN_FLOOR_WG,
                    job.level, job.randomState);
            Holder<Biome> holder = job.level.getUncachedNoiseBiome(wx >> 2, Math.max(job.minY, height) >> 2, wz >> 2);
            Biome biome = holder.value();
            String path = holder.unwrapKey().map(k -> k.identifier().getPath()).orElse("");
            job.heights[index] = height;
            job.colors[index] = baseColor(biome, path, wx, wz, height, job.seaLevel);
        }
        progress = (int) (job.cursor * 100L / total);
        if (job.cursor >= total) {
            finish(job);
        } else {
            // 重新排到服务端队列尾部，让主线程有机会跑 tick，不会一次性卡死。
            job.server.execute(() -> step(job));
        }
    }

    private static void finish(Job job) {
        int[] pixels = new int[SIZE * SIZE];
        for (int z = 0; z < SIZE; z++) {
            for (int x = 0; x < SIZE; x++) {
                int i = x + z * SIZE;
                int height = job.heights[i];
                int rgb = job.colors[i];
                int west = job.heights[x > 0 ? i - 1 : i];
                int east = job.heights[x < SIZE - 1 ? i + 1 : i];
                int north = job.heights[z > 0 ? i - SIZE : i];
                int south = job.heights[z < SIZE - 1 ? i + SIZE : i];
                float shade = 1.0f + (west - east + north - south) * 0.018f;
                shade = Math.max(0.72f, Math.min(1.28f, shade));
                // 高处往岩石/雪线过渡，低处保持群系本色。
                if (height > job.seaLevel + 105) {
                    float t = Math.min(1.0f, (height - job.seaLevel - 105) / 55.0f);
                    rgb = blend(rgb, 0x8C8F88, t * 0.8f);
                }
                if (height > job.seaLevel + 155) {
                    float t = Math.min(1.0f, (height - job.seaLevel - 155) / 45.0f);
                    rgb = blend(rgb, 0xF2F7F7, t);
                }
                pixels[i] = abgr(shade(rgb, shade));
            }
        }
        readyPixels = pixels;
        readyCenterX = job.centerX;
        readyCenterZ = job.centerZ;
        readyRadius = job.radius;
        readyVersion++;
        running = false;
        progress = 100;
    }

    private static int baseColor(Biome biome, String path, int x, int z, int height, int seaLevel) {
        int water = biome.getSpecialEffects().waterColor();
        boolean ocean = path.contains("ocean") || path.contains("sea") || path.contains("reef")
                || path.contains("kelp") || path.contains("coral");
        boolean river = path.contains("river") || path.contains("stream");
        if (height < seaLevel && (ocean || river || height < seaLevel - 4)) {
            float depth = Math.min(1.0f, (seaLevel - height) / 34.0f);
            return blend(water, 0x0A2138, depth * 0.75f);
        }

        boolean beach = path.contains("beach") || path.contains("shore") || path.contains("coast");
        if (beach || (height <= seaLevel + 2 && (ocean || river))) {
            return 0xD8C68C;
        }

        float temperature = biome.getBaseTemperature();
        boolean snowy = temperature < 0.14f || path.contains("snow") || path.contains("frozen")
                || path.contains("ice") || path.contains("glacier") || path.contains("frost");
        if (snowy) {
            return blend(0xE8F1F2, 0xFFFFFF, Math.min(1.0f, (seaLevel + 90 - height) / 120.0f) * 0.35f);
        }

        boolean desert = path.contains("desert") || path.contains("dune") || path.contains("badlands")
                || path.contains("mesa") || path.contains("canyon") || path.contains("arid");
        if (desert) {
            return path.contains("badlands") || path.contains("mesa") ? 0xC07A46 : 0xDCC58C;
        }

        boolean swamp = path.contains("swamp") || path.contains("marsh") || path.contains("bayou")
                || path.contains("wetland");
        if (swamp) {
            return blend(0x4F6C3B, biome.getGrassColor(x, z), 0.35f);
        }

        int grass = biome.getGrassColor(x, z);
        boolean mountain = path.contains("peak") || path.contains("summit") || path.contains("mountain")
                || path.contains("cliff") || path.contains("highland") || path.contains("alpine");
        if (mountain && height > seaLevel + 80) {
            float t = Math.min(1.0f, (height - seaLevel - 80) / 70.0f);
            grass = blend(grass, 0x8E9189, t * 0.85f);
        }
        return grass;
    }

    private static int shade(int rgb, float amount) {
        int r = Math.min(255, Math.round(((rgb >> 16) & 0xFF) * amount));
        int g = Math.min(255, Math.round(((rgb >> 8) & 0xFF) * amount));
        int b = Math.min(255, Math.round((rgb & 0xFF) * amount));
        return (r << 16) | (g << 8) | b;
    }

    private static int blend(int a, int b, float t) {
        t = Math.max(0.0f, Math.min(1.0f, t));
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        int r = Math.round(ar + (br - ar) * t);
        int g = Math.round(ag + (bg - ag) * t);
        int bl = Math.round(ab + (bb - ab) * t);
        return (r << 16) | (g << 8) | bl;
    }

    private static int abgr(int rgb) {
        // NativeImage.setPixel 这里吃的是 0xAARRGGBB，和原版 MapColor 的打包格式一致。
        return 0xFF000000 | (rgb & 0xFFFFFF);
    }

    public static boolean matches(int centerX, int centerZ, int radius) {
        return readyPixels != null && readyCenterX == centerX && readyCenterZ == centerZ
                && readyRadius == radius;
    }

    public static boolean isRunning() {
        return running;
    }

    /** 关闭预测或退出地图时中止正在采样的任务，别让服务端继续算。 */
    public static void cancel() {
        requestId++;
        running = false;
        progress = 0;
    }

    public static int progress() {
        return progress;
    }

    /** 在地图画布上铺预测图层；没有匹配的预览时返回 false。 */
    public static boolean draw(GuiGraphicsExtractor g, int x, int y, int size,
                               int centerX, int centerZ, int radius) {
        if (!matches(centerX, centerZ, radius)) return false;
        if (texture == null || uploadedVersion != readyVersion) {
            upload();
            if (texture == null) return false;
        }
        g.blit(TEXTURE_ID, x, y, x + size, y + size, 0.0f, 1.0f, 0.0f, 1.0f);
        return true;
    }

    private static void upload() {
        if (readyPixels == null) return;
        try {
            NativeImage image = new NativeImage(SIZE, SIZE, false);
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) {
                    image.setPixel(x, y, readyPixels[x + y * SIZE]);
                }
            }
            if (texture == null) {
                texture = new DynamicTexture(() -> "xiaolizi_seed_preview", image);
                Minecraft.getInstance().getTextureManager().register(TEXTURE_ID, texture);
            } else {
                texture.setPixels(image);
                texture.upload();
            }
            uploadedVersion = readyVersion;
        } catch (Throwable ignored) {
            texture = null;
        }
    }

    private static final class Job {
        final MinecraftServer server;
        final ServerLevel level;
        final ChunkGenerator generator;
        final RandomState randomState;
        final int id;
        final int centerX;
        final int centerZ;
        final int radius;
        final int step;
        final int seaLevel;
        final int minY;
        final int[] heights = new int[SIZE * SIZE];
        final int[] colors = new int[SIZE * SIZE];
        int cursor;

        Job(MinecraftServer server, ServerLevel level, ChunkGenerator generator, RandomState randomState,
            int id, int centerX, int centerZ, int radius, int step, int seaLevel, int minY) {
            this.server = server;
            this.level = level;
            this.generator = generator;
            this.randomState = randomState;
            this.id = id;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.radius = radius;
            this.step = step;
            this.seaLevel = seaLevel;
            this.minY = minY;
        }
    }
}

