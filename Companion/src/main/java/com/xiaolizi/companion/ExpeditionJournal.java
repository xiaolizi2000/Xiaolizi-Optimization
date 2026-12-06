package com.xiaolizi.companion;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Persistent local expedition journal with death recovery, discoveries and cave breadcrumbs. */
public final class ExpeditionJournal {

    public record Entry(long id, String type, String label, String dimension,
                        double x, double y, double z, long time) {
    }

    private static final int MAX_ENTRIES = 200;
    private static final double BREADCRUMB_DISTANCE = 24.0;
    private static final String[] PREP_LABELS = {
            "食物与补给", "火把 / 照明", "方块与梯子", "盾牌 / 防护", "水桶 / 应急逃生", "床 / 重生点"
    };
    private static final List<Entry> ENTRIES = new ArrayList<>();
    private static final Map<String, Boolean> CHECKLIST = new LinkedHashMap<>();
    private static boolean loaded;
    private static boolean failed;
    private static String status = "准备远征";
    private static String lastDimension;
    private static boolean wasDead;
    private static boolean recordingRoute;
    private static long routeStartId = -1;
    private static long activeTargetId = -1;
    private static double lastTrailX;
    private static double lastTrailY;
    private static double lastTrailZ;
    private static long nextId = 1;

    private ExpeditionJournal() {
    }

