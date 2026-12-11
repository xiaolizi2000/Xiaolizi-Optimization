package com.xiaolizi.companion;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.PlayerSkin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 每张皮肤一套眼睑参数。
 *
 * <p>皮肤的脸是画上去的，眼睛位置、眼型每个人都不一样，所以眨眼不能写死坐标。
 * 这里按“皮肤贴图路径”存：同一张皮肤的所有玩家共用一套，换皮肤自动换成另一套。</p>
 */
public final class BlinkStyle {

    public static final int STYLE_LINE = 0;
    public static final int STYLE_SOFT = 1;
    public static final int STYLE_LASH = 2;

    public static final int[] COLORS = {
            0x181414, 0x33241F, 0x4A3340, 0x2F4A3A, 0x1E2E46
    };
    public static final String[] COLOR_NAMES = {"墨黑", "深棕", "眼影紫", "松绿", "夜蓝"};
    public static final String[] STYLE_NAMES = {"细线", "柔光", "浓睫"};

    public static final class Entry {
        /** 眼睑中心，单位是皮肤脸部 8×8 的像素坐标（左上角为 0）。 */
        public float leftX = 2.0F;
        public float leftY = 4.6F;
        public float rightX = 6.0F;
        public float rightY = 4.6F;
        /** 宽高，单位同上。 */
        public float width = 2.2F;
        public float height = 0.55F;
        /** 离脸表面的距离。 */
        public float depth = 0.03F;
        public int style = STYLE_LINE;
        public int colorIndex = 0;
        public int period = 100;

        public int argb() {
            int rgb = COLORS[Math.max(0, Math.min(COLORS.length - 1, colorIndex))];
            int alpha = style == STYLE_SOFT ? 150 : 226;
            return (alpha << 24) | rgb;
        }

        public Entry copy() {
            Entry e = new Entry();
            e.leftX = leftX;
            e.leftY = leftY;
            e.rightX = rightX;
            e.rightY = rightY;
            e.width = width;
            e.height = height;
            e.depth = depth;
            e.style = style;
            e.colorIndex = colorIndex;
            e.period = period;
            return e;
        }
    }

    private static final Map<String, Entry> ENTRIES = new LinkedHashMap<>();
    private static final Entry FALLBACK = new Entry();
    private static boolean loaded;

    private BlinkStyle() {
    }

    public static String key(PlayerSkin skin) {
        try {
            return skin.body().texturePath().toString();
        } catch (Throwable t) {
            return "default";
        }
    }

    public static Entry get(PlayerSkin skin) {
        ensureLoaded();
        Entry entry = ENTRIES.get(key(skin));
        return entry == null ? FALLBACK : entry;
    }

    public static Entry getOrCreate(PlayerSkin skin) {
        ensureLoaded();
        return ENTRIES.computeIfAbsent(key(skin), k -> new Entry());
    }

    public static void save() {
        try {
            JsonObject root = new JsonObject();
            JsonObject skins = new JsonObject();
            for (Map.Entry<String, Entry> item : ENTRIES.entrySet()) {
                Entry e = item.getValue();
                JsonObject o = new JsonObject();
                o.addProperty("lx", e.leftX);
                o.addProperty("ly", e.leftY);
                o.addProperty("rx", e.rightX);
                o.addProperty("ry", e.rightY);
                o.addProperty("w", e.width);
                o.addProperty("h", e.height);
                o.addProperty("d", e.depth);
                o.addProperty("style", e.style);
                o.addProperty("color", e.colorIndex);
                o.addProperty("period", e.period);
                skins.add(item.getKey(), o);
            }
            root.add("skins", skins);
            Path path = file();
            Files.createDirectories(path.getParent());
            Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
            Files.writeString(tmp, new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(root),
                    StandardCharsets.UTF_8);
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) {
        }
    }

    private static Path file() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("config").resolve("xiaolizi-blink.json");
    }

    private static void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        try {
            Path path = file();
            if (!Files.exists(path)) return;
            JsonObject root = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonObject skins = root.getAsJsonObject("skins");
            if (skins == null) return;
            for (String key : skins.keySet()) {
                JsonObject o = skins.getAsJsonObject(key);
                Entry e = new Entry();
                e.leftX = o.get("lx").getAsFloat();
                e.leftY = o.get("ly").getAsFloat();
                e.rightX = o.get("rx").getAsFloat();
                e.rightY = o.get("ry").getAsFloat();
                e.width = o.get("w").getAsFloat();
                e.height = o.get("h").getAsFloat();
                e.depth = o.get("d").getAsFloat();
                e.style = o.get("style").getAsInt();
                e.colorIndex = o.get("color").getAsInt();
                e.period = o.has("period") ? o.get("period").getAsInt() : 100;
                ENTRIES.put(key, e);
            }
        } catch (Throwable ignored) {
            ENTRIES.clear();
        }
    }
}
