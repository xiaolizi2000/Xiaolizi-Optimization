package com.xiaolizi.companion;

/**
 * 主题：强调色 + 面板底色 + 毛玻璃不透明度。
 *
 * <p>三种来源：跟随启动器（默认，读启动器注入的主题色）、内置预设、自定义色值。
 * 数据存在 NeoForge 的客户端配置里（模组配置 → 视频），游戏内设置面板改的是同一份。</p>
 */
public final class Theme {

    public record Preset(String key, String label, int accent, String tone) {
    }

    public static final Preset[] PRESETS = {
            new Preset("mint", "薄荷", 0x2AD8A5, "forest"),
            new Preset("dopamine", "多巴胺绿", 0x1FC97A, "cool"),
            new Preset("lime", "青柠", 0xB8E62E, "forest"),
            new Preset("berry", "莓果", 0xFF6B9A, "violet"),
            new Preset("sky", "天青", 0x5AC8FA, "cool"),
            new Preset("graphite", "石墨", 0xC9D6D0, "cool"),
    };

    private Theme() {
    }

    // ------------------------------------------------------------ 读配置

    public static String mode() {
        try {
            String m = CompanionClientConfig.THEME.get();
            if ("preset".equalsIgnoreCase(m) || "custom".equalsIgnoreCase(m)) return m.toLowerCase();
        } catch (Throwable ignored) {
        }
        return "launcher";
    }

    public static Preset preset() {
        String key = "mint";
        try {
            key = CompanionClientConfig.PRESET.get();
        } catch (Throwable ignored) {
        }
        for (Preset p : PRESETS) {
            if (p.key().equalsIgnoreCase(key)) return p;
        }
        return PRESETS[0];
    }

    public static String customHex() {
        try {
            return CompanionClientConfig.ACCENT.get();
        } catch (Throwable ignored) {
            return "#1FC97A";
        }
    }

    public static String toneKey() {
        if ("preset".equals(mode())) return preset().tone();
        try {
            String t = CompanionClientConfig.TONE.get();
            if (t != null && !t.isBlank()) return t.toLowerCase();
        } catch (Throwable ignored) {
        }
        return "cool";
    }

    public static int glass() {
        try {
            return Math.max(20, Math.min(100, CompanionClientConfig.GLASS.get()));
        } catch (Throwable ignored) {
            return 66;
        }
    }

    /** 界面风格：modern 现代玻璃 / vanilla 原版 MC（直角、不模糊、绘制更省）。 */
    public static boolean vanillaStyle() {
        try {
            return "vanilla".equalsIgnoreCase(CompanionClientConfig.STYLE.get());
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static String styleLabel() {
        return vanillaStyle() ? "原版 MC" : "现代玻璃";
    }

    public static String toggleStyle() {
        try {
            CompanionClientConfig.STYLE.set(vanillaStyle() ? "modern" : "vanilla");
            CompanionClientConfig.SPEC.save();
        } catch (Throwable ignored) {
        }
        return styleLabel();
    }

    // ------------------------------------------------------------ 给界面用

    /** 主题自己指定的强调色；返回 0 表示"跟随启动器"。 */
    public static int accentOrZero() {
        String m = mode();
        if ("custom".equals(m)) return LauncherInfo.parseHex(customHex());
        if ("preset".equals(m)) return preset().accent();
        return 0;
    }

    /** 面板底色（不带 alpha）。 */
    public static int panelBody() {
        return switch (toneKey()) {
            case "forest" -> 0x0A1410;
            case "violet" -> 0x110C16;
            case "warm" -> 0x14100C;
            default -> 0x0B1113;
        };
    }

    /** 面板体不透明度，按百分比折算成 0..255。 */
    public static int panelAlpha() {
        return Math.round(255f * glass() / 100f);
    }

    public static String label() {
        return switch (mode()) {
            case "preset" -> "预设，" + preset().label();
            case "custom" -> "自定义 " + customHex().toUpperCase();
            default -> "启动器主题";
        };
    }

    /** 单击循环：启动器 → 六个预设 → 自定义（沿用当前色）。 */
    public static String cycle() {
        try {
            String m = mode();
            if ("launcher".equals(m)) {
                set("preset", "mint");
            } else if ("preset".equals(m)) {
                Preset cur = preset();
                int idx = 0;
                for (int i = 0; i < PRESETS.length; i++) {
                    if (PRESETS[i].key().equals(cur.key())) {
                        idx = i;
                        break;
                    }
                }
                if (idx + 1 >= PRESETS.length) {
                    set("custom", customHex());
                } else {
                    set("preset", PRESETS[idx + 1].key());
                }
            } else {
                set("launcher", "launcher");
            }
        } catch (Throwable ignored) {
        }
        return label();
    }

    private static void set(String value, String extra) {
        try {
            CompanionClientConfig.THEME.set(value);
            if ("preset".equals(value)) CompanionClientConfig.PRESET.set(extra);
            if ("custom".equals(value)) CompanionClientConfig.ACCENT.set(extra);
            CompanionClientConfig.SPEC.save();
        } catch (Throwable ignored) {
        }
    }
}