    private static Path file() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("config").resolve("xiaolizi-expedition.json");
    }

    public static void load() throws IOException {
        if (failed) throw new IOException(status);
        if (loaded) {
            return;
        }
        for (String label : PREP_LABELS) CHECKLIST.putIfAbsent(label, false);
        Path path = file();
        if (Files.exists(path)) {
            JsonElement parsed;
            try {
                parsed = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw fail("无法读取远征档案：" + e.getMessage(), e);
            } catch (com.google.gson.JsonParseException e) {
                throw fail("远征档案 JSON 格式错误：" + e.getMessage(), e);
            }
            if (!parsed.isJsonObject()) throw fail("远征档案根节点不是对象", null);
            JsonObject root = parsed.getAsJsonObject();
            JsonElement entries = root.get("entries");
            if (entries == null || !entries.isJsonArray()) throw fail("远征档案缺少 entries 数组", null);
            List<Entry> parsedEntries = new ArrayList<>();
            for (JsonElement element : entries.getAsJsonArray()) {
                if (!element.isJsonObject()) throw fail("远征事件格式错误", null);
                JsonObject item = element.getAsJsonObject();
                try {
                    parsedEntries.add(new Entry(requiredLong(item, "id"), requiredString(item, "type"),
                            requiredString(item, "label"), requiredString(item, "dimension"),
                            requiredNumber(item, "x"), requiredNumber(item, "y"), requiredNumber(item, "z"),
                            requiredLong(item, "time")));
                } catch (IllegalStateException | NumberFormatException e) {
                    throw fail("远征事件字段格式错误", e);
                }
            }
            ENTRIES.clear();
            int first = Math.max(0, parsedEntries.size() - MAX_ENTRIES);
            ENTRIES.addAll(parsedEntries.subList(first, parsedEntries.size()));
            if (root.has("checklist") && root.get("checklist").isJsonObject()) {
                JsonObject checklist = root.getAsJsonObject("checklist");
                for (String label : PREP_LABELS) {
                    JsonElement value = checklist.get(label);
                    CHECKLIST.put(label, value != null && value.isJsonPrimitive()
                            && value.getAsJsonPrimitive().isBoolean() && value.getAsBoolean());
                }
            }
            for (Entry entry : ENTRIES) nextId = Math.max(nextId, entry.id() + 1);
        } else {
            for (String label : PREP_LABELS) CHECKLIST.put(label, false);
        }
        loaded = true;
        failed = false;
        status = "远征档案已载入，" + ENTRIES.size() + " 条记录";
    }

    private static IOException fail(String message, Exception cause) {
        failed = true;
        status = message;
        return cause == null ? new IOException(message) : new IOException(message, cause);
    }

    private static String requiredString(JsonObject object, String key) {
        JsonElement value = object.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            throw new IllegalStateException(key);
        }
        return value.getAsString();
    }

    private static double requiredNumber(JsonObject object, String key) {
        JsonElement value = object.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new IllegalStateException(key);
        }
        return value.getAsDouble();
    }

    private static long requiredLong(JsonObject object, String key) {
        return (long) requiredNumber(object, key);
    }

    private static void save() throws IOException {
        JsonObject root = new JsonObject();
        JsonArray entries = new JsonArray();
        for (Entry entry : ENTRIES) {
            JsonObject item = new JsonObject();
            item.addProperty("id", entry.id());
            item.addProperty("type", entry.type());
            item.addProperty("label", entry.label());
            item.addProperty("dimension", entry.dimension());
            item.addProperty("x", entry.x());
            item.addProperty("y", entry.y());
            item.addProperty("z", entry.z());
            item.addProperty("time", entry.time());
            entries.add(item);
        }
        root.add("entries", entries);
        JsonObject checklist = new JsonObject();
        CHECKLIST.forEach(checklist::addProperty);
        root.add("checklist", checklist);
        Path path = file();
        Files.createDirectories(path.getParent());
        Path temporary = path.resolveSibling(path.getFileName() + ".tmp");
        try {
            Files.writeString(temporary, new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(root),
                    StandardCharsets.UTF_8);
            try {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static Entry add(String type, String label, String dimension, double x, double y, double z)
            throws IOException {
        ensureLoaded();
        Entry entry = new Entry(nextId++, type, label, dimension, x, y, z, System.currentTimeMillis());
        ENTRIES.add(entry);
        int evictedIndex = -1;
        Entry evicted = null;
        if (ENTRIES.size() > MAX_ENTRIES) {
            evictedIndex = 0;
            while (evictedIndex < ENTRIES.size() - 1
                    && (ENTRIES.get(evictedIndex).id() == activeTargetId
                    || ENTRIES.get(evictedIndex).id() == routeStartId)) {
                evictedIndex++;
            }
            evicted = ENTRIES.remove(evictedIndex);
        }
        try {
            save();
        } catch (IOException e) {
            ENTRIES.remove(entry);
            if (evicted != null) ENTRIES.add(evictedIndex, evicted);
            throw e;
        }
        status = label + "，X " + Math.round(x) + " Y " + Math.round(y) + " Z " + Math.round(z);
        return entry;
    }

    public static void tick(Minecraft mc) throws IOException {
        ensureLoaded();
        if (mc.player == null || mc.level == null) {
            lastDimension = null;
            wasDead = false;
            return;
        }
        String dimension = mc.level.dimension().toString();
        if (lastDimension == null) lastDimension = dimension;
        else if (!lastDimension.equals(dimension)) {
            lastDimension = dimension;
            add("dimension", "进入维度 " + dimension, dimension,
                    mc.player.getX(), mc.player.getY(), mc.player.getZ());
        }

        boolean dead = mc.player.isDeadOrDying();
        if (dead && !wasDead) {
            Entry entry = add("death", "死亡地点", dimension, mc.player.getX(), mc.player.getY(), mc.player.getZ());
            activeTargetId = entry.id();
            status = "已记录死亡地点，可从时间线导航返回";
        }
        wasDead = dead;

        if (recordingRoute) {
            double dx = mc.player.getX() - lastTrailX;
            double dy = mc.player.getY() - lastTrailY;
            double dz = mc.player.getZ() - lastTrailZ;
            if (Math.sqrt(dx * dx + dy * dy + dz * dz) >= BREADCRUMB_DISTANCE) {
                Entry breadcrumb = add("trail", "路线足迹", dimension,
                        mc.player.getX(), mc.player.getY(), mc.player.getZ());
                lastTrailX = mc.player.getX();
                lastTrailY = mc.player.getY();
                lastTrailZ = mc.player.getZ();
                activeTargetId = breadcrumb.id();
                status = "路线记录中，已记录 " + trailCount() + " 个足迹";
            }
        }
    }

    private static void ensureLoaded() throws IOException {
        if (failed) throw new IOException(status);
        if (!loaded) load();
    }

    public static void markDiscovery() throws IOException {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) throw new IOException("请先进入世界记录发现点");
        double x = mc.player.getX();
        double y = mc.player.getY();
        double z = mc.player.getZ();
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = hit.getBlockPos();
            x = pos.getX();
            y = pos.getY();
            z = pos.getZ();
        }
        Entry entry = add("discovery", "发现点", mc.level.dimension().toString(), x, y, z);
        activeTargetId = entry.id();
    }

    public static void toggleRoute() throws IOException {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) throw new IOException("请先进入世界再开始路线记录");
        if (!recordingRoute) {
            Entry start = add("route_start", "路线起点", mc.level.dimension().toString(),
                    mc.player.getX(), mc.player.getY(), mc.player.getZ());
            routeStartId = start.id();
            activeTargetId = routeStartId;
            lastTrailX = mc.player.getX();
            lastTrailY = mc.player.getY();
            lastTrailZ = mc.player.getZ();
            recordingRoute = true;
            status = "地下路线记录已开始，每移动 24 格记一个足迹";
        } else {
            recordingRoute = false;
            activeTargetId = routeStartId;
            add("route_end", "路线结束，导航回起点", mc.level.dimension().toString(),
                    mc.player.getX(), mc.player.getY(), mc.player.getZ());
            status = "路线记录结束，HUD 已指向路线起点";
        }
    }

    public static boolean recordingRoute() {
        return recordingRoute;
    }

    public static List<Entry> entries() {
        return List.copyOf(ENTRIES);
    }

    public static String status() {
        return status;
    }

    public static Map<String, Boolean> checklist() {
        return Map.copyOf(CHECKLIST);
    }

    public static List<String> checklistLabels() {
        return List.of(PREP_LABELS);
    }

    public static void toggleChecklist(String label) throws IOException {
        ensureLoaded();
        if (!CHECKLIST.containsKey(label)) throw new IOException("未知的营地清单项目：" + label);
        boolean old = CHECKLIST.get(label);
        CHECKLIST.put(label, !old);
        try {
            save();
        } catch (IOException e) {
            CHECKLIST.put(label, old);
            throw e;
        }
        status = label + (old ? "，已取消" : "，已备好");
    }

    public static void navigate(Entry entry) {
        if (entry == null) return;
        activeTargetId = entry.id();
        status = "导航目标：" + entry.label();
    }

    public static Entry activeTarget() {
        for (Entry entry : ENTRIES) {
            if (entry.id() == activeTargetId) return entry;
        }
        return null;
    }

    public static String navigationLine(Minecraft mc) {
        Entry entry = activeTarget();
        if (entry == null || mc.player == null || mc.level == null) return "";
        if (!mc.level.dimension().toString().equals(entry.dimension())) {
            return "远征目标 " + entry.label() + "，位于 " + entry.dimension();
        }
        double dx = entry.x() - mc.player.getX();
        double dz = entry.z() - mc.player.getZ();
        return String.format("远征目标 %s，%s，%.0f 格", entry.label(),
                WaypointManager.bearing(dx, dz), Math.hypot(dx, dz));
    }

    public static String formatTime(long millis) {
        return DateTimeFormatter.ofPattern("MM-dd HH:mm")
                .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(millis));
    }

    public static int trailCount() {
        int count = 0;
        for (Entry entry : ENTRIES) if (entry.type().equals("trail")) count++;
        return count;
    }

    public static void clearJournal() throws IOException {
        ensureLoaded();
        List<Entry> oldEntries = new ArrayList<>(ENTRIES);
        long oldTarget = activeTargetId;
        boolean oldRecording = recordingRoute;
        ENTRIES.clear();
        activeTargetId = -1;
        recordingRoute = false;
        routeStartId = -1;
        try {
            save();
        } catch (IOException e) {
            ENTRIES.addAll(oldEntries);
            activeTargetId = oldTarget;
            recordingRoute = oldRecording;
            throw e;
        }
        status = "远征时间线已清空";
    }
}
