package com.xiaolizi.companion;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 中文 → 原版指令的「逐词词典」。
 *
 * <p>输入 {@code #给予 @s 钻石 64} 时，只按空格把词一个个查词典：
 * {@code 给予→give}、{@code 钻石→minecraft:diamond}，数字/选择器/NBT 原样保留，
 * 最后拼成 {@code /give @s minecraft:diamond 64} 发给服务端。</p>
 *
 * <p>词典文件是 {@code config/zh-words.json}；命令名、物品/实体的中文名
 * 另外从当前语言注册表补进来，所以换语言包也能跟着变。</p>
 */
public final class ChineseWords {

    private static final Logger LOG = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Object LOCK = new Object();

    public record Word(String zh, String en) {
    }

    public record Result(String body, List<String> unknown) {
        public boolean ok() {
            return unknown.isEmpty() && body != null && !body.isBlank();
        }
    }

    private static volatile List<Word> CUSTOM = List.of();
    private static volatile Map<String, String> CUSTOM_MAP = Map.of();
    private static volatile String pathText = "(未加载)";
    private static volatile boolean loaded;

    private ChineseWords() {
    }

    // ------------------------------------------------------------ 词典文件

    private static File file() {
        Minecraft mc = Minecraft.getInstance();
        return new File(new File(mc.gameDirectory, "config"), "zh-words.json");
    }

    private static List<Word> defaults() {
        List<Word> l = new ArrayList<>();
        // 先把所有原版指令名（CommandHints 的短名表）收进来，保证 / 里有的指令
        // 在 # 里都能用中文打出来。
        for (Map.Entry<String, String> e : CommandHints.commandAliases().entrySet()) {
            l.add(new Word(e.getValue(), e.getKey()));
        }
        // 再补同义词、子命令和常用参数词。
        String[][] w = {
                {"设置", "set"}, {"添加", "add"}, {"给予", "give"}, {"给", "give"}, {"给我", "give"}, {"杀死", "kill"},
                {"生成", "summon"}, {"传送", "teleport"}, {"清除", "clear"}, {"清空", "clear"},
                {"查询", "query"}, {"获取", "get"}, {"列出", "list"}, {"重载", "reload"},
                {"保存", "save"}, {"开启", "true"}, {"关闭", "false"},
                {"白天", "day"}, {"中午", "noon"}, {"夜晚", "night"}, {"午夜", "midnight"},
                {"晴天", "clear"}, {"下雨", "rain"}, {"雷雨", "thunder"},
                {"创造", "creative"}, {"生存", "survival"}, {"冒险", "adventure"},
                {"旁观", "spectator"}, {"和平", "peaceful"}, {"普通", "normal"}, {"困难", "hard"},
                {"所有玩家", "@a"}, {"自己", "@s"}, {"最近玩家", "@p"}, {"随机玩家", "@r"},
                {"所有实体", "@e"}, {"玩家", "player"}, {"实体", "entity"},
                {"方块", "block"}, {"物品", "item"}, {"数量", "count"},
                {"等级", "levels"}, {"秒", "seconds"}, {"分钟", "minutes"}, {"小时", "hours"},
                {"主手", "mainhand"}, {"副手", "offhand"}, {"头顶", "head"},
                {"执行", "execute"}, {"作为", "as"}, {"位于", "at"}, {"如果", "if"},
                {"除非", "unless"}, {"存储", "store"}, {"结果", "result"}, {"成功", "success"},
                {"分数", "score"}, {"标签", "tag"}, {"队伍", "team"}, {"区域", "area"},
                {"复制", "clone"}, {"填充", "fill"}, {"放置", "place"}, {"定位", "locate"},
                {"结构", "structure"}, {"生物群系", "biome"}, {"经验", "experience"},
                {"状态效果", "effect"}, {"附魔", "enchant"}, {"游戏模式", "gamemode"},
                {"难度", "difficulty"}, {"时间", "time"}, {"天气", "weather"},
                {"游戏规则", "gamerule"}, {"计分板", "scoreboard"}, {"标题", "title"},
                {"声音", "sound"}, {"粒子", "particle"}, {"属性", "attribute"},
                {"战利品", "loot"}, {"配方", "recipe"}, {"进度", "advancement"},
                {"世界边界", "worldborder"}, {"出生点", "spawnpoint"}, {"种子", "seed"},

                // ---- 所有原版指令的中文短名 / 同义词 ----
                {"成就", "advancement"}, {"进度", "advancement"}, {"属性", "attribute"},
                {"封禁", "ban"}, {"封IP", "ban-ip"}, {"封禁名单", "banlist"}, {"Boss栏", "bossbar"},
                {"清背包", "clear"}, {"清空背包", "clear"}, {"复制区域", "clone"},
                {"伤害", "damage"}, {"造成伤害", "damage"}, {"数据", "data"}, {"数据包", "datapack"},
                {"调试", "debug"}, {"默认模式", "defaultgamemode"}, {"取消管理", "deop"},
                {"难度", "difficulty"}, {"效果", "effect"}, {"状态效果", "effect"}, {"附魔", "enchant"},
                {"执行", "execute"}, {"经验", "experience"}, {"填充", "fill"}, {"群系填充", "fillbiome"},
                {"强加载", "forceload"}, {"函数", "function"}, {"模式", "gamemode"}, {"游戏模式", "gamemode"},
                {"规则", "gamerule"}, {"游戏规则", "gamerule"}, {"给", "give"}, {"给予", "give"},
                {"帮助", "help"}, {"物品", "item"}, {"踢人", "kick"}, {"杀死", "kill"}, {"玩家列表", "list"},
                {"定位", "locate"}, {"战利品", "loot"}, {"动作", "me"}, {"私聊", "msg"}, {"给管理", "op"},
                {"解封", "pardon"}, {"解IP封", "pardon-ip"}, {"粒子", "particle"}, {"性能", "perf"},
                {"放置", "place"}, {"播放声音", "playsound"}, {"性能报告", "profile"}, {"开房", "publish"},
                {"随机", "random"}, {"配方", "recipe"}, {"重载", "reload"}, {"返回", "return"},
                {"骑乘", "ride"}, {"旋转", "rotate"}, {"存档", "save-all"}, {"关自动存档", "save-off"},
                {"开自动存档", "save-on"}, {"广播", "say"}, {"定时", "schedule"}, {"计分板", "scoreboard"},
                {"种子", "seed"}, {"放方块", "setblock"}, {"挂机踢人", "setidletimeout"},
                {"设世界出生点", "setworldspawn"}, {"设出生点", "setworldspawn"},
                {"设重生点", "spawnpoint"}, {"旁观", "spectate"}, {"分散玩家", "spreadplayers"},
                {"关服", "stop"}, {"停声音", "stopsound"}, {"生成", "summon"}, {"标签", "tag"},
                {"队伍", "team"}, {"队伍消息", "teammsg"}, {"传送", "teleport"}, {"私聊", "tell"},
                {"富文本", "tellraw"}, {"测试", "test"}, {"游戏刻", "tick"}, {"时间", "time"},
                {"标题", "title"}, {"转服", "transfer"}, {"触发器", "trigger"}, {"关房", "unpublish"},
                {"版本", "version"}, {"天气", "weather"}, {"白名单", "whitelist"}, {"世界边界", "worldborder"},
                {"经验", "xp"},

                // ---- 子命令 / 参数 ----
                {"目标", "objectives"}, {"玩家", "players"}, {"队伍", "teams"},
                {"添加", "add"}, {"移除", "remove"}, {"删除", "remove"}, {"清空", "clear"},
                {"列表", "list"}, {"查询", "query"}, {"读取", "get"}, {"获取", "get"},
                {"设置", "set"}, {"修改", "modify"}, {"合并", "merge"}, {"替换", "replace"},
                {"插入", "insert"}, {"生成", "spawn"}, {"发放", "grant"}, {"收回", "revoke"},
                {"启用", "enable"}, {"停用", "disable"}, {"重置", "reset"}, {"加入", "join"},
                {"离开", "leave"}, {"清空队伍", "empty"}, {"副标题", "subtitle"}, {"动作栏", "actionbar"},
                {"时长", "times"}, {"结构", "structure"}, {"生物群系", "biome"}, {"兴趣点", "poi"},
                {"数值", "value"}, {"掷骰", "roll"}, {"冻结", "freeze"}, {"步进", "step"},
                {"加速", "sprint"}, {"速率", "rate"}, {"解冻", "unfreeze"}, {"启动", "start"},
                {"停止", "stop"}, {"转储", "dump"}, {"刷新", "flush"}, {"运行", "run"},
                {"失败", "fail"}, {"骑上", "mount"}, {"下来", "dismount"}, {"中心", "center"},
                {"警告距离", "warning"}, {"边界伤害", "damage"}, {"缓冲区", "buffer"},
                {"破坏", "destroy"}, {"空心", "hollow"}, {"保留", "keep"}, {"轮廓", "outline"},
                {"主音量", "master"}, {"玩家音量", "player"}, {"方块音量", "block"},
                {"环境音量", "ambient"}, {"语音音量", "voice"}, {"作为", "as"}, {"位于", "at"},
                {"在维度", "in"}, {"定位到", "positioned"}, {"朝向", "facing"}, {"对齐", "align"},
                {"锚点", "anchored"}, {"如果", "if"}, {"除非", "unless"}, {"存储", "store"},
                {"结果", "result"}, {"成功", "success"}, {"IP列表", "ips"}, {"UUID", "uuids"},
                {"全部测试", "runthese"}, {"失败测试", "runfailed"}, {"清全部测试", "clearall"},
                {"清本测试", "clearthat"}, {"清这些测试", "clearthese"}, {"基础值", "base"},
                {"修饰符", "modifier"}, {"全部", "all"}, {"实体", "entity"}, {"方块", "block"},
                {"存储源", "storage"}, {"从", "from"}, {"到", "to"}, {"使用", "using"},
                {"多个", "multiple"}, {"顺序", "sequence"}, {"最近", "nearest"}, {"随机", "random"},
                {"世界", "world"}, {"服务器", "server"}, {"上下文", "context"}, {"来源", "source"},
                {"目标实体", "target"}, {"开", "on"}, {"关", "off"}, {"是", "true"}, {"否", "false"},
                {"简单", "easy"}, {"普通", "normal"}, {"困难", "hard"}, {"和平", "peaceful"},
                {"白天", "day"}, {"中午", "noon"}, {"夜晚", "night"}, {"午夜", "midnight"},
                {"晴天", "clear"}, {"下雨", "rain"}, {"雷雨", "thunder"},
                {"创造", "creative"}, {"生存", "survival"}, {"冒险", "adventure"}, {"旁观", "spectator"},
                {"主手", "mainhand"}, {"副手", "offhand"}, {"头顶", "head"}, {"胸甲", "chest"},
                {"护腿", "legs"}, {"靴子", "feet"}, {"等级", "levels"}, {"点数", "points"},
                {"秒", "seconds"}, {"分钟", "minutes"}, {"小时", "hours"}, {"天", "days"},

                // 同义但对应不同根指令的写法，避免短名重复后只剩一个。
                {"传送到", "tp"}, {"告诉", "tell"}, {"私信", "w"}, {"给经验", "xp"},
                {"队伍私聊", "tm"}, {"旁观实体", "spectate"}
        };
        for (String[] p : w) l.add(new Word(p[0], p[1]));
        // 同一个词在指令名和参数里意思不同：首个词由 translateFirst 优先按
        // 指令名解释；这里把它固定成 /time query 的参数 gametime。
        for (int i = 0; i < l.size(); i++) {
            if ("游戏刻".equals(l.get(i).zh())) l.set(i, new Word("游戏刻", "gametime"));
        }
        return l;
    }

    private static void writeDefault(File f) throws java.io.IOException {
        save(f, defaults());
    }

    private static void save(File f, List<Word> words) throws java.io.IOException {
        JsonObject root = new JsonObject();
        root.addProperty("说明", "中文词 → 原版指令片段。只按空格逐词翻译；数字、@选择器、~坐标、NBT 原样保留。");
        JsonArray arr = new JsonArray();
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        for (Word w : words) {
            if (!seen.add(w.zh())) continue;
            JsonObject o = new JsonObject();
            o.addProperty("zh", w.zh());
            o.addProperty("en", w.en());
            arr.add(o);
        }
        root.add("words", arr);
        File parent = f.getParentFile();
        if (parent != null) Files.createDirectories(parent.toPath());
        Files.writeString(f.toPath(), GSON.toJson(root), StandardCharsets.UTF_8);
    }

    public static int reload() {
        synchronized (LOCK) {
            File f = file();
            try {
                if (!f.isFile()) writeDefault(f);
                JsonElement parsed = JsonParser.parseString(Files.readString(f.toPath(), StandardCharsets.UTF_8));
                if (!parsed.isJsonObject()) throw new IllegalArgumentException("root must be an object");
                JsonObject root = parsed.getAsJsonObject();
                JsonElement words = root.get("words");
                if (words == null || !words.isJsonArray()) throw new IllegalArgumentException("words must be an array");
                List<Word> list = new ArrayList<>();
                Map<String, String> map = new LinkedHashMap<>();
                boolean repaired = false;
                for (JsonElement el : words.getAsJsonArray()) {
                    if (!el.isJsonObject()) continue;
                    JsonObject o = el.getAsJsonObject();
                    String zh = str(o, "zh");
                    String en = str(o, "en");
                    if (zh == null || zh.isBlank() || en == null || en.isBlank()) continue;
                    Word w = new Word(zh.trim(), en.trim());
                    if ("游戏刻".equals(w.zh()) && !"gametime".equals(w.en())) {
                        w = new Word("游戏刻", "gametime");
                        repaired = true;
                    }
                    list.add(w);
                    map.putIfAbsent(w.zh(), w.en());
                }
                if (list.isEmpty()) throw new IllegalStateException("words 为空");
                // 配置里已有的词优先；新版本新增的原版指令词自动补进来，
                // 这样老配置不用删也能拿到"全部指令"。
                boolean changed = repaired;
                for (Word d : defaults()) {
                    if (map.containsKey(d.zh())) continue;
                    list.add(d);
                    map.put(d.zh(), d.en());
                    changed = true;
                }
                if (changed) {
                    try {
                        save(f, list);
                    } catch (Throwable t) {
                        LOG.warn("[xl-zh] 词典合并回写失败：{}", t.toString());
                    }
                }
                CUSTOM = List.copyOf(list);
                CUSTOM_MAP = Map.copyOf(map);
                pathText = f.getAbsolutePath();
                loaded = true;
                LOG.info("[xl-zh] 逐词词典已载入：{} 条，{}", list.size(), pathText);
                return list.size();
            } catch (Throwable t) {
                LOG.warn("[xl-zh] 逐词词典载入失败：{}", t.toString());
                if (!loaded) {
                    List<Word> list = defaults();
                    Map<String, String> map = new LinkedHashMap<>();
                    for (Word w : list) map.putIfAbsent(w.zh(), w.en());
                    CUSTOM = List.copyOf(list);
                    CUSTOM_MAP = Map.copyOf(map);
                    pathText = f.getAbsolutePath();
                    loaded = true;
                }
                return -1;
            }
        }
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }

    public static void ensureLoaded() {
        if (!loaded) reload();
    }

    public static String path() {
        return pathText;
    }

    // ------------------------------------------------------------ 逐词翻译

    public static Result translate(String raw) {
        ensureLoaded();
        String text = raw == null ? "" : raw.trim();
        while (text.startsWith("/")) text = text.substring(1).trim();
        if (text.isEmpty()) return new Result("", List.of());

        List<String> tokens = split(text);
        List<String> out = new ArrayList<>(tokens.size());
        List<String> unknown = new ArrayList<>();
        for (int i = 0; i < tokens.size(); i++) {
            // 首个词优先按指令名解释：#旁观 @e 是 spectate，
            // 而 #游戏模式 旁观 里的“旁观”才当参数 spectator。
            String en = i == 0 ? translateFirst(tokens.get(i)) : translateToken(tokens.get(i));
            if (en == null) {
                unknown.add(tokens.get(i));
            } else {
                out.add(en);
            }
        }
        if (!unknown.isEmpty()) return new Result(String.join(" ", out), List.copyOf(unknown));
        return new Result(String.join(" ", out), List.of());
    }

    private static String translateFirst(String token) {
        String t = token.trim();
        if (t.isEmpty()) return null;
        String cmd = CommandHints.commandOf(t);
        if (cmd != null) return cmd;
        return translateToken(t);
    }

    private static String translateToken(String token) {
        String t = token.trim();
        if (t.isEmpty()) return null;
        String hit = CUSTOM_MAP.get(t);
        if (hit != null) return hit;

        // 命令名（give / kill / time ...）走短名表。
        String cmd = CommandHints.commandOf(t);
        if (cmd != null) return cmd;

        // 物品 / 实体中文名 → 注册表 ID。
        String item = CommandHints.itemIdOf(t);
        if (item != null) return "minecraft:" + item;
        String entity = CommandHints.entityIdOf(t);
        if (entity != null) return "minecraft:" + entity;

        // 已经是英文 / 数字 / 选择器 / 坐标 / NBT / 引号串：原样保留。
        if (isLiteral(t)) return t;

        // 中文后面紧跟数字（钻石64）也尽量拆开。
        for (Map.Entry<String, String> e : CUSTOM_MAP.entrySet()) {
            String zh = e.getKey();
            if (zh.length() > 1 && t.startsWith(zh) && isLiteral(t.substring(zh.length()))) {
                return e.getValue() + t.substring(zh.length());
            }
        }
        return null;
    }

    private static boolean isLiteral(String t) {
        if (t.isEmpty()) return false;
        char c = t.charAt(0);
        if (c == '@' || c == '~' || c == '^' || c == '"' || c == '{' || c == '['
                || c == '-' || c == '+' || c == '.' || Character.isDigit(c)) return true;
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            if (ch > 0x7F) return false;
        }
        return true;
    }

    /** 按空格切词；引号里的空格和 NBT 里的空格不切。 */
    private static List<String> split(String text) {
        List<String> out = new ArrayList<>();
        StringBuilder b = new StringBuilder();
        boolean quote = false;
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') quote = !quote;
            if (!quote) {
                if (c == '{' || c == '[') depth++;
                else if (c == '}' || c == ']') depth = Math.max(0, depth - 1);
            }
            if (!quote && depth == 0 && Character.isWhitespace(c)) {
                if (b.length() > 0) {
                    out.add(b.toString());
                    b.setLength(0);
                }
            } else {
                b.append(c);
            }
        }
        if (b.length() > 0) out.add(b.toString());
        return out;
    }

    // ------------------------------------------------------------ 补全 / 候选

    /** 以 prefix 开头的中文词，最多 limit 条；命令名、物品、实体都算。 */
    public static List<Word> candidates(String prefix, int limit) {
        ensureLoaded();
        String p = prefix == null ? "" : prefix.trim();
        Set<String> seen = new LinkedHashSet<>();
        List<Word> out = new ArrayList<>();
        for (Word w : CUSTOM) {
            if ((p.isEmpty() || w.zh().startsWith(p)) && seen.add(w.zh())) out.add(w);
        }
        for (Map.Entry<String, String> e : CommandHints.commandAliases().entrySet()) {
            String zh = e.getValue();
            if ((p.isEmpty() || zh.startsWith(p)) && seen.add(zh)) {
                out.add(new Word(zh, e.getKey()));
            }
        }
        for (String zh : CommandHints.itemNames()) {
            if ((p.isEmpty() || zh.startsWith(p)) && seen.add(zh)) {
                out.add(new Word(zh, "minecraft:" + CommandHints.itemIdOf(zh)));
            }
        }
        for (String zh : CommandHints.entityNames()) {
            if ((p.isEmpty() || zh.startsWith(p)) && seen.add(zh)) {
                out.add(new Word(zh, "minecraft:" + CommandHints.entityIdOf(zh)));
            }
        }
        // 短的、和输入完全一样的排前面：钻 → 钻石，而不是钻石矿石。
        out.sort(java.util.Comparator
                .comparingInt((Word w) -> w.zh().equals(p) ? 0 : 1)
                .thenComparingInt(w -> w.zh().length())
                .thenComparing(Word::zh));
        if (out.size() > limit) return new ArrayList<>(out.subList(0, limit));
        return out;
    }
}
