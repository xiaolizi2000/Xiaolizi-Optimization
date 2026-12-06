package com.xiaolizi.companion;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.util.ArrayList;
import java.util.List;

/** Local, per-game-directory waypoint storage for client navigation. */
public final class WaypointManager {

    public record Waypoint(String name, double x, double y, double z, String dimension) {
    }

    private static final List<Waypoint> WAYPOINTS = new ArrayList<>();
    private static boolean loaded;
    private static boolean loadFailed;
    private static int active = -1;

    private WaypointManager() {
    }

    private static Path file() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("config").resolve("xiaolizi-waypoints.json");
    }

    public static void load() throws IOException {
        if (loaded) return;
        Path path = file();
        if (!Files.exists(path)) {
            loaded = true;
            return;
        }
        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8));
        } catch (com.google.gson.JsonParseException e) {
            throw new IOException("路标文件 JSON 格式错误：" + e.getMessage(), e);
        }
        if (!parsed.isJsonObject()) throw new IOException("路标文件根节点不是对象");
        JsonObject root = parsed.getAsJsonObject();
        JsonElement entries = root.get("waypoints");
        if (entries == null || !entries.isJsonArray()) throw new IOException("路标文件缺少 waypoints 数组");

        List<Waypoint> loadedEntries = new ArrayList<>();
        for (JsonElement element : entries.getAsJsonArray()) {
            if (!element.isJsonObject()) throw new IOException("路标条目格式错误");
            JsonObject item = element.getAsJsonObject();
            try {
                String name = requiredString(item, "name");
                String dimension = requiredString(item, "dimension");
                double x = requiredNumber(item, "x");
                double y = requiredNumber(item, "y");
                double z = requiredNumber(item, "z");
                loadedEntries.add(new Waypoint(name, x, y, z, dimension));
            } catch (IllegalStateException | NumberFormatException e) {
                throw new IOException("路标条目字段格式错误", e);
            }
        }
        int selected = -1;
        if (root.has("active")) {
            JsonElement value = root.get("active");
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
                throw new IOException("路标 active 字段格式错误");
            }
            selected = value.getAsInt();
        }
        WAYPOINTS.clear();
        WAYPOINTS.addAll(loadedEntries);
        active = selected >= 0 && selected < WAYPOINTS.size() ? selected : -1;
        loaded = true;
    }

    /** HUD 每帧会问一次当前路标；第一次进世界时顺手把文件读进来，读坏了不反复报错。 */
    public static void loadQuietly() {
        if (loaded || loadFailed) return;
        try {
            load();
        } catch (IOException e) {
            loadFailed = true;
        }
    }

    private static String requiredString(JsonObject object, String key) {        JsonElement value = object.get(key);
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

    private static void save() throws IOException {
        JsonObject root = new JsonObject();
        root.addProperty("active", active);
        JsonArray entries = new JsonArray();
        for (Waypoint waypoint : WAYPOINTS) {
            JsonObject item = new JsonObject();
            item.addProperty("name", waypoint.name());
            item.addProperty("x", waypoint.x());
            item.addProperty("y", waypoint.y());
            item.addProperty("z", waypoint.z());
            item.addProperty("dimension", waypoint.dimension());
            entries.add(item);
        }
        root.add("waypoints", entries);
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

    public static List<Waypoint> all() {
        return List.copyOf(WAYPOINTS);
    }

    public static int activeIndex() {
        return active;
    }

    public static void addCurrent(String name) throws IOException {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) throw new IOException("请先进入世界再保存路标");
        if (WAYPOINTS.size() >= 32) throw new IOException("最多保存 32 个路标，请先删除一些");
        String dimension = mc.level.dimension().toString();
        String uniqueName = name;
        int suffix = 2;
        while (containsName(uniqueName)) uniqueName = name + " (" + suffix++ + ")";
        Waypoint waypoint = new Waypoint(uniqueName, mc.player.getX(), mc.player.getY(), mc.player.getZ(), dimension);
        WAYPOINTS.add(waypoint);
        int previous = active;
        active = WAYPOINTS.size() - 1;
        try {
            save();
        } catch (IOException e) {
            WAYPOINTS.remove(WAYPOINTS.size() - 1);
            active = previous;
            throw e;
        }
    }

    private static boolean containsName(String name) {
        for (Waypoint waypoint : WAYPOINTS) {
            if (waypoint.name().equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    public static void activate(int index) throws IOException {
        if (index < 0 || index >= WAYPOINTS.size()) return;
        int previous = active;
        active = index;
        try {
            save();
        } catch (IOException e) {
            active = previous;
            throw e;
        }
    }

    public static void remove(int index) throws IOException {
        if (index < 0 || index >= WAYPOINTS.size()) return;
        Waypoint removed = WAYPOINTS.remove(index);
        int previous = active;
        if (active == index) active = -1;
        else if (active > index) active--;
        try {
            save();
        } catch (IOException e) {
            WAYPOINTS.add(index, removed);
            active = previous;
            throw e;
        }
    }

    public static void clearActive() throws IOException {
        int previous = active;
        active = -1;
        try {
            save();
        } catch (IOException e) {
            active = previous;
            throw e;
        }
    }

    public static Waypoint active() {
        loadQuietly();
        return active >= 0 && active < WAYPOINTS.size() ? WAYPOINTS.get(active) : null;
    }

    public static String bearing(double dx, double dz) {
        double deg = (Math.toDegrees(Math.atan2(dx, -dz)) + 360) % 360;
        String[] names = {"北", "东北", "东", "东南", "南", "西南", "西", "西北"};
        return names[(int) Math.round(deg / 45.0) % names.length];
    }

    public static String navigationLine(Minecraft mc) {
        Waypoint waypoint = active();
        if (waypoint == null || mc.player == null || mc.level == null) return "";
        String dimension = mc.level.dimension().toString();
        if (!dimension.equals(waypoint.dimension())) {
            return "路标 " + waypoint.name() + "，位于 " + waypoint.dimension();
        }
        double dx = waypoint.x() - mc.player.getX();
        double dz = waypoint.z() - mc.player.getZ();
        return String.format("路标 %s，%s，%.0f 格", waypoint.name(), bearing(dx, dz), Math.hypot(dx, dz));
    }
}
