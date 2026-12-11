package com.xiaolizi.companion;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import org.slf4j.Logger;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 中文一句话指令（客户端，最小闭环）。
 *
 * <p>链路：{@code ClientChatEvent} → 读聊天文本 → 前缀识别 → 查 JSON 词典 →
 * 命中就把对应原版指令发给服务端；词典放在 {@code config/zh-commands.json}，
 * 游戏内 {@code /xl zh reload} 立即重载，不用重启。</p>
 *
 * <p>词典条目三种形态：</p>
 * <ul>
 *   <li>{@code {"zh":"白天","cmd":"/time set day"}}：整句精确匹配；</li>
 *   <li>{@code {"zh":"给我","prefix":true,"cmd":"/give @s "}}：前缀匹配，后面原样接参数；</li>
 *   <li>{@code {"zh":"设置","screen":"settings"}}：打开本模组界面，不走服务端。</li>
 * </ul>
 *
 * <p>参数（含 NBT 的 {@code {...}}、引号、转义）一律按原样拼接发送，不做任何解析或改写，
 * 和原版聊天栏里手打完全一样。</p>
 *
 * <p>聊天前缀默认 {@code !}：只有 {@code !白天} 这类带前缀输入才查词典；
 * 未带前缀的普通聊天和 {@code /} 开头的原版英文指令保持原样。</p>
 */
public final class ChineseCommands {

    private static final Logger LOG = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Object LOCK = new Object();

    /** 一条：中文说法 → 要执行的东西。cmd 为 null 表示是本模组的界面。 */
    private record Entry(String zh, List<String> keys, String cmd, String screen, boolean prefix) {
    }

    private static volatile List<Entry> ALL = List.of();
    private static volatile Map<String, Entry> BY_KEY = Map.of();
    private static volatile String chatPrefix = "!";
    private static volatile String pathText = "(未加载)";
    private static volatile boolean loaded;

    private ChineseCommands() {
    }

    // ------------------------------------------------------------ 词典

    private static Entry screen(String zh, String screen, String... keys) {
        return new Entry(zh, keys.length == 0 ? List.of(zh) : List.of(keys), null, screen, false);
    }

    private static Entry cmd(String zh, String command, String... keys) {
        return new Entry(zh, keys.length == 0 ? List.of(zh) : List.of(keys), command, null, false);
    }

    private static Entry prefix(String zh, String command, String... keys) {
        return new Entry(zh, keys.length == 0 ? List.of(zh) : List.of(keys), command, null, true);
    }

