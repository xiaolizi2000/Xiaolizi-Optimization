package com.xiaolizi.companion;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.MapColor.Brightness;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Client-only explored-terrain minimap and compact, editable map annotations. */
public final class XiaoliziMap {

    public record Marker(int id, String name, int x, int z, String dimension, int color) {
    }

    /** 地图上选中的导航目标，给全屏导航 HUD 用。 */
    public record NavTarget(String name, double x, double z, String dimension) {
    }

    private record Point(int x, int z) {
    }

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("xiaolizi-map");
    private static final int FULL_CELLS = 160;
    private static final int UNKNOWN_TERRAIN = 0xFE010203;
    private static final int CACHE_TILE_BLOCKS = 64;
    private static final int CACHE_MEMORY_TILES = 320;
    private static final int CACHE_DISK_TILES = 256;
    private static final long CACHE_DISK_BYTES = 4L * 1024 * 1024;
    private static final long CACHE_FLUSH_INTERVAL_MS = 2000;
    private static final long CACHE_LIVE_REFRESH_MS = 30_000;
    private static final int MAX_MARKERS = 128;
    private static final int MAX_BIG_TILES = 256;
    private static final int MAX_STROKES = 128;
    private static final int MAX_POINTS = 6000;
    private static final long MAX_DATA_BYTES = 1_000_000;
    private static final int[] PALETTE = {
            0xFFFF5B5B, 0xFFFFC857, 0xFF61D095, 0xFF58B8FF, 0xFFC58BFF, 0xFFF4F4F4
    };

    private static final List<Marker> MARKERS = new ArrayList<>();
    private static final List<List<Point>> STROKES = new ArrayList<>();
    private static final List<Integer> STROKE_COLORS = new ArrayList<>();
    private static final List<String> STROKE_DIMENSIONS = new ArrayList<>();
    private static boolean loaded;
    private static int nextMarkerId = 1;
    private static int selectedMarkerId = -1;
    private static int colorIndex;
    private static double navX;
    private static double navZ;
    private static String navDimension = "";
    private static String navName = "";

    private static int[] fullPixels = new int[FULL_CELLS * FULL_CELLS];
    private static long fullUpdatedAt;
    private static int fullCenterX;
    private static int fullCenterZ;
    private static String fullDimension = "";
    private static int[] fullCloudPixels = new int[0];
    private static long fullCloudUpdatedAt;
    private static final Map<TileKey, CacheTile> TERRAIN_CACHE = new LinkedHashMap<>(32, 0.75f, true);
    private static Path terrainCacheDirectory;
    private static long lastCacheFlushAt;
    private static final Identifier PLAYER_ARROW =
            Identifier.fromNamespaceAndPath("minecraft", "textures/map/decorations/player.png");
    private static final int MINIMAP_RADIUS = 52;
    private static final Map<Long, BigTile> BIG_TILES = new HashMap<>();
    private static String bigTilesDimension = "";
    private static int nextBigMapId = 1;

    /** 整张大地图缓存：7×7 张原版瓦片拼成 896×896 的纹理，只在玩家跨瓦片或定时刷新。 */
    private static final int CACHE_SPAN_TILES = 7;
    private static final int CACHE_SIZE_PX = CACHE_SPAN_TILES * 128;
    private static final Identifier BIG_CACHE_ID =
            Identifier.fromNamespaceAndPath("xiaolizi_companion", "bigmap_cache");
    private static net.minecraft.client.renderer.texture.DynamicTexture bigCacheTexture;
    private static int bigCacheOriginX;
    private static int bigCacheOriginZ;
    private static String bigCacheDimension = "";

    private static final class BigTile {
        final int centerX;
        final int centerZ;
        final MapId id;
        MapItemSavedData data;
        long updatedAt;
        final int[] pixels = new int[128 * 128];
        boolean pixelsReady;
        boolean dirty;
        int dataHash;

        BigTile(int centerX, int centerZ, MapId id) {
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.id = id;
        }
    }

    private record TileKey(int x, int z) {
    }

    private static final class CacheTile {
        private final int[] colors = new int[CACHE_TILE_BLOCKS * CACHE_TILE_BLOCKS];
        private boolean dirty;
        private long lastVerifiedAt;
        private long lastPersistedAt;

        private CacheTile() {
            java.util.Arrays.fill(colors, UNKNOWN_TERRAIN);
        }
    }

    private XiaoliziMap() {
    }

