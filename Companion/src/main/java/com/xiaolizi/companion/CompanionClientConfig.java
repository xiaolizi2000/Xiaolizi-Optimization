package com.xiaolizi.companion;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * NeoForge 自带的模组配置（客户端）。
 *
 * <p>「模组列表 → Xiaolizi's Companion → 配置」打开的就是这份；主题、界面风格、
 * 渲染范围、音乐全在「视频」页里，改完点完成即时生效，不用重启。
 * 游戏内设置面板改的是同一份数据，两边永远同步。</p>
 */
public final class CompanionClientConfig {

    public static final ModConfigSpec SPEC;

    public static final ModConfigSpec.ConfigValue<String> THEME;
    public static final ModConfigSpec.ConfigValue<String> PRESET;
    public static final ModConfigSpec.ConfigValue<String> ACCENT;
    public static final ModConfigSpec.ConfigValue<String> TONE;
    public static final ModConfigSpec.IntValue GLASS;
    public static final ModConfigSpec.ConfigValue<String> STYLE;
    public static final ModConfigSpec.IntValue RENDER_RANGE;
    public static final ModConfigSpec.BooleanValue EXTREME;
    public static final ModConfigSpec.BooleanValue SUPER_EXTREME;
    public static final ModConfigSpec.ConfigValue<String> LANGUAGE;
    public static final ModConfigSpec.DoubleValue GAMMA;
    public static final ModConfigSpec.BooleanValue MUSIC;
    public static final ModConfigSpec.IntValue MUSIC_VOLUME;
    public static final ModConfigSpec.ConfigValue<String> MUSIC_FOLDER;
    public static final ModConfigSpec.IntValue MUSIC_CARD_SECONDS;
    public static final ModConfigSpec.DoubleValue MUSIC_CARD_ANIM;
    public static final ModConfigSpec.BooleanValue MUSIC_FLAT;
    public static final ModConfigSpec.BooleanValue MUSIC_DUCK;
    public static final ModConfigSpec.ConfigValue<String> MUSIC_LOOP;
    public static final ModConfigSpec.BooleanValue MUSIC_DEEP;
    public static final ModConfigSpec.BooleanValue MOD_CAPTION;
    public static final ModConfigSpec.IntValue LYRIC_X;
    public static final ModConfigSpec.IntValue LYRIC_Y;
    public static final ModConfigSpec.IntValue HUD_LYRIC_Y;
    public static final ModConfigSpec.DoubleValue LYRIC_SCALE;
    public static final ModConfigSpec.BooleanValue LIGHT;
    public static final ModConfigSpec.BooleanValue SIMPLE;
    public static final ModConfigSpec.ConfigValue<String> TITLE_BACKGROUND;
    public static final ModConfigSpec.IntValue TITLE_DIM;
    public static final ModConfigSpec.BooleanValue TITLE_GLASS_BUTTONS;
    public static final ModConfigSpec.IntValue TITLE_GLASS_OPACITY;
    public static final ModConfigSpec.IntValue UI_RADIUS;
    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.comment("视频 / 界面").push("video");
        LIGHT = b.comment("浅色模式：所有 Xiaolizi 自己的界面改成浅色底、深色字；不碰原版和其他模组的界面")
                .define("light", false);
        SIMPLE = b.comment("简洁模式：设置页只留常用项，把标题背景、歌词微调、纸娃娃细节这些收起来；功能本身仍然可用")
                .define("simple", false);
        LANGUAGE = b.comment("界面语言：auto 跟随游戏语言；也可固定为 en_us / fr_fr / it_it / es_es / ru_ru / ko_kr / ja_jp / zh_hk / zh_tw / zh_cn")
                .define("language", "auto");
        THEME = b.comment("主题来源：launcher 跟随启动器 / preset 内置预设 / custom 自定义")
                .define("theme", "launcher");
        PRESET = b.comment("内置预设：mint 薄荷 / dopamine 多巴胺绿 / lime 青柠 / berry 莓果 / sky 天青 / graphite 石墨")
                .define("preset", "mint");
        ACCENT = b.comment("自定义强调色，格式 #RRGGBB")
                .define("accent", "#1FC97A");
        TONE = b.comment("面板底色：cool 冷灰 / forest 墨绿 / violet 夜紫 / warm 暖棕")
                .define("tone", "cool");
        GLASS = b.comment("毛玻璃不透明度（百分比，越大越实）")
                .defineInRange("glass", 66, 20, 100);
        STYLE = b.comment("界面风格：modern 现代玻璃 / vanilla 原版 MC（直角、不模糊、更省）")
                .define("style", "modern");
        RENDER_RANGE = b.comment("只渲染玩家周围多少格内的实体、方块实体和粒子；0 = 关闭，用原版设置")
                .defineInRange("renderRange", 0, 0, 256);
        EXTREME = b.comment("极限降载：关掉环境光遮蔽、实体阴影、云、雾化、屏幕特效和 mipmap，"
                + "视距压到 4 区块；退出世界或关掉开关自动还原")
                .define("extreme", false);
        SUPER_EXTREME = b.comment("超高速：原版画质全部压到合法下限（视距 2、模拟距离 5、粒子最少、"
                + "云/阴影/AO/特效全关、mipmap 0、纹理过滤关闭），并先把 Sodium、Sodium Extra、"
                + "EntityCulling、ImmediatelyFast、MoreCulling、BadOptimizations、Distant Horizons、"
                + "LambDynamicLights、EMF/ETF、OptimizeCore 的配置备份后改成最低档；"
                + "模组配置重启游戏后生效，关掉开关会还原")
                .define("superExtreme", false);
        GAMMA = b.comment("伽马值（亮度）：0 全黑，1 最亮；拖动滑条即时生效")
                .defineInRange("gamma", 1.0, 0.0, 1.0);
        b.pop();
        b.comment("音乐").push("music");
        MUSIC = b.comment("游戏内播放音乐（xiaolizi/music 文件夹里的 mp3）").define("enabled", true);
        MUSIC_VOLUME = b.comment("音量（百分比）").defineInRange("volume", 70, 0, 100);
        MUSIC_FOLDER = b.comment("音乐文件夹：默认是 .minecraft/xiaolizi/music；也可设相对路径或绝对路径（mp3 与同名 lrc 放一起）")
                .define("folder", "xiaolizi/music");
        MUSIC_CARD_SECONDS = b.comment("主菜单唱片卡停留秒数：到点向右收起，底部小条从下方滑入；0 = 不收起")
                .defineInRange("cardSeconds", 5, 0, 120);
        MUSIC_CARD_ANIM = b.comment("卡片动画时长（秒）：大卡片滑入滑出、小条滑上来各用多久；越大越慢越柔")
                .defineInRange("cardAnim", 0.9, 0.2, 6.0);
        MUSIC_FLAT = b.comment("用扁平播放条（底部一条）代替大卡片")
                .define("flatBar", true);
        MUSIC_DUCK = b.comment("放本地音乐时压低原版音乐与唱片机音量，停下后自动还原")
                .define("duckVanilla", true);
        MUSIC_LOOP = b.comment("播放模式：list 列表循环 / single 单曲循环 / off 播完就停")
                .define("loop", "list");
        MUSIC_DEEP = b.comment("连子文件夹一起收进曲库；关着就只收音乐文件夹这一层的 mp3")
                .define("deepScan", false);
        MOD_CAPTION = b.comment("模组隐藏式字幕：本地音乐在放时，在「正在播放」下面用原版字幕的样式显示一句歌词，"
                + "同时把原版隐藏式字幕暂时关掉，省得两边打架")
                .define("modCaption", true);
        LYRIC_X = b.comment("标题界面歌词的横向位置（屏幕宽度百分比；默认 76 = 右侧）；直接拖歌词也会写这里")
                .defineInRange("lyricX", 76, 5, 95);
        LYRIC_Y = b.comment("标题界面歌词的纵向位置（屏幕高度百分比）")
                .defineInRange("lyricY", 54, 10, 95);
        HUD_LYRIC_Y = b.comment("世界内歌词的纵向位置（屏幕高度百分比）")
                .defineInRange("hudLyricY", 66, 20, 92);
        LYRIC_SCALE = b.comment("歌词字号倍数：1.15 小 / 1.45 中 / 1.75 大")
                .defineInRange("lyricScale", 1.45, 1.0, 2.4);
        TITLE_BACKGROUND = b.comment("标题界面自定义背景文件：PNG/JPG 图片或 MP4 视频；留空使用原版背景")
                .define("titleBackground", "");
        TITLE_DIM = b.comment("标题背景暗色遮罩：0 = 不压暗，数值越大字越清楚")
                .defineInRange("titleDim", 48, 0, 120);
        TITLE_GLASS_BUTTONS = b.comment("标题界面按钮使用半透明毛玻璃样式")
                .define("titleGlassButtons", true);
        TITLE_GLASS_OPACITY = b.comment("标题界面毛玻璃浓度（百分比，越大越实）")
                .defineInRange("titleGlassOpacity", 64, 20, 95);
        UI_RADIUS = b.comment("所有 Xiaolizi 面板的圆角半径（0 = 直角，18 = 默认）")
                .defineInRange("uiRadius", 18, 0, 24);
        b.pop();
        SPEC = b.build();
    }

    private CompanionClientConfig() {
    }
}