    /** 内置默认词典；第一次启动时写成 JSON，之后以文件为准。 */
    private static List<Entry> defaults() {
        List<Entry> l = new ArrayList<>();
        // —— 本模组界面（一键打开）——
        l.add(screen("设置面板", "settings", "设置", "模组设置"));
        l.add(screen("拆解台", "salvage"));
        l.add(screen("工具箱", "toolbox"));
        l.add(screen("指令大全", "commands"));
        l.add(screen("运行信息", "info", "信息"));
        l.add(screen("局域网联机", "lan", "联机"));
        l.add(screen("鸣谢名单", "credits", "致谢"));

        // —— 时间 / 天气 ——
        l.add(cmd("白天", "/time set day"));
        l.add(cmd("中午", "/time set noon"));
        l.add(cmd("夜晚", "/time set night"));
        l.add(cmd("午夜", "/time set midnight"));
        l.add(cmd("晴天", "/weather clear"));
        l.add(cmd("下雨", "/weather rain"));
        l.add(cmd("雷雨", "/weather thunder"));

        // —— 模式 / 难度 ——
        l.add(cmd("创造", "/gamemode creative"));
        l.add(cmd("生存", "/gamemode survival"));
        l.add(cmd("冒险", "/gamemode adventure"));
        l.add(cmd("旁观", "/gamemode spectator"));
        l.add(cmd("和平", "/difficulty peaceful"));
        l.add(cmd("普通难度", "/difficulty normal"));
        l.add(cmd("困难", "/difficulty hard"));

        // —— 状态效果 ——
        l.add(cmd("回血", "/effect give @s minecraft:instant_health 1 10"));
        l.add(cmd("无敌", "/effect give @s minecraft:resistance 9999 4"));
        l.add(cmd("夜视", "/effect give @s minecraft:night_vision 9999 0"));
        l.add(cmd("力量", "/effect give @s minecraft:strength 9999 2"));
        l.add(cmd("加速", "/effect give @s minecraft:speed 9999 2"));
        l.add(cmd("跳跃", "/effect give @s minecraft:jump_boost 9999 2"));
        l.add(cmd("防火", "/effect give @s minecraft:fire_resistance 9999 0"));
        l.add(cmd("水下呼吸", "/effect give @s minecraft:water_breathing 9999 0"));
        l.add(cmd("清状态", "/effect clear @s"));

        // —— 给东西 / 清东西 ——
        l.add(cmd("钻石", "/give @s minecraft:diamond 16"));
        l.add(cmd("铁锭", "/give @s minecraft:iron_ingot 32"));
        l.add(cmd("金锭", "/give @s minecraft:gold_ingot 32"));
        l.add(cmd("绿宝石", "/give @s minecraft:emerald 16"));
        l.add(cmd("吃的", "/give @s minecraft:cooked_beef 16"));
        l.add(cmd("火把", "/give @s minecraft:torch 64"));
        l.add(cmd("清背包", "/clear @s"));
        l.add(cmd("清怪", "/kill @e[type=!minecraft:player,distance=..32]"));
        l.add(cmd("自杀", "/kill @s"));

        // —— 经验 / 附魔 ——
        l.add(cmd("升级", "/xp add @s 30 levels"));
        l.add(cmd("满级", "/xp add @s 100 levels"));
        l.add(cmd("附魔锋利", "/enchant @s minecraft:sharpness 5"));
        l.add(cmd("附魔耐久", "/enchant @s minecraft:unbreaking 3"));

        // —— 世界 / 定位 ——
        l.add(cmd("种子", "/seed"));
        l.add(cmd("设置出生点", "/spawnpoint @s ~ ~ ~"));
        l.add(cmd("定位要塞", "/locate structure minecraft:stronghold"));
        l.add(cmd("定位村庄", "/locate structure minecraft:village"));
        l.add(cmd("定位古城", "/locate structure minecraft:ancient_city"));
        l.add(cmd("定位矿洞", "/locate structure minecraft:mineshaft"));
        l.add(cmd("保留物品栏", "/gamerule keepInventory true"));
        l.add(cmd("不保留物品栏", "/gamerule keepInventory false"));
        l.add(cmd("白天不掉帧", "/gamerule randomTickSpeed 2"));

        // —— 传送 ——
        l.add(cmd("传送", "/tp @s ^ ^ ^3"));
        l.add(cmd("传送到零", "/tp @s 0 100 0"));

        // —— 前缀条目：后面原样接参数（NBT 也照原样）——
        l.add(prefix("给我", "/give @s "));
        l.add(prefix("执行", "/"));
        return l;
    }

    private static File file() {
        Minecraft mc = Minecraft.getInstance();
        File dir = new File(mc.gameDirectory, "config");
        return new File(dir, "zh-commands.json");
    }

    /** 第一次运行写出默认词典；已有文件绝不覆盖。 */
    private static void writeDefault(File f) throws java.io.IOException {
        JsonObject root = new JsonObject();
        root.addProperty("chatPrefix", "!");
        root.addProperty("说明", "改完在游戏里输入 /xl zh reload 生效；prefix=true 的条目会把后面的参数原样接在 cmd 后面（NBT 不做任何改写）。");
        JsonArray arr = new JsonArray();
        for (Entry e : defaults()) {
            JsonObject o = new JsonObject();
            o.addProperty("zh", e.zh());
            JsonArray keys = new JsonArray();
            for (String k : e.keys()) keys.add(k);
            o.add("keys", keys);
            if (e.cmd() != null) o.addProperty("cmd", e.cmd());
            if (e.screen() != null) o.addProperty("screen", e.screen());
            if (e.prefix()) o.addProperty("prefix", true);
            arr.add(o);
        }
        root.add("commands", arr);
        File parent = f.getParentFile();
        if (parent != null) Files.createDirectories(parent.toPath());
        Files.writeString(f.toPath(), GSON.toJson(root), StandardCharsets.UTF_8);
    }

