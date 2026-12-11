package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * 模组设置，写在 {@code <游戏目录>/config/xiaolizi-companion.properties}。
 * 全部是本机文字，改完立即生效，不需要重启游戏。
 */
public final class CompanionConfig {

    public static final String[] ACCENT_PRESETS = {"", "1FC97A", "2AD8A5", "B8E62E", "FF6B9A", "5AC8FA"};
    public static final String[] ACCENT_LABELS = {"启动器主题", "多巴胺绿", "薄荷", "青柠", "莓果", "天青"};

    private static final Properties DATA = new Properties();
    private static File file;
    private static boolean ready = false;

    private CompanionConfig() {
    }

    /** 配置是否已经真正读进来（模组构造时 Minecraft 实例可能还没建好）。 */
    public static boolean ready() {
        return ready;
    }

    public static void load() {
        try {
            File dir = new File(Minecraft.getInstance().gameDirectory, "config");
            if (!dir.isDirectory()) dir.mkdirs();
            file = new File(dir, "xiaolizi-companion.properties");
            if (file.isFile()) {
                try (InputStreamReader reader = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
                    DATA.load(reader);
                }
            }
            ready = true;
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------ Kids 动作

    /** 玩家眨眼。 */
    public static boolean kidsBlink() {
        return bool("kids.blink", true);
    }

    /** 披风在原有摆动上再叠一层微风。 */
    public static boolean kidsCape() {
        return bool("kids.cape", true);
    }
    // ------------------------------------------------------------ 堆叠

    /** 普通物品的新堆叠上限（原版上限 64，这里默认 99）。 */
    public static int stackLimit() {
        try {
            return Math.max(65, Math.min(99, Integer.parseInt(DATA.getProperty("stack.limit", "99").trim())));
        } catch (Throwable ignored) {
            return 99;
        }
    }

    /** 有耐久的工具 / 武器 / 护甲叠多少个一组。 */
    public static int gearStack() {
        try {
            return Math.max(2, Math.min(99, Integer.parseInt(DATA.getProperty("stack.gear", "16").trim())));
        } catch (Throwable ignored) {
            return 16;
        }
    }

    /** 装备爆掉后自动从背包补一件同款。 */
    public static boolean gearAutoReplace() {
        return bool("stack.autoreplace", true);
    }
    // ------------------------------------------------------------ 网易云账号

    /** 只保存用户主动粘贴的 MUSIC_U / __csrf，不上传、不写日志。 */
    public static String neteaseCookie() {
        return DATA.getProperty("music.netease.cookie", "").trim();
    }

    public static void setNeteaseCookie(String cookie) {
        put("music.netease.cookie", cookie == null ? "" : cookie.trim());
    }

    // ------------------------------------------------------------ 实用小工具

    /** 死亡时在聊天栏播报坐标（可点击复制）。 */
    public static boolean deathCoords() {
        return bool("qol.deathcoords", true);
    }

    /** 手上/身上装备耐久低于这个百分比时提示；0 表示关闭。 */
    public static int durabilityWarnPercent() {
        try {
            return Math.max(0, Math.min(50, Integer.parseInt(DATA.getProperty("qol.dura", "10").trim())));
        } catch (Throwable ignored) {
            return 10;
        }
    }
    // ------------------------------------------------------------ 尸体

    /** 死后是否在原地生成一具可搜刮的遗体。 */
    public static boolean corpseEnabled() {
        return bool("corpse", true);
    }

    public static void setCorpseEnabled(boolean on) {
        put("corpse", Boolean.toString(on));
    }

    /** 遗体的存在时间（分钟），到点后剩余物品与经验掉在原地。 */
    public static int corpseMinutes() {
        try {
            return Math.max(1, Math.min(120, Integer.parseInt(DATA.getProperty("corpse.minutes", "20").trim())));
        } catch (Throwable ignored) {
            return 20;
        }
    }
    // ------------------------------------------------------------ 角标

    public static boolean badgeEnabled() {
        return bool("badge", true);
    }

    public static void setBadge(boolean on) {
        put("badge", Boolean.toString(on));
    }

    // ------------------------------------------------------------ HUD

    public static boolean hudEnabled() {
        return bool("hud", true);
    }

    public static void setHud(boolean on) {
        put("hud", Boolean.toString(on));
    }

    /** 自定义 Chromium 可执行文件；留空自动找 Edge / Chrome。 */
    public static String browserPath() {
        return DATA.getProperty("browser.path", "").trim();
    }

    public static String hudPos() {
        return "right".equalsIgnoreCase(DATA.getProperty("hud.pos", "left")) ? "right" : "left";
    }

    public static void setHudPos(String pos) {
        put("hud.pos", "right".equalsIgnoreCase(pos) ? "right" : "left");
    }

    public static boolean hudCoords() {
        return bool("hud.coords", true);
    }

    public static void setHudCoords(boolean on) {
        put("hud.coords", Boolean.toString(on));
    }

    public static boolean hudClock() {
        return bool("hud.clock", true);
    }

    public static void setHudClock(boolean on) {
        put("hud.clock", Boolean.toString(on));
    }

    public static boolean minimapEnabled() {
        return bool("hud.minimap", true);
    }

    public static void setMinimap(boolean on) {
        put("hud.minimap", Boolean.toString(on));
    }

    public static boolean navHudEnabled() {
        return bool("hud.nav", true);
    }

    public static void setNavHud(boolean on) {
        put("hud.nav", Boolean.toString(on));
    }

    public static boolean thirstHudEnabled() {
        return bool("hud.thirst", true);
    }

    public static void setThirstHud(boolean on) {
        put("hud.thirst", Boolean.toString(on));
    }

    public static boolean survivalAlerts() {
        return bool("survival.alerts", true);
    }

    public static void setSurvivalAlerts(boolean on) {
        put("survival.alerts", Boolean.toString(on));
    }

    /** 按键时屏幕顶部那个键名徽标；不需要的人可以关掉。 */
    public static boolean keyBadgeEnabled() {
        return bool("input.keyBadge", true);
    }

    public static void setKeyBadge(boolean on) {
        put("input.keyBadge", Boolean.toString(on));
    }

    // ------------------------------------------------------------ 性能

    /** 自动降载：帧率掉了就一档一档往下调画质，稳住了再慢慢还回来。 */
    public static boolean perfAuto() {
        return bool("perf.auto", true);
    }

    public static void setPerfAuto(boolean on) {
        put("perf.auto", Boolean.toString(on));
    }

    /** 目标帧率，低于它就降载。 */
    public static int perfTarget() {
        try {
            return Math.max(30, Math.min(240, Integer.parseInt(DATA.getProperty("perf.target", "60").trim())));
        } catch (NumberFormatException ex) {
            return 60;
        }
    }

    public static void setPerfTarget(int fps) {
        put("perf.target", Integer.toString(Math.max(30, Math.min(240, fps))));
    }

    /** 降载时视距的下限，避免一路降到"看不见东西"。 */
    public static int perfMinRender() {
        try {
            return Math.max(2, Math.min(16, Integer.parseInt(DATA.getProperty("perf.minRender", "4").trim())));
        } catch (NumberFormatException ex) {
            return 4;
        }
    }

    public static void setPerfMinRender(int chunks) {
        put("perf.minRender", Integer.toString(Math.max(2, Math.min(16, chunks))));
    }

    // ------------------------------------------------------------ HUD / 纸娃娃偏移

    public static int hudOffsetX() {
        return offset("hud.offsetX");
    }

    public static void setHudOffsetX(int px) {
        put("hud.offsetX", Integer.toString(Math.max(-160, Math.min(160, px))));
    }

    public static int hudOffsetY() {
        return offset("hud.offsetY");
    }

    public static void setHudOffsetY(int px) {
        put("hud.offsetY", Integer.toString(Math.max(-160, Math.min(160, px))));
    }

    public static int dollOffsetX() {
        return offset("doll.offsetX");
    }

    public static void setDollOffsetX(int px) {
        put("doll.offsetX", Integer.toString(Math.max(-160, Math.min(160, px))));
    }

    public static int dollOffsetY() {
        return offset("doll.offsetY");
    }

    public static void setDollOffsetY(int px) {
        put("doll.offsetY", Integer.toString(Math.max(-160, Math.min(160, px))));
    }

    private static int offset(String key) {
        try {
            return Math.max(-160, Math.min(160, Integer.parseInt(DATA.getProperty(key, "0").trim())));
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    // ------------------------------------------------------------ 联机 / 陶瓦

    /** 陶瓦联机可执行文件的路径；留空表示让模组自己去常见位置找。 */
    public static String terracottaPath() {
        return DATA.getProperty("lan.terracotta", "");
    }

    public static void setTerracottaPath(String path) {
        put("lan.terracotta", path == null ? "" : path);
    }

    /** 上次用的房间码，方便下次直接复制。 */
    public static String lastRoomCode() {
        return DATA.getProperty("lan.code", "");
    }

    public static void setLastRoomCode(String code) {
        put("lan.code", code == null ? "" : code.trim());
    }

    // ------------------------------------------------------------ 强调色
    public static String accentOverride() {
        return DATA.getProperty("accent", "");
    }

    /** 传 6 位十六进制；传空字符串表示恢复启动器主题色。 */
    public static boolean setAccent(String hex) {
        if (hex == null || hex.isBlank()) {
            DATA.remove("accent");
            save();
            return true;
        }
        String s = hex.startsWith("#") ? hex.substring(1) : hex;
        if (s.length() != 6) return false;
        try {
            Integer.parseInt(s, 16);
        } catch (Exception ex) {
            return false;
        }
        put("accent", s.toUpperCase());
        return true;
    }

    /** 在预设之间循环，返回新的标签。 */
    public static String cycleAccent() {
        String current = DATA.getProperty("accent", "").toUpperCase();
        int idx = 0;
        for (int i = 0; i < ACCENT_PRESETS.length; i++) {
            if (ACCENT_PRESETS[i].equalsIgnoreCase(current)) { idx = i; break; }
        }
        idx = (idx + 1) % ACCENT_PRESETS.length;
        String next = ACCENT_PRESETS[idx];
        if (next.isEmpty()) DATA.remove("accent"); else DATA.setProperty("accent", next);
        save();
        return ACCENT_LABELS[idx];
    }

    /** 当前强调色标签（给界面显示）。 */
    public static String accentLabel() {
        String current = DATA.getProperty("accent", "").toUpperCase();
        for (int i = 0; i < ACCENT_PRESETS.length; i++) {
            if (ACCENT_PRESETS[i].equalsIgnoreCase(current)) return ACCENT_LABELS[i];
        }
        return "自定义 #" + current;
    }

// ------------------------------------------------------------ 自检（仅测试用，正常为空）

    public static String debugScreen() {
        return DATA.getProperty("debug.screen", "");
    }

    public static void setDebugScreen(String name) {
        put("debug.screen", name == null ? "" : name);
    }

    // ------------------------------------------------------------ 连锁挖掘

    /** 连锁挖掘总开关（按 ` 键只切换本次会话，这里关掉就彻底不给用）。 */
    public static boolean chainEnabled() {
        return bool("chain", true);
    }

    public static void setChainEnabled(boolean on) {
        put("chain", Boolean.toString(on));
    }

    /** 一次最多连锁几块：默认 27（约 3x3x3），上限 200。 */
    public static int chainLimit() {
        try {
            return Math.max(1, Math.min(200, Integer.parseInt(DATA.getProperty("chain.limit", "27").trim())));
        } catch (Throwable t) {
            return 27;
        }
    }

    public static void setChainLimit(int limit) {
        put("chain.limit", Integer.toString(Math.max(1, Math.min(200, limit))));
    }

    /** 连锁不消耗耐久：整片只算一次损耗（原版挖的那一块）。 */
    public static boolean chainFreeDurability() {
        return bool("chain.freeDurability", false);
    }

    public static void setChainFreeDurability(boolean on) {
        put("chain.freeDurability", Boolean.toString(on));
    }


    // ------------------------------------------------------------ 纸娃娃

    /** 基岩版同款纸娃娃：屏幕角落一直站着一个自己。 */
    public static boolean dollEnabled() {
        return bool("doll", true);
    }

    public static void setDollEnabled(boolean on) {
        put("doll", Boolean.toString(on));
    }

    public static String dollPos() {
        return "right".equalsIgnoreCase(DATA.getProperty("doll.pos", "left")) ? "right" : "left";
    }

    public static void setDollPos(String pos) {
        put("doll.pos", "right".equalsIgnoreCase(pos) ? "right" : "left");
    }

    /** 0 = 小，1 = 中，2 = 大；对应到纸娃娃的高度（GUI 像素）。 */
    public static int dollSize() {
        try {
            return Math.max(0, Math.min(2, Integer.parseInt(DATA.getProperty("doll.size", "1").trim())));
        } catch (Throwable t) {
            return 1;
        }
    }

    public static void setDollSize(int size) {
        put("doll.size", Integer.toString(Math.max(0, Math.min(2, size))));
    }

    public static int dollHeight() {
        return switch (dollSize()) {
            case 0 -> 46;
            case 2 -> 74;
            default -> 60;
        };
    }

    public static String dollSizeLabel() {
        return switch (dollSize()) {
            case 0 -> "小";
            case 2 -> "大";
            default -> "中";
        };
    }

    // ------------------------------------------------------------ AI 对话

    /** OpenAI 兼容接口地址；留空时聊天里提示去设置。 */
    public static String aiBaseUrl() {
        return DATA.getProperty("ai.baseUrl", "").trim();
    }

    public static void setAiBaseUrl(String value) {
        put("ai.baseUrl", value == null ? "" : value.trim());
    }

    /** API Key；本地 Ollama 一类不校验 Key 的服务可以留空。 */
    public static String aiApiKey() {
        return DATA.getProperty("ai.apiKey", "").trim();
    }

    public static void setAiApiKey(String value) {
        put("ai.apiKey", value == null ? "" : value.trim());
    }

    public static String aiModel() {
        String model = DATA.getProperty("ai.model", "").trim();
        return model.isEmpty() ? "gpt-4o-mini" : model;
    }

    public static void setAiModel(String value) {
        put("ai.model", value == null ? "" : value.trim());
    }

    /** AI 回复里带 [[cmd:...]] 时，是否真的把指令发给服务器。 */
    public static boolean aiCommands() {
        return bool("ai.commands", true);
    }

    public static void setAiCommands(boolean enabled) {
        put("ai.commands", Boolean.toString(enabled));
    }

    /** AI 回复里带 [[say:...]] 时，是否替玩家把这句话发到当前服务器聊天栏。 */
    public static boolean aiChat() {
        return bool("ai.chat", true);
    }

    public static void setAiChat(boolean enabled) {
        put("ai.chat", Boolean.toString(enabled));
    }

    /** 额外的角色设定；留空就用内置的 Minecraft 助手提示词。 */
    public static String aiPersona() {
        return DATA.getProperty("ai.persona", "").trim();
    }

    public static void setAiPersona(String value) {
        put("ai.persona", value == null ? "" : value.trim());
    }

    // ------------------------------------------------------------ 底层

    private static boolean bool(String key, boolean def) {
        return !"false".equalsIgnoreCase(DATA.getProperty(key, Boolean.toString(def)));
    }

    private static void put(String key, String value) {
        DATA.setProperty(key, value);
        save();
    }

    private static void save() {
        if (file == null) return;
        try (OutputStreamWriter writer = new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8)) {
            DATA.store(writer, "Xiaolizi's Companion");
        } catch (Throwable ignored) {
        }
    }
}
