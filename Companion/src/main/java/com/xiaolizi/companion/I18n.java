package com.xiaolizi.companion;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.PlainTextContents;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 运行期界面翻译。
 *
 * <p>这个模组的历史界面是直接用中文字符串画的，不能只靠原版 lang 文件。
 * 这里按「中文原文 → 目标语言」查表，配合 GuiGraphics / Font 的 mixin，
 * 在不改动每个界面的前提下把设置、面板、工具箱、音乐、地图等界面一起翻掉。
 * 表里没有的条目先回退英文，再回退中文，不会出现空字符串。</p>
 */
public final class I18n {

    public static final String AUTO = "auto";
    public static final String ZH_CN = "zh_cn";
    public static final String EN_US = "en_us";

    /** 设置页循环顺序；auto 放第一，固定语言按国际版顺序。 */
    private static final String[] CODES = {
            EN_US, "fr_fr", "it_it", "es_es", "ru_ru", "ko_kr", "ja_jp", "zh_hk", "zh_tw", ZH_CN
    };

    private static final String[] NAMES = {
            "English", "Français", "Italiano", "Español", "Русский", "한국어",
            "日本語", "繁體中文（中國香港）", "繁體中文（中國台灣）", "简体中文"
    };

    private static final String AUTO_NAME = "跟随游戏";
    private static final String[] CYCLE_CODES = {
            AUTO, EN_US, "fr_fr", "it_it", "es_es", "ru_ru", "ko_kr", "ja_jp", "zh_hk", "zh_tw", ZH_CN
    };
    private static final String[] CYCLE_NAMES = {
            AUTO_NAME, "English", "Français", "Italiano", "Español", "Русский", "한국어",
            "日本語", "繁體中文（中國香港）", "繁體中文（中國台灣）", "简体中文"
    };

    private static final Map<String, Map<String, String>> CACHE = new LinkedHashMap<>();
    private static Map<String, String> english;
    private static String lastLogged;
    /** 绘制歌曲名、玩家名、文件名这类“内容”时临时关闭翻译，避免把《晴天》画成 Sunny day。 */
    private static final ThreadLocal<Boolean> RAW = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private static final java.util.regex.Pattern P_LINE = java.util.regex.Pattern.compile("^第 (\\d+) 格$");
    private static final java.util.regex.Pattern P_NUM = java.util.regex.Pattern.compile("^([0-9]+(?:\\.[0-9]+)?) (格|块|首|项|个|件|分|条|次|点|种|组|档|秒|倍|区块)$");

    private I18n() {
    }

    /** 当前实际语言；auto 跟随游戏语言，游戏语言不在支持列表里时用英文。 */
    public static String code() {
        String raw = rawCode();
        String c;
        if (AUTO.equals(raw)) {
            try {
                Minecraft mc = Minecraft.getInstance();
                String game = mc == null ? "" : mc.getLanguageManager().getSelected();
                c = gameCode(game);
            } catch (Throwable ignored) {
                c = EN_US;
            }
        } else {
            c = supported(raw) ? raw : EN_US;
        }
        if (!c.equals(lastLogged)) {
            lastLogged = c;
            System.out.println("[xl-i18n] active " + c + " (config " + raw + ")");
        }
        return c;
    }

    public static String rawCode() {
        try {
            String v = CompanionClientConfig.LANGUAGE.get();
            return v == null || v.isBlank() ? AUTO : v.trim().toLowerCase(java.util.Locale.ROOT);
        } catch (Throwable ignored) {
            return AUTO;
        }
    }

    public static String langName() {
        String raw = rawCode();
        if (AUTO.equals(raw)) return tr(AUTO_NAME) + " · " + displayName(code());
        return displayName(code());
    }

    public static void cycle() {
        String raw = rawCode();
        int idx = 0;
        for (int i = 0; i < CYCLE_CODES.length; i++) if (CYCLE_CODES[i].equals(raw)) idx = i;
        String next = CYCLE_CODES[(idx + 1) % CYCLE_CODES.length];
        try {
            CompanionClientConfig.LANGUAGE.set(next);
            CompanionClientConfig.SPEC.save();
        } catch (Throwable ignored) {
        }
        CACHE.clear();
        english = null;
    }

    /** 动态内容（歌名、歌手、输入框里的歌名）绘制期间关掉自动翻译。 */
    public static void raw(boolean on) {
        RAW.set(on);
    }