    /** 载入（或重载）词典，返回条数；失败返回 -1 并保留旧表。 */
    public static int reload() {
        synchronized (LOCK) {
            File f = file();
            try {
                if (!f.isFile()) writeDefault(f);
                String text = Files.readString(f.toPath(), StandardCharsets.UTF_8);
                JsonElement parsed = JsonParser.parseString(text);
                if (!parsed.isJsonObject()) throw new IllegalArgumentException("root must be an object");
                JsonObject root = parsed.getAsJsonObject();
                String p = stringProperty(root, "chatPrefix", "!");
                if (p.isBlank() || p.equals("/")) {
                    throw new IllegalArgumentException("chatPrefix must be non-empty and cannot be '/'");
                }
                // # 已交给 AI 对话；老词典里的 # 自动迁到 !，中文指令继续用
                if ("#".equals(p)) {
                    p = "!";
                    root.addProperty("chatPrefix", p);
                    Files.writeString(f.toPath(), GSON.toJson(root), StandardCharsets.UTF_8);
                    LOG.info("[xl-zh] 旧前缀 # 已迁移为 !（# 留给 AI）");
                }

                Map<String, Entry> map = new LinkedHashMap<>();
                List<Entry> list = new ArrayList<>();
                JsonElement commands = root.get("commands");
                if (commands == null || !commands.isJsonArray()) {
                    throw new IllegalArgumentException("commands must be an array");
                }
                JsonArray arr = commands.getAsJsonArray();
                for (JsonElement el : arr) {
                    if (!el.isJsonObject()) throw new IllegalArgumentException("each command must be an object");
                    JsonObject o = el.getAsJsonObject();
                    String zh = stringProperty(o, "zh", null);
                    if (zh == null || zh.isBlank()) throw new IllegalArgumentException("command zh must not be empty");
                    String command = stringProperty(o, "cmd", null);
                    String scr = stringProperty(o, "screen", null);
                    boolean pre = booleanProperty(o, "prefix", false);
                    if (command == null && scr == null) continue;
                    if (command != null && command.isBlank()) command = null;
                    if (command == null && scr == null) continue;

                    List<String> keys = new ArrayList<>();
                    if (o.has("keys")) {
                        if (!o.get("keys").isJsonArray()) throw new IllegalArgumentException("keys must be an array");
                        for (JsonElement k : o.getAsJsonArray("keys")) {
                            if (!k.isJsonPrimitive() || !k.getAsJsonPrimitive().isString()) {
                                throw new IllegalArgumentException("each key must be a string");
                            }
                            String key = k.getAsString().trim();
                            if (!key.isEmpty()) keys.add(key);
                        }
                    }
                    if (keys.isEmpty()) keys.add(zh.trim());

                    Entry e = new Entry(zh, List.copyOf(keys), command, scr, pre);
                    list.add(e);
                    for (String k : keys) {
                        if (map.putIfAbsent(k, e) != null) {
                            throw new IllegalArgumentException("duplicate command key: " + k);
                        }
                    }
                }
                if (list.isEmpty()) throw new IllegalStateException("commands 为空");
                ALL = List.copyOf(list);
                BY_KEY = Collections.unmodifiableMap(map);
                chatPrefix = p;
                pathText = f.getAbsolutePath();
                loaded = true;
                LOG.info("[xl-zh] 词典已载入：{} 条，前缀 {}，{}", list.size(), p, pathText);
                return list.size();
            } catch (java.io.IOException | com.google.gson.JsonParseException
                     | IllegalArgumentException | IllegalStateException t) {
                LOG.warn("[xl-zh] 词典载入失败：" + t);
                if (!loaded) {
                    Map<String, Entry> map = new LinkedHashMap<>();
                    List<Entry> list = defaults();
                    for (Entry e : list) for (String k : e.keys()) map.put(k, e);
                    ALL = List.copyOf(list);
                    BY_KEY = Collections.unmodifiableMap(map);
                    pathText = f.getAbsolutePath();
                    loaded = true;
                }
                return -1;
            }
        }
    }

