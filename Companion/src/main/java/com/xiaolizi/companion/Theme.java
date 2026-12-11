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

    // ------------------------------------------------------------ 深浅色过渡

    /** iOS 系统绿（浅色模式下所有强调色都收束到这一支）。 */
    public static final int APPLE_GREEN = 0x34C759;
    private static final long MORPH_MS = 420L;

    private static volatile boolean targetLight;
    private static volatile boolean prepared;
    private static volatile long morphStart;
    private static volatile float morphFrom;

    private static void ensure() {
        if (prepared) return;
        synchronized (Theme.class) {
            if (prepared) return;
            boolean light = false;
            try {
                light = CompanionClientConfig.LIGHT.get();
            } catch (Throwable ignored) {
            }
            targetLight = light;
            morphFrom = light ? 1f : 0f;
            morphStart = 0L;
            prepared = true;
        }
    }

    /** 0 = 深色，1 = 浅色。切换时带 420ms 缓入缓出。 */
    public static float morph() {
        ensure();
        if (morphStart == 0L) return targetLight ? 1f : 0f;
        float raw = (System.nanoTime() - morphStart) / (MORPH_MS * 1_000_000f);
        if (raw >= 1f) {
            morphStart = 0L;
            morphFrom = targetLight ? 1f : 0f;
            return morphFrom;
        }
        float e = raw * raw * (3f - 2f * raw);
        return morphFrom + ((targetLight ? 1f : 0f) - morphFrom) * e;
    }

    /** 按当前过渡进度混一个深色/浅色色值，返回不透明 ARGB。 */
    public static int pick(int dark, int light) {
        return 0xFF000000 | Paint.mix(dark & 0xFFFFFF, light & 0xFFFFFF, morph());
    }

    /** 按当前过渡进度混两个 alpha。 */
    public static int mixAlpha(int dark, int light) {
        return (int) Math.round(dark + (light - dark) * morph());
    }

    /** 所有界面强调色都走这里：切到浅色时渐变到 iOS 绿，而不是硬切。 */
    public static int tintAccent(int argb) {
        float m = morph();
        int base = argb & 0xFFFFFF;
        if (m <= 0.001f) return 0xFF000000 | base;
        int green = APPLE_GREEN;
        return 0xFF000000 | Paint.mix(base, green, m);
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

    /** 浅色模式：只改 Xiaolizi 自己画的界面，原版与其他模组保持原样。 */
    public static boolean light() {
        ensure();
        return targetLight;
    }

    public static String lightLabel() {
        return light() ? "开" : "关";
    }

    public static String toggleLight() {
        ensure();
        float nowMorph = morph();
        morphFrom = nowMorph;
        targetLight = !targetLight;
        morphStart = System.nanoTime();
        try {
            CompanionClientConfig.LIGHT.set(targetLight);
            CompanionClientConfig.SPEC.save();
        } catch (Throwable ignored) {
        }
        return lightLabel();
    }

    /** 简洁模式：只筛设置列表，不改任何功能开关。 */
    public static boolean simple() {
        try {
            return CompanionClientConfig.SIMPLE.get();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static String simpleLabel() {
        return simple() ? "开" : "关";
    }

    public static String toggleSimple() {
        try {
            CompanionClientConfig.SIMPLE.set(!simple());
            CompanionClientConfig.SPEC.save();
        } catch (Throwable ignored) {
        }
        return simpleLabel();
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

    public static int panelBody() {
        int dark = switch (toneKey()) {
            case "forest" -> 0x0A1410;
            case "violet" -> 0x110C16;
            case "warm" -> 0x14100C;
            default -> 0x0B1113;
        };
        return pick(dark, 0xF7FAF8);
    }

    /** 面板体不透明度，按百分比折算成 0..255；浅色模式保底够实，字才看得清。 */
    public static int panelAlpha() {
        int dark = Math.round(255f * glass() / 100f);
        int light = Math.min(250, 205 + glass());
        return mixAlpha(dark, light);
    }

    // ------------------------------------------------------- 浅色 / 深色语义色

    /** 主文字：浅色下是墨绿黑，深色下是近白。 */
    public static int ink() {
        return pick(0xEAF3EF, 0x17211D);
    }

    /** 次级文字：说明、单位、时间码。 */
    public static int inkSoft() {
        return pick(0x8FA79E, 0x5B6C65);
    }

    /** 三级文字：占位提示、禁用项。 */
    public static int inkMuted() {
        return pick(0x607872, 0x7C8A84);
    }

    /** 细线 / 描边基色，调用方自己叠 alpha。 */
    public static int line() {
        return pick(0xFFFFFF, 0x17211D);
    }

    /** 输入框、轨道这类凹下去的底。 */
    public static int field() {
        return pick(0x0E1213, 0xE7EFEA);
    }

    /** 卡片 / 属性栏 / 时间线的软底。 */
    public static int surfaceSoft() {
        return pick(0x0B171B, 0xEFF4F1);
    }

    /** 弹窗、标题栏这种更实一层的底。 */
    public static int surfaceStrong() {
        return pick(0x081317, 0xFFFFFF);
    }

    /** 普通按钮底。 */
    public static int button() {
        return pick(0x203035, 0xE3ECE7);
    }

    /** 悬停 / 选中的浅强调底。 */
    public static int accentWash(int accent, int alpha) {
        return Paint.withAlpha(accent, mixAlpha(alpha, Math.min(255, alpha + 10)));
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