    private static Path file() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("config").resolve("xiaolizi-map.json");
    }

    private static Path terrainCacheDirectory() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return mc.gameDirectory.toPath().resolve("config").resolve("xiaolizi-map-cache");
        String worldIdentity;
        if (mc.getCurrentServer() != null) {
            worldIdentity = "server:" + mc.getCurrentServer().ip;
        } else if (mc.getSingleplayerServer() != null) {
            worldIdentity = "singleplayer:" + mc.getSingleplayerServer().getWorldData().getLevelName();
        } else {
            worldIdentity = "session:" + mc.level.dimension() + ":" + mc.player.getUUID();
        }
        String scope = worldIdentity + "|" + mc.level.dimension();
        String hash;
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(scope.getBytes(StandardCharsets.UTF_8));
            hash = java.util.HexFormat.of().formatHex(digest, 0, 12);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
        Path directory = mc.gameDirectory.toPath().resolve("config")
                .resolve("xiaolizi-map-cache").resolve(hash);
        if (!directory.equals(terrainCacheDirectory)) {
            Path previousDirectory = terrainCacheDirectory;
            if (previousDirectory != null) {
                for (Map.Entry<TileKey, CacheTile> entry : TERRAIN_CACHE.entrySet()) {
                    if (!entry.getValue().dirty) continue;
                    try {
                        writeTile(previousDirectory, entry.getKey(), entry.getValue());
                    } catch (IOException e) {
                        LOG.warn("[xl-map] 切换世界时未能写入部分地形缓存: {}", e.getMessage());
                    }
                }
                try {
                    pruneDiskCache(previousDirectory);
                } catch (IOException e) {
                    LOG.warn("[xl-map] 切换世界时未能整理地形缓存: {}", e.getMessage());
                }
            }
            TERRAIN_CACHE.clear();
            terrainCacheDirectory = directory;
        }
        return directory;
    }

    private static CacheTile tileAt(int blockX, int blockZ) {
        int tileX = Math.floorDiv(blockX, CACHE_TILE_BLOCKS);
        int tileZ = Math.floorDiv(blockZ, CACHE_TILE_BLOCKS);
        TileKey key = new TileKey(tileX, tileZ);
        CacheTile tile = TERRAIN_CACHE.get(key);
        if (tile != null) return tile;

        tile = new CacheTile();
        Path path = terrainCacheDirectory.resolve(tileX + "_" + tileZ + ".png");
        if (Files.exists(path)) {
            try {
                BufferedImage image = ImageIO.read(path.toFile());
                if (image == null || image.getWidth() != CACHE_TILE_BLOCKS
                        || image.getHeight() != CACHE_TILE_BLOCKS) {
                    LOG.warn("[xl-map] 忽略格式或尺寸无效的地形缓存: {}", path.getFileName());
                } else {
                    image.getRGB(0, 0, CACHE_TILE_BLOCKS, CACHE_TILE_BLOCKS,
                            tile.colors, 0, CACHE_TILE_BLOCKS);
                    tile.lastPersistedAt = Files.getLastModifiedTime(path).toMillis();
                    tile.lastVerifiedAt = tile.lastPersistedAt;
                    for (int i = 0; i < tile.colors.length; i++) {
                        if ((tile.colors[i] >>> 24) == 0) tile.colors[i] = UNKNOWN_TERRAIN;
                    }
                }
            } catch (IOException e) {
                LOG.warn("[xl-map] 读取地形缓存失败: {}", path, e);
            }
        }
        TERRAIN_CACHE.put(key, tile);
        trimMemoryCache();
        return tile;
    }

    private static int cachedTerrain(int blockX, int blockZ) {
        CacheTile tile = tileAt(blockX, blockZ);
        int localX = Math.floorMod(blockX, CACHE_TILE_BLOCKS);
        int localZ = Math.floorMod(blockZ, CACHE_TILE_BLOCKS);
        return tile.colors[localZ * CACHE_TILE_BLOCKS + localX];
    }

    private static void rememberTerrain(int blockX, int blockZ, int color) {
        CacheTile tile = tileAt(blockX, blockZ);
        int localX = Math.floorMod(blockX, CACHE_TILE_BLOCKS);
        int localZ = Math.floorMod(blockZ, CACHE_TILE_BLOCKS);
        int index = localZ * CACHE_TILE_BLOCKS + localX;
        long now = System.currentTimeMillis();
        if (tile.colors[index] != color || now - tile.lastPersistedAt > CACHE_LIVE_REFRESH_MS) {
            tile.colors[index] = color;
            tile.dirty = true;
        }
        tile.lastVerifiedAt = now;
    }

    private static void trimMemoryCache() {
        while (TERRAIN_CACHE.size() > CACHE_MEMORY_TILES) {
            Map.Entry<TileKey, CacheTile> oldest = TERRAIN_CACHE.entrySet().iterator().next();
            if (oldest.getValue().dirty) {
                try {
                    writeTile(oldest.getKey(), oldest.getValue());
                } catch (IOException e) {
                    LOG.warn("[xl-map] 暂不能写入地形缓存，保留内存副本: {}", e.getMessage());
                    return;
                }
            }
            TERRAIN_CACHE.remove(oldest.getKey());
        }
    }

    public static void tickCache() {
        long now = System.currentTimeMillis();
        if (now - lastCacheFlushAt < CACHE_FLUSH_INTERVAL_MS) return;
        lastCacheFlushAt = now;
        int written = 0;
        try {
            for (Map.Entry<TileKey, CacheTile> entry : TERRAIN_CACHE.entrySet()) {
                if (!entry.getValue().dirty) continue;
                writeTile(entry.getKey(), entry.getValue());
                if (++written >= 4) break;
            }
            if (written > 0) pruneDiskCache();
        } catch (IOException e) {
            LOG.warn("[xl-map] 写入探索地形缓存失败: {}", e.getMessage());
        }
    }

    private static void writeTile(TileKey key, CacheTile tile) throws IOException {
        Path directory = terrainCacheDirectory;
        if (directory == null) directory = terrainCacheDirectory();
        writeTile(directory, key, tile);
    }

    private static void writeTile(Path directory, TileKey key, CacheTile tile) throws IOException {
        Files.createDirectories(directory);
        Path destination = directory.resolve(key.x() + "_" + key.z() + ".png");
        Path temporary = destination.resolveSibling(destination.getFileName() + ".tmp");
        BufferedImage image = new BufferedImage(CACHE_TILE_BLOCKS, CACHE_TILE_BLOCKS, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < tile.colors.length; i++) {
            image.setRGB(i % CACHE_TILE_BLOCKS, i / CACHE_TILE_BLOCKS,
                    tile.colors[i] == UNKNOWN_TERRAIN ? 0x00000000 : tile.colors[i]);
        }
        try {
            if (!ImageIO.write(image, "png", temporary.toFile())) {
                throw new IOException("PNG 编码器不可用");
            }
            try {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
            }
            tile.lastVerifiedAt = System.currentTimeMillis();
            tile.lastPersistedAt = tile.lastVerifiedAt;
            tile.dirty = false;
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static void pruneDiskCache() throws IOException {
        Path directory = terrainCacheDirectory;
        if (directory == null) return;
        pruneDiskCache(directory);
    }

    private static void pruneDiskCache(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) return;
        List<Path> files;
        try (var stream = Files.list(directory)) {
            files = stream.filter(path -> path.getFileName().toString().endsWith(".png"))
                    .sorted(Comparator.comparingLong(XiaoliziMap::lastModified))
                    .toList();
        }
        long totalBytes = 0;
        for (Path path : files) totalBytes += Files.size(path);
        int removeCount = Math.max(0, files.size() - CACHE_DISK_TILES);
        int index = 0;
        while (index < files.size() && (index < removeCount || totalBytes > CACHE_DISK_BYTES)) {
            Path oldest = files.get(index++);
            totalBytes -= Files.size(oldest);
            Files.deleteIfExists(oldest);
        }
    }

    private static long lastModified(Path path) {
        try {
            return Files.getLastModifiedTime(path).toMillis();
        } catch (IOException e) {
            return Long.MIN_VALUE;
        }
    }

    public static void load() throws IOException {
        if (loaded) return;
        Path path = file();
        if (Files.exists(path)) {
            if (Files.size(path) > MAX_DATA_BYTES) throw new IOException("小地图标注文件超过 1 MB 上限");
            JsonElement parsed;
            try {
                parsed = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8));
            } catch (com.google.gson.JsonParseException e) {
                throw new IOException("小地图标注文件 JSON 格式错误", e);
            }
            if (!parsed.isJsonObject()) throw new IOException("小地图标注文件根节点不是对象");
            JsonObject root = parsed.getAsJsonObject();
            readMarkers(root);
            readStrokes(root);
            nextMarkerId = Math.max(nextMarkerId, root.has("nextId") ? root.get("nextId").getAsInt() : 1);
        }
        loaded = true;
    }

    private static void readMarkers(JsonObject root) throws IOException {
        JsonElement markers = root.get("markers");
        if (markers == null) return;
        if (!markers.isJsonArray() || markers.getAsJsonArray().size() > MAX_MARKERS) {
            throw new IOException("小地图地点数量超出上限");
        }
        for (JsonElement element : markers.getAsJsonArray()) {
            if (!element.isJsonObject()) throw new IOException("小地图地点数据格式错误");
            JsonObject marker = element.getAsJsonObject();
            try {
                String name = marker.get("name").getAsString();
                String dimension = marker.get("dimension").getAsString();
                if (name.length() > 64 || dimension.length() > 128) {
                    throw new IOException("小地图地点名称或维度字段过长");
                }
                MARKERS.add(new Marker(
                        marker.get("id").getAsInt(),
                        name,
                        marker.get("x").getAsInt(),
                        marker.get("z").getAsInt(),
                        dimension,
                        marker.get("color").getAsInt()));
            } catch (RuntimeException e) {
                throw new IOException("小地图地点缺少有效字段", e);
            }
        }
    }

    private static void readStrokes(JsonObject root) throws IOException {
        JsonElement strokes = root.get("strokes");
        if (strokes == null) return;
        if (!strokes.isJsonArray() || strokes.getAsJsonArray().size() > MAX_STROKES) {
            throw new IOException("小地图画笔笔迹数量超出上限");
        }
        int points = 0;
        for (JsonElement element : strokes.getAsJsonArray()) {
            if (!element.isJsonObject()) throw new IOException("小地图笔迹数据格式错误");
            JsonObject stroke = element.getAsJsonObject();
            JsonElement color = stroke.get("color");
            JsonElement coords = stroke.get("points");
            if (color == null || !color.isJsonPrimitive() || !color.getAsJsonPrimitive().isNumber()
                    || coords == null || !coords.isJsonArray()) {
                throw new IOException("小地图笔迹缺少颜色或坐标");
            }
            List<Point> line = new ArrayList<>();
            for (JsonElement coordinate : coords.getAsJsonArray()) {
                if (!coordinate.isJsonArray() || coordinate.getAsJsonArray().size() != 2) {
                    throw new IOException("小地图笔迹坐标格式错误");
                }
                line.add(new Point(coordinate.getAsJsonArray().get(0).getAsInt(),
                        coordinate.getAsJsonArray().get(1).getAsInt()));
                if (++points > MAX_POINTS) throw new IOException("小地图笔迹点数超出上限");
            }
            STROKES.add(line);
            STROKE_COLORS.add(color.getAsInt());
            JsonElement dimension = stroke.get("dimension");
            STROKE_DIMENSIONS.add(dimension != null ? dimension.getAsString() : "");
        }
    }

    private static void save() throws IOException {
        JsonObject root = new JsonObject();
        root.addProperty("nextId", nextMarkerId);
        JsonArray markers = new JsonArray();
        for (Marker marker : MARKERS) {
            JsonObject item = new JsonObject();
            item.addProperty("id", marker.id());
            item.addProperty("name", marker.name());
            item.addProperty("x", marker.x());
            item.addProperty("z", marker.z());
            item.addProperty("dimension", marker.dimension());
            item.addProperty("color", marker.color());
            markers.add(item);
        }
        root.add("markers", markers);

        JsonArray strokes = new JsonArray();
        for (int i = 0; i < STROKES.size(); i++) {
            JsonObject item = new JsonObject();
            item.addProperty("color", STROKE_COLORS.get(i));
            item.addProperty("dimension", STROKE_DIMENSIONS.get(i));
            JsonArray points = new JsonArray();
            for (Point point : STROKES.get(i)) {
                JsonArray coordinate = new JsonArray();
                coordinate.add(point.x());
                coordinate.add(point.z());
                points.add(coordinate);
            }
            item.add("points", points);
            strokes.add(item);
        }
        root.add("strokes", strokes);

        Path path = file();
        Files.createDirectories(path.getParent());
        Path temporary = path.resolveSibling(path.getFileName() + ".tmp");
        try {
            Files.writeString(temporary, new com.google.gson.Gson().toJson(root), StandardCharsets.UTF_8);
            try {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    public static List<Marker> markers(String dimension) {
        return MARKERS.stream().filter(marker -> marker.dimension().equals(dimension)).toList();
    }

    public static int color() {
        return PALETTE[colorIndex];
    }

    public static String colorName() {
        return switch (colorIndex) {
            case 0 -> "红";
            case 1 -> "黄";
            case 2 -> "绿";
            case 3 -> "蓝";
            case 4 -> "紫";
            default -> "白";
        };
    }

    public static void cycleColor() {
        colorIndex = (colorIndex + 1) % PALETTE.length;
    }

    public static Marker addMarker(int x, int z, String name) throws IOException {
        if (MARKERS.size() >= MAX_MARKERS) throw new IOException("地点上限为 " + MAX_MARKERS);
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) throw new IOException("请先进世界");
        Marker marker = new Marker(nextMarkerId++, name, x, z, mc.level.dimension().toString(), color());
        MARKERS.add(marker);
        try {
            save();
        } catch (IOException e) {
            MARKERS.remove(marker);
            nextMarkerId--;
            throw e;
        }
        return marker;
    }

    public static Marker addCurrentMarker() throws IOException {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) throw new IOException("请先进世界再标记地点");
        return addMarker(mc.player.blockPosition().getX(), mc.player.blockPosition().getZ(),
                "地点 " + nextMarkerId);
    }

    public static void removeMarker(int id) throws IOException {
        int index = -1;
        for (int i = 0; i < MARKERS.size(); i++) {
            if (MARKERS.get(i).id() == id) {
                index = i;
                break;
            }
        }
        if (index < 0) return;
        Marker removed = MARKERS.remove(index);
        int previous = selectedMarkerId;
        if (selectedMarkerId == id) selectedMarkerId = -1;
        try {
            save();
        } catch (IOException e) {
            MARKERS.add(index, removed);
            selectedMarkerId = previous;
            throw e;
        }
    }

    public static int selectedMarkerId() {
        return selectedMarkerId;
    }

    public static void selectMarker(int id) {
        selectedMarkerId = id;
        for (Marker marker : MARKERS) {
            if (marker.id() == id) {
                navX = marker.x();
                navZ = marker.z();
                navDimension = marker.dimension();
                navName = marker.name();
                return;
            }
        }
    }

    public static Marker selectedMarker() {
        for (Marker marker : MARKERS) if (marker.id() == selectedMarkerId) return marker;
        return null;
    }

    public static void beginStroke(int x, int z) throws IOException {
        if (STROKES.size() >= MAX_STROKES) throw new IOException("画作笔迹上限为 " + MAX_STROKES);
        if (pointCount() >= MAX_POINTS) throw new IOException("画作点数上限为 " + MAX_POINTS);
        STROKES.add(new ArrayList<>());
        STROKE_COLORS.add(color());
        Minecraft mc = Minecraft.getInstance();
        STROKE_DIMENSIONS.add(mc.level == null ? "" : mc.level.dimension().toString());
        STROKES.get(STROKES.size() - 1).add(new Point(x, z));
    }

    public static boolean appendStrokePoint(int x, int z) {
        if (STROKES.isEmpty()) return false;
        List<Point> line = STROKES.get(STROKES.size() - 1);
        if (pointCount() >= MAX_POINTS) return false;
        if (!line.isEmpty()) {
            Point last = line.get(line.size() - 1);
            if (Math.abs(last.x() - x) + Math.abs(last.z() - z) < 2) return true;
        }
        line.add(new Point(x, z));
        return true;
    }

    public static void finishStroke() throws IOException {
        save();
    }

    public static void undoStroke() throws IOException {
        if (STROKES.isEmpty()) return;
        List<Point> removed = STROKES.remove(STROKES.size() - 1);
        int color = STROKE_COLORS.remove(STROKE_COLORS.size() - 1);
        String dimension = STROKE_DIMENSIONS.remove(STROKE_DIMENSIONS.size() - 1);
        try {
            save();
        } catch (IOException e) {
            STROKES.add(removed);
            STROKE_COLORS.add(color);
            STROKE_DIMENSIONS.add(dimension);
            throw e;
        }
    }

    public static void clearStrokes() throws IOException {
        List<List<Point>> oldStrokes = new ArrayList<>(STROKES);
        List<Integer> oldColors = new ArrayList<>(STROKE_COLORS);
        List<String> oldDimensions = new ArrayList<>(STROKE_DIMENSIONS);
        STROKES.clear();
        STROKE_COLORS.clear();
        STROKE_DIMENSIONS.clear();
        try {
            save();
        } catch (IOException e) {
            STROKES.addAll(oldStrokes);
            STROKE_COLORS.addAll(oldColors);
            STROKE_DIMENSIONS.addAll(oldDimensions);
            throw e;
        }
    }

    public static List<List<Point>> strokes() {
        return STROKES.stream().map(List::copyOf).toList();
    }

    public static List<Integer> strokeColors() {
        return List.copyOf(STROKE_COLORS);
    }

    public static int pointCount() {
        int count = 0;
        for (List<Point> line : STROKES) count += line.size();
        return count;
    }

    public static void invalidateTerrainCache() {
        fullPixels = new int[0];
        fullCloudPixels = new int[0];
    }

    public static String navigationLine(Minecraft mc) {
        if (navDimension.isEmpty() || mc.player == null || mc.level == null) return "";
        if (!navDimension.equals(mc.level.dimension().toString())) return "地图目标 " + navName + "，" + navDimension;
        double dx = navX - mc.player.getX();
        double dz = navZ - mc.player.getZ();
        return String.format("地图目标 %s，%s，%.0f 格", navName,
                WaypointManager.bearing(dx, dz), Math.hypot(dx, dz));
    }

    /** 当前地图导航目标；没有选中地点时返回 null。 */
    public static NavTarget navigationTarget() {
        if (navDimension.isEmpty()) return null;
        return new NavTarget(navName, navX, navZ, navDimension);
    }

    public static boolean teleportSelectedOrNavigate() {
        Minecraft mc = Minecraft.getInstance();
        Marker marker = selectedMarker();
        if (marker == null || mc.player == null || mc.level == null) return false;
        selectMarker(marker.id());
        var connection = mc.getConnection();
        if (connection == null || connection.getCommands() == null
                || connection.getCommands().getRoot().getChild("tp") == null) {
            mc.player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    "已开始导航至 " + marker.name() + "（当前服务器未提供传送命令）"));
            return false;
        }
        String command = marker.dimension().equals(mc.level.dimension().toString())
                ? String.format(java.util.Locale.ROOT, "tp @s %.2f %.2f %.2f",
                marker.x() + 0.5, mc.player.getY(), marker.z() + 0.5)
                : String.format(java.util.Locale.ROOT, "execute in %s run tp @s %.2f %.2f %.2f",
                marker.dimension(), marker.x() + 0.5, mc.player.getY(), marker.z() + 0.5);
        mc.player.connection.sendCommand(command);
        mc.player.sendSystemMessage(net.minecraft.network.chat.Component.literal("已请求传送至 " + marker.name()));
        return true;
    }

    public static int worldX(int pixelX, int canvasX, int size, int centerX, int radius) {
        return (int) Math.round(centerX + ((pixelX - canvasX) / (double) size - 0.5) * 2 * radius);
    }

    public static int worldZ(int pixelY, int canvasY, int size, int centerZ, int radius) {
        return (int) Math.round(centerZ + ((pixelY - canvasY) / (double) size - 0.5) * 2 * radius);
    }

    public static void renderMinimap(GuiGraphicsExtractor g, Minecraft mc) {
        if (mc.player == null || mc.level == null) return;
        int size = 112;
        int x = g.guiWidth() - size - 8;
        int y = 8;
        Paint.shadow(g, x, y, size, size, 8, 64);
        Paint.roundRect(g, x, y, size, size, 8, 0xD91B2427);

        long now = System.currentTimeMillis();
        refreshTiles(mc, MINIMAP_RADIUS, now);
        if (!drawBigCacheViewport(g, mc, x + 4, y + 4, size - 8, MINIMAP_RADIUS, true)) {
            drawTileViewport(g, mc, x + 4, y + 4, size - 8, MINIMAP_RADIUS);
        }
        drawVanillaPlayerArrow(g, x + size / 2, y + size / 2, mc, 1.0f);
        NavHud.renderMinimapRoute(g, mc, x + 4, y + 4, size - 8, MINIMAP_RADIUS);
        g.fill(x + 4, y + 4, x + size - 4, y + 5, 0x88000000);
        g.fill(x + 4, y + 4, x + 5, y + size - 4, 0x77000000);
        g.fill(x + 4, y + size - 5, x + size - 4, y + size - 4, 0x55000000);
        g.fill(x + size - 5, y + 4, x + size - 4, y + size - 4, 0x44000000);
        Paint.stroke(g, x, y, size, size, 8, 0xA6DDE8E2);
        g.text(mc.font, "M，地图", x + 6, y + size + 3, 0xDDF4F7F2, true);
    }

    /** 用若干张原版 128×128 地图拼成整张大地图；小地图和 M 大地图共用这一份数据。 */
    private static void refreshTiles(Minecraft mc, int radius, long now) {
        if (mc.player == null) return;
        refreshTilesAt(mc, mc.player.getX(), mc.player.getZ(), radius, now);
    }

    private static void refreshTilesAt(Minecraft mc, double viewCenterX, double viewCenterZ,
                                       int radius, long now) {
        if (mc.player == null || mc.level == null) return;
        String dimension = mc.level.dimension().toString();
        if (!dimension.equals(bigTilesDimension)) {
            BIG_TILES.clear();
            bigTilesDimension = dimension;
        }
        int centerX = (int) Math.floor(viewCenterX);
        int centerZ = (int) Math.floor(viewCenterZ);
        int minTileX = Math.floorDiv(centerX - radius, 128);
        int maxTileX = Math.floorDiv(centerX + radius, 128);
        int minTileZ = Math.floorDiv(centerZ - radius, 128);
        int maxTileZ = Math.floorDiv(centerZ + radius, 128);
        for (int tx = minTileX; tx <= maxTileX; tx++) {
            for (int tz = minTileZ; tz <= maxTileZ; tz++) {
                long key = ((long) tx << 32) ^ (tz & 0xFFFFFFFFL);
                BigTile tile = BIG_TILES.get(key);
                if (tile == null) {
                    int cx = tx * 128;
                    int cz = tz * 128;
                    tile = new BigTile(cx, cz, new MapId(0x7F5B0000 + nextBigMapId++));
                    BIG_TILES.put(key, tile);
                }
                if (tile.data != null && now - tile.updatedAt < 1000L) continue;
                MapItemSavedData data = MapItemSavedData.createFresh(tile.centerX + 0.5, tile.centerZ + 0.5,
                        (byte) 0, false, false, mc.level.dimension());
                net.minecraft.world.level.Level sampleLevel = mc.level;
                net.minecraft.world.entity.player.Player probe;
                net.minecraft.server.MinecraftServer server = null;
                net.minecraft.server.level.ServerLevel serverLevel = server == null ? null
                        : server.getLevel(mc.level.dimension());
                com.mojang.authlib.GameProfile profile = new com.mojang.authlib.GameProfile(
                        java.util.UUID.nameUUIDFromBytes(("map-" + key).getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                        "map-probe");
                if (serverLevel != null) {
                    probe = new net.minecraft.server.level.ServerPlayer(server, serverLevel, profile,
                            net.minecraft.server.level.ClientInformation.createDefault());
                    sampleLevel = serverLevel;
                } else {
                    probe = new net.minecraft.client.player.RemotePlayer(mc.level, profile);
                }
                probe.setId((int) (0x40000000L ^ (key & 0x3FFFFFFFL)));
                probe.setPos(tile.centerX + 0.5, mc.player.getY(), tile.centerZ + 0.5);
                probe.setYRot(mc.player.getYRot());
                ((MapItem) Items.FILLED_MAP).update(sampleLevel, probe, data);
                mc.level.overrideMapData(tile.id, data);
                int hash = java.util.Arrays.hashCode(data.colors);
                if (tile.data == null || hash != tile.dataHash || !tile.pixelsReady) {
                    tile.dataHash = hash;
                    tile.pixelsReady = false;
                    tile.dirty = true;
                }
                tile.data = data;
                tile.updatedAt = now;
            }
        }
        trimBigTiles(centerX, centerZ);
    }

    /** 只保留玩家附近的已加载地图，避免长距离探索时无限增长。 */
    private static void trimBigTiles(int centerX, int centerZ) {
        if (BIG_TILES.size() <= MAX_BIG_TILES) return;
        List<Long> keys = new ArrayList<>(BIG_TILES.keySet());
        keys.sort(Comparator.comparingLong((Long key) -> {
            BigTile tile = BIG_TILES.get(key);
            long dx = tile.centerX - centerX;
            long dz = tile.centerZ - centerZ;
            return dx * dx + dz * dz;
        }).reversed());
        int remove = keys.size() - MAX_BIG_TILES;
        for (int i = 0; i < remove; i++) BIG_TILES.remove(keys.get(i));
    }

    /**
     * 把玩家周围的 7×7 张 128 像素瓦片拼成一张 896×896 的整图纹理并缓存。
     * 小地图和 M 大地图都只从这张缓存纹理上按世界坐标截取，不再逐瓦片绘制。
     */
    private static void ensureBigCache(Minecraft mc) {
        if (mc.player == null || mc.level == null) return;
        int centerX = (int) Math.floor(mc.player.getX());
        int centerZ = (int) Math.floor(mc.player.getZ());
        int anchorX = Math.floorDiv(centerX, 128);
        int anchorZ = Math.floorDiv(centerZ, 128);
        int originX = (anchorX - CACHE_SPAN_TILES / 2) * 128 - 64;
        int originZ = (anchorZ - CACHE_SPAN_TILES / 2) * 128 - 64;
        String dimension = mc.level.dimension().toString();
        boolean moved = originX != bigCacheOriginX || originZ != bigCacheOriginZ;
        boolean stale = false;
        for (int tx = anchorX - CACHE_SPAN_TILES / 2; tx <= anchorX + CACHE_SPAN_TILES / 2 && !stale; tx++) {
            for (int tz = anchorZ - CACHE_SPAN_TILES / 2; tz <= anchorZ + CACHE_SPAN_TILES / 2; tz++) {
                long key = ((long) tx << 32) ^ (tz & 0xFFFFFFFFL);
                BigTile tile = BIG_TILES.get(key);
                if (tile != null && tile.dirty) {
                    stale = true;
                    break;
                }
            }
        }
        if (bigCacheTexture != null && !moved && !stale && dimension.equals(bigCacheDimension)) return;

        com.mojang.blaze3d.platform.NativeImage image =
                new com.mojang.blaze3d.platform.NativeImage(CACHE_SIZE_PX, CACHE_SIZE_PX, false);
        for (int tx = anchorX - CACHE_SPAN_TILES / 2; tx <= anchorX + CACHE_SPAN_TILES / 2; tx++) {
            for (int tz = anchorZ - CACHE_SPAN_TILES / 2; tz <= anchorZ + CACHE_SPAN_TILES / 2; tz++) {
                long key = ((long) tx << 32) ^ (tz & 0xFFFFFFFFL);
                BigTile tile = BIG_TILES.get(key);
                if (tile == null || tile.data == null) continue;
                ensureTilePixels(tile);
                int px = tx * 128 - 64 - originX;
                int pz = tz * 128 - 64 - originZ;
                for (int y = 0; y < 128; y++) {
                    int row = y * 128;
                    for (int x = 0; x < 128; x++) {
                        image.setPixel(px + x, pz + y, tile.pixels[row + x]);
                    }
                }
            }
        }
        if (bigCacheTexture == null) {
            bigCacheTexture =
                    new net.minecraft.client.renderer.texture.DynamicTexture(() -> "xiaolizi_bigmap_cache", image);
            mc.getTextureManager().register(BIG_CACHE_ID, bigCacheTexture);
        } else {
            bigCacheTexture.setPixels(image);
            bigCacheTexture.upload();
        }
        bigCacheOriginX = originX;
        bigCacheOriginZ = originZ;
        bigCacheDimension = dimension;
        for (int tx = anchorX - CACHE_SPAN_TILES / 2; tx <= anchorX + CACHE_SPAN_TILES / 2; tx++) {
            for (int tz = anchorZ - CACHE_SPAN_TILES / 2; tz <= anchorZ + CACHE_SPAN_TILES / 2; tz++) {
                long key = ((long) tx << 32) ^ (tz & 0xFFFFFFFFL);
                BigTile tile = BIG_TILES.get(key);
                if (tile != null) tile.dirty = false;
            }
        }
    }

    /** 每张 128×128 地图只解码一次，之后整图缓存直接查表。 */
    private static void ensureTilePixels(BigTile tile) {
        if (tile.pixelsReady && !tile.dirty) return;
        for (int y = 0; y < 128; y++) {
            int sy = Math.max(1, Math.min(y, 126));
            for (int x = 0; x < 128; x++) {
                int sx = Math.max(1, Math.min(x, 126));
                byte color = tile.data.colors[sx + sy * 128];
                tile.pixels[x + y * 128] = MapColor.getColorFromPackedId(color & 0xFF);
            }
        }
        tile.pixelsReady = true;
    }

    /** 从缓存整图上截一块世界视口；超出整图范围时返回 false，交给逐瓦片兜底。 */
    private static boolean drawBigCacheViewport(GuiGraphicsExtractor g, Minecraft mc,
                                                int x, int y, int size, int radius, boolean fillBackground) {
        if (radius > 384) return false;
        ensureBigCache(mc);
        if (bigCacheTexture == null || mc.player == null) return false;
        double viewLeft = mc.player.getX() - radius;
        double viewTop = mc.player.getZ() - radius;
        float u0 = (float) ((viewLeft - bigCacheOriginX) / CACHE_SIZE_PX);
        float v0 = (float) ((viewTop - bigCacheOriginZ) / CACHE_SIZE_PX);
        float u1 = (float) ((viewLeft + radius * 2.0 - bigCacheOriginX) / CACHE_SIZE_PX);
        float v1 = (float) ((viewTop + radius * 2.0 - bigCacheOriginZ) / CACHE_SIZE_PX);
        if (u0 < 0.0f || v0 < 0.0f || u1 > 1.0f || v1 > 1.0f) return false;
        if (fillBackground) g.fill(x, y, x + size, y + size, 0xFF0B1114);
        g.blit(BIG_CACHE_ID, x, y, x + size, y + size, u0, u1, v0, v1);
        return true;
    }

    /** 从多张原版地图拼出的大图里，截取玩家周围半径 radius 的一块。 */
    private static void drawTileViewport(GuiGraphicsExtractor g, Minecraft mc, int x, int y, int size, int radius) {
        if (mc.player == null) return;
        drawTileViewportAt(g, mc, x, y, size, radius, mc.player.getX(), mc.player.getZ(), true);
    }

    private static void drawTileViewportAt(GuiGraphicsExtractor g, Minecraft mc, int x, int y, int size,
                                           int radius, double centerX, double centerZ, boolean fillBackground) {
        if (fillBackground) g.fill(x, y, x + size, y + size, 0xFF0B1114);
        if (mc.player == null) return;
        double viewLeft = centerX - radius;
        double viewTop = centerZ - radius;
        double viewSize = radius * 2.0;
        int minTileX = Math.floorDiv((int) Math.floor(viewLeft), 128);
        int maxTileX = Math.floorDiv((int) Math.ceil(viewLeft + viewSize), 128);
        int minTileZ = Math.floorDiv((int) Math.floor(viewTop), 128);
        int maxTileZ = Math.floorDiv((int) Math.ceil(viewTop + viewSize), 128);
        for (int tx = minTileX; tx <= maxTileX; tx++) {
            for (int tz = minTileZ; tz <= maxTileZ; tz++) {
                long key = ((long) tx << 32) ^ (tz & 0xFFFFFFFFL);
                BigTile tile = BIG_TILES.get(key);
                if (tile == null || tile.data == null) continue;
                double tileLeft = tile.centerX - 64.0;
                double tileTop = tile.centerZ - 64.0;
                int sx0 = (int) Math.max(0, Math.floor(viewLeft - tileLeft));
                int sy0 = (int) Math.max(0, Math.floor(viewTop - tileTop));
                int sx1 = (int) Math.min(128, Math.ceil(viewLeft + viewSize - tileLeft));
                int sy1 = (int) Math.min(128, Math.ceil(viewTop + viewSize - tileTop));
                if (sx1 <= sx0 || sy1 <= sy0) continue;
                Identifier texture = mc.getMapTextureManager().prepareMapTexture(tile.id, tile.data);
                if (texture == null) continue;
                int dx0 = x + (int) Math.round((tileLeft + sx0 - viewLeft) / viewSize * size);
                int dy0 = y + (int) Math.round((tileTop + sy0 - viewTop) / viewSize * size);
                int dx1 = x + (int) Math.round((tileLeft + sx1 - viewLeft) / viewSize * size);
                int dy1 = y + (int) Math.round((tileTop + sy1 - viewTop) / viewSize * size);
                if (dx1 < x + size) dx1++;
                if (dy1 < y + size) dy1++;
                g.blit(texture, dx0, dy0, dx1, dy1,
                        (sx0 + 0.5f) / 128.0f, (sx1 - 0.5f) / 128.0f,
                        (sy0 + 0.5f) / 128.0f, (sy1 - 0.5f) / 128.0f);
            }
        }
    }

    /** 原版地图玩家箭头：8×8 的 player.png，按朝向旋转，固定在面板中心。 */
    private static void drawVanillaPlayerArrow(GuiGraphicsExtractor g, int cx, int cy, Minecraft mc, float scale) {
        if (mc.player == null) return;
        float angle = (float) Math.toRadians(mc.player.getYRot()) + (float) Math.PI;
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(cx, cy);
        pose.rotate(angle);
        pose.scale(scale, scale);
        pose.translate(-4f, -4f);
        g.blit(PLAYER_ARROW, 0, 0, 8, 8, 0.0f, 1.0f, 0.0f, 1.0f);
        pose.popMatrix();
    }

    public static void renderMap(GuiGraphicsExtractor g, Minecraft mc, int canvasX, int canvasY, int size, int radius) {
        if (mc.player == null) return;
        renderMapAt(g, mc, canvasX, canvasY, size, radius, mc.player.getX(), mc.player.getZ());
    }

    public static void renderMapAt(GuiGraphicsExtractor g, Minecraft mc, int canvasX, int canvasY, int size,
                                   int radius, double centerX, double centerZ) {
        renderMapAt(g, mc, canvasX, canvasY, size, radius, centerX, centerZ, true);
    }

    public static void renderMapAt(GuiGraphicsExtractor g, Minecraft mc, int canvasX, int canvasY, int size,
                                   int radius, double centerX, double centerZ, boolean fillBackground) {
        if (mc.player == null || mc.level == null) return;
        int centerBlockX = (int) Math.round(centerX);
        int centerBlockZ = (int) Math.round(centerZ);
        refreshTilesAt(mc, centerX, centerZ, radius, System.currentTimeMillis());
        boolean atPlayer = Math.abs(centerX - mc.player.getX()) < 1.0
                && Math.abs(centerZ - mc.player.getZ()) < 1.0;
        if (!atPlayer || !drawBigCacheViewport(g, mc, canvasX, canvasY, size, radius, fillBackground)) {
            drawTileViewportAt(g, mc, canvasX, canvasY, size, radius, centerX, centerZ, fillBackground);
        }
        double arrowX = canvasX + (mc.player.getX() - (centerX - radius)) / (radius * 2.0) * size;
        double arrowY = canvasY + (mc.player.getZ() - (centerZ - radius)) / (radius * 2.0) * size;
        if (arrowX >= canvasX && arrowX <= canvasX + size && arrowY >= canvasY && arrowY <= canvasY + size) {
            drawVanillaPlayerArrow(g, (int) Math.round(arrowX), (int) Math.round(arrowY), mc,
                    (float) (size / (radius * 2.0)));
        }
        String dimension = mc.level.dimension().toString();
        drawStrokes(g, canvasX, canvasY, size, centerBlockX, centerBlockZ, radius, dimension);
        drawMarkers(g, canvasX, canvasY, size, centerBlockX, centerBlockZ, radius, dimension);
    }

    /** 预测图层铺底时只画箭头、笔迹和地点，不再反复刷新/绘制原版瓦片。 */
    public static void renderOverlayOnly(GuiGraphicsExtractor g, Minecraft mc, int canvasX, int canvasY,
                                         int size, int radius, double centerX, double centerZ) {
        if (mc.player == null || mc.level == null) return;
        int centerBlockX = (int) Math.round(centerX);
        int centerBlockZ = (int) Math.round(centerZ);
        double arrowX = canvasX + (mc.player.getX() - (centerX - radius)) / (radius * 2.0) * size;
        double arrowY = canvasY + (mc.player.getZ() - (centerZ - radius)) / (radius * 2.0) * size;
        if (arrowX >= canvasX && arrowX <= canvasX + size && arrowY >= canvasY && arrowY <= canvasY + size) {
            drawVanillaPlayerArrow(g, (int) Math.round(arrowX), (int) Math.round(arrowY), mc,
                    (float) (size / (radius * 2.0)));
        }
        String dimension = mc.level.dimension().toString();
        drawStrokes(g, canvasX, canvasY, size, centerBlockX, centerBlockZ, radius, dimension);
        drawMarkers(g, canvasX, canvasY, size, centerBlockX, centerBlockZ, radius, dimension);
    }

    private static boolean needsUpdate(int[] pixels, int oldX, int oldZ, String oldDimension,
                                       int x, int z, String dimension, long updated, long interval) {
        return pixels.length == 0 || !dimension.equals(oldDimension)
                || Math.abs(x - oldX) >= 3 || Math.abs(z - oldZ) >= 3
                || System.currentTimeMillis() - updated >= interval;
    }

    private static int[] sample(ClientLevel level, int centerX, int centerZ, int radius, int cells) {
        terrainCacheDirectory();
        int[] pixels = new int[cells * cells];
        int[] heights = new int[cells * cells];
        MapColor[] mapColors = new MapColor[cells * cells];
        boolean[] loaded = new boolean[cells * cells];
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int minY = level.getMinY();
        int cellStep = Math.max(1, (int) Math.round(2.0 * radius / cells));
        int sampleStep = Math.min(cellStep, 2);

        for (int py = 0; py < cells; py++) {
            int z = (int) Math.round(centerZ + ((py + 0.5) / cells - 0.5) * 2 * radius);
            for (int px = 0; px < cells; px++) {
                int x = (int) Math.round(centerX + ((px + 0.5) / cells - 0.5) * 2 * radius);
                int index = py * cells + px;
                int cached = cachedTerrain(x, z);
                pos.set(x, minY, z);
                if (!level.hasChunkAt(pos)) {
                    pixels[index] = cached;
                    continue;
                }

                // 客户端没有服务端的 WORLD_SURFACE 高度图，用同一套 MapColor 取最高的非树叶方块
                MapColor[] sampledColors = new MapColor[4];
                int sampledCount = 0;
                int heightSum = 0;
                int heightCount = 0;
                for (int oz = 0; oz < sampleStep; oz++) {
                    for (int ox = 0; ox < sampleStep; ox++) {
                        int sx = x + ox - sampleStep / 2;
                        int sz = z + oz - sampleStep / 2;
                        pos.set(sx, minY, sz);
                        if (!level.hasChunkAt(pos)) continue;
                        BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos);
                        BlockState state = level.getBlockState(top);
                        sampledColors[sampledCount++] = state.getMapColor(level, top);
                        heightSum += top.getY();
                        heightCount++;
                    }
                }
                if (heightCount == 0) {
                    pixels[index] = cached;
                    continue;
                }
                MapColor bestColor = sampledColors[0];
                int bestCount = 0;
                for (int i = 0; i < sampledCount; i++) {
                    int occurrences = 0;
                    for (int j = 0; j < sampledCount; j++) {
                        if (sampledColors[j] == sampledColors[i]) occurrences++;
                    }
                    if (occurrences > bestCount) {
                        bestCount = occurrences;
                        bestColor = sampledColors[i];
                    }
                }
                heights[index] = heightSum / heightCount;
                mapColors[index] = bestColor;
                loaded[index] = true;
            }
        }
        for (int py = 0; py < cells; py++) {
            int z = (int) Math.round(centerZ + ((py + 0.5) / cells - 0.5) * 2 * radius);
            for (int px = 0; px < cells; px++) {
                int index = py * cells + px;
                if (!loaded[index]) continue;
                int x = (int) Math.round(centerX + ((px + 0.5) / cells - 0.5) * 2 * radius);
                MapColor mapColor = mapColors[index];
                Brightness brightness = Brightness.NORMAL;
                if (mapColor == MapColor.WATER) {
                    brightness = Brightness.NORMAL;
                } else {
                    // 原版地图用像素周围的高度差决定 HIGH / NORMAL / LOW
                    int heightSum = 0;
                    int heightCount = 0;
                    for (int oz = -1; oz <= 1; oz++) {
                        int nz = py + oz;
                        if (nz < 0 || nz >= cells) continue;
                        for (int ox = -1; ox <= 1; ox++) {
                            int nx = px + ox;
                            if (nx < 0 || nx >= cells) continue;
                            int neighbor = nz * cells + nx;
                            if (!loaded[neighbor]) continue;
                            heightSum += heights[neighbor];
                            heightCount++;
                        }
                    }
                    double averageHeight = heightCount == 0 ? heights[index] : heightSum / (double) heightCount;
                    double delta = (heights[index] - averageHeight) * 4.0 / cellStep;
                    if (delta > 0.6) brightness = Brightness.HIGH;
                    else if (delta < -0.6) brightness = Brightness.LOW;
                }
                int color = mapColor == MapColor.NONE
                        ? 0xFF384044 : mapColor.calculateARGBColor(brightness);
                pixels[index] = color;
                if (radius <= 512) rememberTerrain(x, z, color);
            }
        }
        return pixels;
    }

    private static int[] createCloudLayer(int[] terrain, int cells, int centerX, int centerZ, int radius) {
        int[] cloud = new int[terrain.length];
        double drift = System.currentTimeMillis() * 0.000018;
        for (int py = 0; py < cells; py++) {
            double worldZ = centerZ + ((py + 0.5) / cells - 0.5) * 2 * radius;
            for (int px = 0; px < cells; px++) {
                int index = py * cells + px;
                if (terrain[index] != UNKNOWN_TERRAIN) continue;
                double worldX = centerX + ((px + 0.5) / cells - 0.5) * 2 * radius;
                double x = worldX * 0.012 + drift;
                double z = worldZ * 0.012 - drift * 0.63;
                double broad = valueNoise(x, z);
                double detail = valueNoise(x * 2.15 + 17.4, z * 2.15 - 8.2);
                double wisps = valueNoise(x * 4.1 - 4.7, z * 4.1 + 12.6);
                double density = broad * 0.57 + detail * 0.29 + wisps * 0.14;
                double coverage = smoothstep(0.28, 0.68, density);
                double shade = Math.max(0, Math.min(1, (density - 0.30) * 1.7));
                int rgb = Paint.mix(0x84959D, 0xF7FAF6, (float) shade);
                int alpha = 150 + (int) Math.round(92 * coverage);
                cloud[index] = Paint.withAlpha(rgb, alpha);
            }
        }
        return cloud;
    }

    private static double valueNoise(double x, double z) {
        int ix = (int) Math.floor(x);
        int iz = (int) Math.floor(z);
        double fx = smoothstep(0, 1, x - ix);
        double fz = smoothstep(0, 1, z - iz);
        double a = noiseValue(ix, iz);
        double b = noiseValue(ix + 1, iz);
        double c = noiseValue(ix, iz + 1);
        double d = noiseValue(ix + 1, iz + 1);
        return (a + (b - a) * fx) * (1 - fz) + (c + (d - c) * fx) * fz;
    }

    private static double noiseValue(int x, int z) {
        long value = x * 0x9E3779B97F4A7C15L + z * 0xC2B2AE3D27D4EB4FL;
        value = (value ^ (value >>> 30)) * 0xBF58476D1CE4E5B9L;
        value = (value ^ (value >>> 27)) * 0x94D049BB133111EBL;
        value ^= value >>> 31;
        return (value >>> 11) * 0x1.0p-53;
    }

    private static double smoothstep(double edge0, double edge1, double value) {
        double t = Math.max(0, Math.min(1, (value - edge0) / (edge1 - edge0)));
        return t * t * (3 - 2 * t);
    }

    private static void drawCloudCover(GuiGraphicsExtractor g, int[] terrain, int[] cloud,
                                       int cells, int x, int y, int size) {
        if (cloud.length != terrain.length) return;
        for (int row = 0; row < cells; row++) {
            int y0 = y + row * size / cells;
            int y1 = y + (row + 1) * size / cells;
            int column = 0;
            while (column < cells) {
                int index = row * cells + column;
                int color = terrain[index] == UNKNOWN_TERRAIN ? cloud[index] : 0;
                int end = column + 1;
                while (end < cells) {
                    int next = row * cells + end;
                    int nextColor = terrain[next] == UNKNOWN_TERRAIN ? cloud[next] : 0;
                    if (nextColor != color) break;
                    end++;
                }
                if ((color >>> 24) != 0) {
                    int x0 = x + column * size / cells;
                    int x1 = x + end * size / cells;
                    g.fill(x0, y0, Math.max(x0 + 1, x1), Math.max(y0 + 1, y1), color);
                }
                column = end;
            }
        }
    }

    private static int adjust(int color, int delta) {
        int r = Math.max(0, Math.min(255, ((color >>> 16) & 255) + delta));
        int green = Math.max(0, Math.min(255, ((color >>> 8) & 255) + delta));
        int blue = Math.max(0, Math.min(255, (color & 255) + delta));
        return 0xFF000000 | r << 16 | green << 8 | blue;
    }

    private static void drawPixels(GuiGraphicsExtractor g, int[] pixels, int cells, int x, int y, int size) {
        for (int row = 0; row < cells; row++) {
            int y0 = y + row * size / cells;
            int y1 = y + (row + 1) * size / cells;
            int start = 0;
            while (start < cells) {
                int color = pixels[row * cells + start];
                int end = start + 1;
                while (end < cells && pixels[row * cells + end] == color) end++;
                int x0 = x + start * size / cells;
                int x1 = x + end * size / cells;
                g.fill(x0, y0, Math.max(x0 + 1, x1), Math.max(y0 + 1, y1), color);
                start = end;
            }
        }
    }

    private static void drawStrokes(GuiGraphicsExtractor g, int x, int y, int size,
                                    int centerX, int centerZ, int radius, String dimension) {
        List<List<Point>> strokes = strokes();
        List<Integer> colors = strokeColors();
        for (int i = 0; i < strokes.size(); i++) {
            String strokeDimension = STROKE_DIMENSIONS.get(i);
            if (!strokeDimension.isEmpty() && !strokeDimension.equals(dimension)) continue;
            List<Point> line = strokes.get(i);
            int color = colors.get(i) | 0xFF000000;
            Point previous = null;
            for (Point point : line) {
                if (previous != null) {
                    int x1 = screenX(point.x(), x, size, centerX, radius);
                    int y1 = screenY(point.z(), y, size, centerZ, radius);
                    int x0 = screenX(previous.x(), x, size, centerX, radius);
                    int y0 = screenY(previous.z(), y, size, centerZ, radius);
                    drawClippedLine(g, x0, y0, x1, y1, x, y, x + size - 1, y + size - 1, color);
                }
                previous = point;
            }
        }
    }

    private static void drawPlayerArrow(GuiGraphicsExtractor g, int cx, int cy, double rawDx, double rawDz) {
        // 原版定位地图的玩家箭头：北向上，箭头随视线方向旋转
        double length = Math.hypot(rawDx, rawDz);
        double dx = length < 1.0e-4 ? 0.0 : rawDx / length;
        double dz = length < 1.0e-4 ? 1.0 : rawDz / length;
        int tipX = cx + (int) Math.round(dx * 9);
        int tipY = cy + (int) Math.round(dz * 9);
        int backX = cx - (int) Math.round(dx * 5);
        int backY = cy - (int) Math.round(dz * 5);
        int leftX = backX + (int) Math.round(-dz * 4);
        int leftY = backY + (int) Math.round(dx * 4);
        int rightX = backX + (int) Math.round(dz * 4);
        int rightY = backY + (int) Math.round(-dx * 4);

        drawLine(g, tipX + 1, tipY + 1, leftX + 1, leftY + 1, 0x99000000);
        drawLine(g, tipX + 1, tipY + 1, rightX + 1, rightY + 1, 0x99000000);
        drawLine(g, leftX + 1, leftY + 1, rightX + 1, rightY + 1, 0x99000000);
        drawLine(g, tipX, tipY, leftX, leftY, 0xFFFFFFFF);
        drawLine(g, tipX, tipY, rightX, rightY, 0xFFFFFFFF);
        drawLine(g, leftX, leftY, rightX, rightY, 0xFFFFFFFF);
    }

    private static void drawMarkers(GuiGraphicsExtractor g, int x, int y, int size,
                                    int centerX, int centerZ, int radius, String dimension) {
        for (Marker marker : markers(dimension)) {
            int px = screenX(marker.x(), x, size, centerX, radius);
            int py = screenY(marker.z(), y, size, centerZ, radius);
            if (px < x || px >= x + size || py < y || py >= y + size) continue;
            int color = marker.color() | 0xFF000000;
            Paint.roundRect(g, px - 3, py - 3, 7, 7, 3, color);
            Paint.stroke(g, px - 4, py - 4, 9, 9, 4, 0xEFFFFFFF);
        }
    }

    private static void drawLine(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int color) {
        int steps = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
        if (steps <= 0) {
            g.fill(x0 - 1, y0 - 1, x0 + 2, y0 + 2, color);
            return;
        }
        for (int i = 0; i <= steps; i++) {
            int x = x0 + (x1 - x0) * i / steps;
            int y = y0 + (y1 - y0) * i / steps;
            g.fill(x - 1, y - 1, x + 2, y + 2, color);
        }
    }

    private static void drawClippedLine(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1,
                                        int minX, int minY, int maxX, int maxY, int color) {
        double dx = x1 - x0;
        double dy = y1 - y0;
        double[] interval = {0, 1};
        if (!clip(-dx, x0 - minX, interval) || !clip(dx, maxX - x0, interval)
                || !clip(-dy, y0 - minY, interval) || !clip(dy, maxY - y0, interval)) return;
        int clippedX0 = (int) Math.round(x0 + interval[0] * dx);
        int clippedY0 = (int) Math.round(y0 + interval[0] * dy);
        int clippedX1 = (int) Math.round(x0 + interval[1] * dx);
        int clippedY1 = (int) Math.round(y0 + interval[1] * dy);
        drawLine(g, clippedX0, clippedY0, clippedX1, clippedY1, color);
    }

    private static boolean clip(double p, double q, double[] interval) {
        if (p == 0) return q >= 0;
        double ratio = q / p;
        if (p < 0) {
            if (ratio > interval[1]) return false;
            interval[0] = Math.max(interval[0], ratio);
        } else {
            if (ratio < interval[0]) return false;
            interval[1] = Math.min(interval[1], ratio);
        }
        return true;
    }

    private static int screenX(int worldX, int canvasX, int size, int centerX, int radius) {
        return canvasX + (int) Math.round((worldX - centerX) / (2.0 * radius) * size + size / 2.0);
    }

    private static int screenY(int worldZ, int canvasY, int size, int centerZ, int radius) {
        return canvasY + (int) Math.round((worldZ - centerZ) / (2.0 * radius) * size + size / 2.0);
    }

    public static int nearestMarkerId(int worldX, int worldZ, String dimension, int radius) {
        int nearest = -1;
        double distance = Double.MAX_VALUE;
        for (Marker marker : markers(dimension)) {
            double current = Math.hypot(marker.x() - worldX, marker.z() - worldZ);
            if (current < distance) {
                distance = current;
                nearest = marker.id();
            }
        }
        return distance <= Math.max(4, radius / 24) ? nearest : -1;
    }

    public static Path exportPng(int centerX, int centerZ, int radius) throws IOException {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) throw new IOException("请先进世界再导出地图");
        int size = 512;
        // 大地图缓存最多 256 张瓦片，导出半径压在 1024 以内，保证整块区域都被烤成原版地图。
        radius = Math.min(radius, 1024);
        // 导出的是原版地图本身：先把这块区域按 MapItem 的规则烤成 128×128 瓦片，
        // 再按世界坐标 1:1 取像素，颜色和游戏里那张地图完全一致，不再自己重绘地形。
        refreshTilesAt(mc, centerX + 0.5, centerZ + 0.5, Math.max(1, radius), System.currentTimeMillis());
        int[] pixels = new int[size * size];
        double left = centerX - radius;
        double top = centerZ - radius;
        double step = (2.0 * radius) / size;
        for (int y = 0; y < size; y++) {
            int wz = (int) Math.floor(top + (y + 0.5) * step);
            int tz = Math.floorDiv(wz, 128);
            for (int x = 0; x < size; x++) {
                int wx = (int) Math.floor(left + (x + 0.5) * step);
                int tx = Math.floorDiv(wx, 128);
                long key = ((long) tx << 32) ^ (tz & 0xFFFFFFFFL);
                BigTile tile = BIG_TILES.get(key);
                int argb = 0xFF20282B;
                if (tile != null && tile.data != null) {
                    ensureTilePixels(tile);
                    int px = wx - (tx * 128 - 64);
                    int pz = wz - (tz * 128 - 64);
                    if (px >= 0 && px < 128 && pz >= 0 && pz < 128) {
                        argb = tile.pixels[px + pz * 128];
                    }
                }
                pixels[x + y * size] = argb;
            }
        }
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, size, size, pixels, 0, size);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setStroke(new BasicStroke(3, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            String dimension = mc.level.dimension().toString();
            for (int i = 0; i < STROKES.size(); i++) {
                String strokeDimension = STROKE_DIMENSIONS.get(i);
                if (!strokeDimension.isEmpty() && !strokeDimension.equals(dimension)) continue;
                List<Point> line = STROKES.get(i);
                if (line.size() < 2) continue;
                graphics.setColor(new Color(STROKE_COLORS.get(i) | 0xFF000000, true));
                for (int j = 1; j < line.size(); j++) {
                    Point a = line.get(j - 1);
                    Point b = line.get(j);
                    graphics.drawLine(screenX(a.x(), 0, size, centerX, radius),
                            screenY(a.z(), 0, size, centerZ, radius),
                            screenX(b.x(), 0, size, centerX, radius),
                            screenY(b.z(), 0, size, centerZ, radius));
                }
            }
            for (Marker marker : markers(dimension)) {
                int x = screenX(marker.x(), 0, size, centerX, radius);
                int y = screenY(marker.z(), 0, size, centerZ, radius);
                graphics.setColor(new Color(marker.color() | 0xFF000000, true));
                graphics.fillOval(x - 5, y - 5, 10, 10);
                graphics.setColor(Color.WHITE);
                graphics.drawString(marker.name(), x + 7, y - 4);
            }
        } finally {
            graphics.dispose();
        }
        Path outputDirectory = mc.gameDirectory.toPath().resolve("map-exports");
        Files.createDirectories(outputDirectory);
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path output = outputDirectory.resolve("xiaolizi-map-" + timestamp + ".png");
        if (!ImageIO.write(image, "png", output.toFile())) throw new IOException("PNG 图片写入器不可用");
        return output;
    }

    private static int composite(int foreground, int background) {
        int alpha = foreground >>> 24;
        int inverse = 255 - alpha;
        int red = (((foreground >>> 16) & 255) * alpha + ((background >>> 16) & 255) * inverse) / 255;
        int green = (((foreground >>> 8) & 255) * alpha + ((background >>> 8) & 255) * inverse) / 255;
        int blue = ((foreground & 255) * alpha + (background & 255) * inverse) / 255;
        return 0xFF000000 | red << 16 | green << 8 | blue;
    }
}