    private static String stringProperty(JsonObject object, String key, String fallback) {
        JsonElement value = object.get(key);
        if (value == null || value.isJsonNull()) return fallback;
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException(key + " must be a string");
        }
        return value.getAsString();
    }

    private static boolean booleanProperty(JsonObject object, String key, boolean fallback) {
        JsonElement value = object.get(key);
        if (value == null || value.isJsonNull()) return fallback;
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException(key + " must be a boolean");
        }
        return value.getAsBoolean();
    }

    public static void ensureLoaded() {
        if (!loaded) reload();
    }

    public static String path() {
        return pathText;
    }

    /** 全部条目，供「指令大全」和帮助文案用。 */
    public static List<String[]> table() {
        ensureLoaded();
        List<String[]> out = new ArrayList<>();
        for (Entry e : ALL) {
            out.add(new String[]{e.zh(), e.cmd() == null ? "（本模组界面）" : e.cmd()});
        }
        return out;
    }

    // ------------------------------------------------------------ 处理

    /**
     * 处理一条聊天内容。返回 true 表示已消费，不要再当普通聊天发出去。
     */
    public static boolean handle(String raw) {
        if (raw == null) return false;
        // Slash commands belong to Minecraft/Brigadier and must not enter the translation path.
        if (raw.startsWith("/")) return false;
        ensureLoaded();
        String pre = chatPrefix;
        if (pre == null || pre.isEmpty() || !raw.startsWith(pre)) return false;
        Minecraft mc = Minecraft.getInstance();
        String text = raw.substring(pre.length()).stripLeading();
        if (text.isEmpty()) {
            if (mc.player != null) mc.player.sendSystemMessage(head("请在前缀后输入词典命令。"));
            return true;
        }

        // 先按「逐词词典」翻成原版指令；命令名不合法时再走旧整句词典（保持界面入口可用）。
        ChineseWords.Result wr = ChineseWords.translate(text);
        if (wr.ok()) {
            String first = wr.body().split("\\s+", 2)[0];
            if (CommandHints.isCommandName(first)) {
                send(mc, wr.body(), text);
                return true;
            }
        }

        Entry exact = BY_KEY.get(text.stripTrailing());
        if (exact != null) {
            run(mc, exact, "");
            return true;
        }

        // Match argument-taking entries only at a token boundary; pass the untouched argument tail on.
        Entry preHit = null;
        String preRest = "";
        int preLen = -1;
        for (Map.Entry<String, Entry> en : BY_KEY.entrySet()) {
            Entry e = en.getValue();
            if (!e.prefix()) continue;
            String k = en.getKey();
            if (k.length() <= preLen) continue;
            if (text.length() > k.length() && text.startsWith(k)
                    && Character.isWhitespace(text.charAt(k.length()))) {
                preHit = e;
                preLen = k.length();
                preRest = text.substring(k.length()).stripLeading();
            }
        }
        if (preHit != null) {
            run(mc, preHit, preRest);
            return true;
        }

        if (mc.player != null) {
            mc.player.sendSystemMessage(head("「" + text + "」词典里没有这一条"));
            mc.player.sendSystemMessage(quiet("词典：" + pathText + "，修改后执行 /xl zh reload"));
        }
        return true;
    }

    private static Component head(String s) {
        return Component.literal(s).withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0x2ED988)));
    }

    private static Component quiet(String s) {
        return Component.literal(s).withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0x8FA79E)));
    }

    private static void send(Minecraft mc, String cmd, String label) {
        if (mc.player == null || mc.player.connection == null) return;
        String sent = cmd == null ? "" : cmd.trim();
        while (sent.startsWith("/")) sent = sent.substring(1).stripLeading();
        if (sent.isEmpty()) return;
        mc.player.connection.sendCommand(sent);
        LOG.info("[xl-zh] {} → {}", label, sent);
        mc.player.sendSystemMessage(quiet("✔ " + label + " → " + sent));
    }

    private static void run(Minecraft mc, Entry e, String rest) {
        if (e.screen() != null) {
            openScreen(mc, e.screen());
            return;
        }
        if (mc.player == null) return;
        if (rest != null) {
            rest = rest.strip();
            // “#执行 /time set day” 的参数本身带斜杠时先剥掉，否则会拼成 //time…
            while (rest.startsWith("/")) rest = rest.substring(1).stripLeading();
        }
        if (e.prefix() && (rest == null || rest.isEmpty())) {
            mc.player.sendSystemMessage(head("用法：" + chatPrefix + e.keys().get(0) + " <参数>"));
            return;
        }
        String cmd = e.cmd();
        if (rest != null && !rest.isEmpty()) {
            if (cmd.contains("%s")) cmd = cmd.replace("%s", rest);
            else cmd = cmd + rest;
        }
        String sent = cmd;
        while (sent.startsWith("/")) sent = sent.substring(1);
        mc.player.connection.sendCommand(sent);
        LOG.info("[xl-zh] {} → {}", e.zh(), sent);
        mc.player.sendSystemMessage(quiet("✔ " + e.zh() + (rest == null || rest.isEmpty() ? "" : " " + rest) + " → " + sent));
    }

    private static void openScreen(Minecraft mc, String which) {
        net.minecraft.client.gui.screens.Screen cur = null;
        switch (which) {
            case "settings" -> mc.setScreenAndShow(new CompanionSettingsScreen(cur));
            case "salvage" -> mc.setScreenAndShow(new SalvageScreen(cur));
            case "toolbox" -> mc.setScreenAndShow(new ToolboxScreen(cur));
            case "commands" -> mc.setScreenAndShow(new CommandBookScreen(cur));
            case "info" -> mc.setScreenAndShow(new CompanionScreen(cur));
            case "lan" -> mc.setScreenAndShow(new LanScreen(cur));
            case "credits" -> Credits.open(cur);
            default -> {
            }
        }
    }
}