    public static String tr(String s) {
        if (s == null || s.isEmpty() || s.length() > 500) return s;
        if (RAW.get()) return s;
        String c = code();
        if (ZH_CN.equals(c)) return s;
        Map<String, String> table = table(c);
        String hit = table.get(s);
        if (hit != null) return hit;

        java.util.regex.Matcher m = P_LINE.matcher(s);
        if (m.matches()) return fmt(c, "第 %s 格", m.group(1));
        m = P_NUM.matcher(s);
        if (m.matches()) return fmt(c, "%s " + m.group(2), m.group(1));

        if (!EN_US.equals(c)) {
            hit = english().get(s);
            if (hit != null) return hit;
        }
        return s;
    }

    /** 带变量的短句；没有对应词条时退回英文，再退回原文。 */
    public static String fmt(String c, String key, String value) {
        String pattern = table(c).get(key);
        if (pattern == null && !EN_US.equals(c)) pattern = english().get(key);
        if (pattern == null) return key.replace("%s", value);
        return pattern.replace("%s", value).replace("%1$s", value);
    }

    /** 只翻纯文本组件；带 siblings / 翻译键的组件原样返回。 */
    public static Component component(Component c) {
        if (c == null) return null;
        if (RAW.get()) return c;
        try {
            if (c.getContents() instanceof PlainTextContents plain) {
                String src = plain.text();
                String dst = tr(src);
                if (!dst.equals(src)) return Component.literal(dst).setStyle(c.getStyle());
            }
        } catch (Throwable ignored) {
        }
        return c;
    }

    private static String displayName(String c) {
        for (int i = 0; i < CODES.length; i++) if (CODES[i].equals(c)) return NAMES[i];
        return NAMES[NAMES.length - 1];
    }

    /** 游戏语言代码归一化：en_gb/fr_ca/es_mx 这类地区变体落到对应主语言。 */
    private static String gameCode(String game) {
        if (game == null || game.isBlank()) return EN_US;
        String g = game.trim().toLowerCase(java.util.Locale.ROOT);
        if (g.startsWith("en_")) return EN_US;
        if ("fr_ca".equals(g)) return "fr_fr";
        if (g.startsWith("es_")) return "es_es";
        if ("zh_hk".equals(g)) return "zh_hk";
        if ("zh_tw".equals(g) || "zh_hant".equals(g)) return "zh_tw";
        if ("zh_cn".equals(g) || "zh_hans".equals(g)) return ZH_CN;
        if (g.startsWith("ko_")) return "ko_kr";
        if (g.startsWith("ja_")) return "ja_jp";
        if (g.startsWith("ru_")) return "ru_ru";
        if (g.startsWith("it_")) return "it_it";
        return supported(g) ? g : EN_US;
    }

    private static boolean supported(String c) {
        if (c == null) return false;
        for (String s : CODES) if (s.equals(c)) return true;
        return false;
    }

    private static Map<String, String> english() {
        if (english == null) english = load(EN_US);
        return english;
    }

    private static Map<String, String> table(String c) {
        return CACHE.computeIfAbsent(c, I18n::load);
    }

    private static Map<String, String> load(String c) {
        Map<String, String> out = new LinkedHashMap<>();
        // 先读资源包标准 lang（物品、按键、配置项名），再读界面长句表；后者覆盖前者。
        readInto(out, "/assets/xiaolizicompanion/lang/" + c + ".json");
        readInto(out, "/assets/xiaolizicompanion/lang/ui_" + c + ".json");
        if (out.isEmpty()) System.out.println("[xl-i18n] empty " + c);
        return Map.copyOf(out);
    }

    private static void readInto(Map<String, String> out, String path) {
        InputStream in = I18n.class.getResourceAsStream(path);
        if (in == null) {
            System.out.println("[xl-i18n] missing " + path);
            return;
        }
        try (InputStreamReader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            JsonObject o = JsonParser.parseReader(r).getAsJsonObject();
            for (Map.Entry<String, JsonElement> e : o.entrySet()) {
                if (!e.getValue().isJsonPrimitive()) continue;
                String v = e.getValue().getAsString();
                if (!v.isBlank()) out.put(e.getKey(), v);
            }
            System.out.println("[xl-i18n] loaded " + path + " -> " + o.size());
        } catch (Throwable ignored) {
            System.out.println("[xl-i18n] broken " + path);
        }
    }
}
