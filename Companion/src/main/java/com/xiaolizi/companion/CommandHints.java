package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 基岩版中文指令那种玩法：打 / 就出「中文 - 英文」候选，中文直接说人话也能执行，英文打错自动改。
 *
 * <ul>
 *   <li>候选：聊天框里以 / 开头时，在输入框上方列「成就 - advancement」，最多 8 条，点一下就补全。</li>
 *   <li>人话：{@code 杀死 末影龙} → {@code /kill @e[type=minecraft:ender_dragon]}；
 *       {@code 生成 僵尸}、{@code 给我 钻石 64} 同理。</li>
 *   <li>纠错：{@code /kill @e[type=ender_dragen]} 会把实体 ID 改成 ender_dragon，
 *       指令名打错（{@code /gif}）也会改成 give。</li>
 * </ul>
 *
 * <p>中文名不硬编码：实体/物品的中文名直接从当前语言的注册表读，所以换语言包也跟着变。</p>
 */
public final class CommandHints {

    /** 指令名 → 两三个字的中文短名，候选里只显示短名（长的说明留给「指令大全」）。 */
    private static final Map<String, String> SHORT = new LinkedHashMap<>();

    private static final List<String[]> ROWS = new ArrayList<>();
    private static ChatScreen lastChat;
    private static int rowX;
    private static int rowY;
    private static int rowW;
    private static final int ROW_H = 12;

    private static Map<String, String> zhToEntity;
    private static Set<String> entityIds;
    private static Map<String, String> zhToItem;
    private static Set<String> itemIds;
    private static boolean built;

    static {
        SHORT.put("advancement", "成就");
        SHORT.put("attribute", "属性");
        SHORT.put("ban", "封禁");
        SHORT.put("ban-ip", "封IP");
        SHORT.put("banlist", "封禁名单");
        SHORT.put("bossbar", "Boss栏");
        SHORT.put("clear", "清背包");
        SHORT.put("clone", "复制区域");
        SHORT.put("damage", "造成伤害");
        SHORT.put("data", "数据");
        SHORT.put("datapack", "数据包");
        SHORT.put("debug", "调试");
        SHORT.put("defaultgamemode", "默认模式");
        SHORT.put("deop", "取消管理");
        SHORT.put("difficulty", "难度");
        SHORT.put("effect", "状态效果");
        SHORT.put("enchant", "附魔");
        SHORT.put("execute", "条件执行");
        SHORT.put("experience", "经验");
        SHORT.put("fill", "填充");
        SHORT.put("fillbiome", "群系填充");
        SHORT.put("forceload", "强加载");
        SHORT.put("function", "函数");
        SHORT.put("gamemode", "游戏模式");
        SHORT.put("gamerule", "游戏规则");
        SHORT.put("give", "给予");
        SHORT.put("help", "帮助");
        SHORT.put("item", "物品");
        SHORT.put("jfr", "JFR");
        SHORT.put("kick", "踢人");
        SHORT.put("kill", "杀死");
        SHORT.put("list", "玩家列表");
        SHORT.put("locate", "定位");
        SHORT.put("loot", "战利品");
        SHORT.put("me", "动作");
        SHORT.put("msg", "私聊");
        SHORT.put("op", "给管理");
        SHORT.put("pardon", "解封");
        SHORT.put("pardon-ip", "解IP封");
        SHORT.put("particle", "粒子");
        SHORT.put("perf", "性能");
        SHORT.put("place", "放置");
        SHORT.put("playsound", "播放声音");
        SHORT.put("profile", "性能报告");
        SHORT.put("publish", "开房");
        SHORT.put("random", "随机");
        SHORT.put("recipe", "配方");
        SHORT.put("reload", "重载");
        SHORT.put("return", "返回");
        SHORT.put("ride", "骑乘");
        SHORT.put("rotate", "旋转");
        SHORT.put("save-all", "存档");
        SHORT.put("save-off", "关自动存档");
        SHORT.put("save-on", "开自动存档");
        SHORT.put("say", "广播");
        SHORT.put("schedule", "定时");
        SHORT.put("scoreboard", "计分板");
        SHORT.put("seed", "种子");
        SHORT.put("setblock", "放方块");
        SHORT.put("setidletimeout", "挂机踢人");
        SHORT.put("setworldspawn", "设出生点");
        SHORT.put("spawnpoint", "设重生点");
        SHORT.put("spectate", "旁观");
        SHORT.put("spreadplayers", "分散玩家");
        SHORT.put("stop", "关服");
        SHORT.put("stopsound", "停声音");
        SHORT.put("summon", "生成");
        SHORT.put("tag", "标签");
        SHORT.put("team", "队伍");
        SHORT.put("teammsg", "队伍消息");
        SHORT.put("teleport", "传送");
        SHORT.put("tell", "私聊");
        SHORT.put("tellraw", "富文本");
        SHORT.put("test", "测试");
        SHORT.put("tick", "游戏刻");
        SHORT.put("time", "时间");
        SHORT.put("title", "标题");
        SHORT.put("tm", "队伍消息");
        SHORT.put("tp", "传送");
        SHORT.put("transfer", "转服");
        SHORT.put("trigger", "触发器");
        SHORT.put("unpublish", "关房");
        SHORT.put("version", "版本");
        SHORT.put("w", "私聊");
        SHORT.put("weather", "天气");
        SHORT.put("whitelist", "白名单");
        SHORT.put("worldborder", "世界边界");
        SHORT.put("xp", "经验");
    }

    private CommandHints() {
    }

    // ------------------------------------------------------------ 索引

    private static void build() {
        if (built) return;
        built = true;
        zhToEntity = new HashMap<>();
        entityIds = new TreeSet<>();
        zhToItem = new HashMap<>();
        itemIds = new TreeSet<>();
        try {
            for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
                var key = BuiltInRegistries.ENTITY_TYPE.getKey(type);
                if (key == null) continue;
                entityIds.add(key.getPath());
                String zh = type.getDescription().getString();
                if (zh != null && !zh.isBlank()) zhToEntity.putIfAbsent(zh.replace(" ", ""), key.getPath());
            }
        } catch (Throwable ignored) {
        }
        try {
            for (Item item : BuiltInRegistries.ITEM) {
                var key = BuiltInRegistries.ITEM.getKey(item);
                if (key == null) continue;
                itemIds.add(key.getPath());
                String zh = new ItemStack(item).getHoverName().getString();
                if (zh != null && !zh.isBlank() && !zh.startsWith("item.") && !zh.startsWith("block.")) {
                    zhToItem.putIfAbsent(zh.replace(" ", ""), key.getPath());
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /** 当前能用的指令名：服务器下发的那份，取不到就用短名表。 */
    private static Set<String> commandNames() {
        Set<String> out = new LinkedHashSet<>();
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.getConnection() != null) {
                for (var node : mc.getConnection().getCommands().getRoot().getChildren()) {
                    if (!"xl".equalsIgnoreCase(node.getName())) out.add(node.getName());
                }
            }
        } catch (Throwable ignored) {
        }
        if (out.isEmpty()) out.addAll(SHORT.keySet());
        return out;
    }

    private static String shortOf(String name) {
        return SHORT.getOrDefault(name, name);
    }

    /** 注入补全列表用的「中文 - 英文」对，英文名去重。 */
    private static List<String[]> aliases;

    public static List<String[]> aliases() {
        if (aliases == null) {
            aliases = new ArrayList<>();
            Set<String> seenEn = new LinkedHashSet<>();
            Set<String> seenZh = new LinkedHashSet<>();
            for (Map.Entry<String, String> e : SHORT.entrySet()) {
                if (!seenEn.add(e.getKey()) || !seenZh.add(e.getValue())) continue;
                aliases.add(new String[]{e.getValue(), e.getKey()});
            }
        }
        return aliases;
    }

    /** 中文短名反查英文命令名，查不到返回 null。 */
    public static String commandOf(String zh) {
        if (zh == null || zh.isEmpty()) return null;
        for (String[] a : aliases()) {
            if (a[0].equals(zh)) return a[1];
        }
        return null;
    }

    /** 英文命令名 → 中文短名，给逐词词典补全用。 */
    public static Map<String, String> commandAliases() {
        return SHORT;
    }

    /** 物品中文名 → 注册表 path；查不到返回 null。 */
    public static String itemIdOf(String zh) {
        if (zh == null || zh.isEmpty()) return null;
        build();
        return zhToItem.get(zh.replace(" ", ""));
    }

    /** 实体中文名 → 注册表 path；查不到返回 null。 */
    public static String entityIdOf(String zh) {
        if (zh == null || zh.isEmpty()) return null;
        build();
        return zhToEntity.get(zh.replace(" ", ""));
    }

    public static Set<String> itemNames() {
        build();
        return zhToItem.keySet();
    }

    public static Set<String> entityNames() {
        build();
        return zhToEntity.keySet();
    }

    /** 英文命令名反查中文短名，查不到返回 null。 */
    public static String zhOf(String en) {
        return en == null ? null : SHORT.get(en);
    }

    public static boolean isCommandName(String en) {
        return en != null && commandNames().contains(en);
    }

    // ------------------------------------------------------------ 人话 → 指令

    /** 把一句中文人话翻成原版指令（不含 /）；翻不动返回 null。 */
    public static String natural(String raw) {
        if (raw == null) return null;
        String t = raw.trim();
        if (t.startsWith("/")) t = t.substring(1).trim();
        if (t.isEmpty()) return null;
        build();

        for (String v : new String[]{"杀死", "杀掉", "消灭", "干掉", "清除", "杀"}) {
            if (t.startsWith(v)) {
                String rest = clean(t.substring(v.length()));
                if (rest.isEmpty()) return null;
                if (rest.equals("玩家") || rest.equals("所有人")) return "kill @a";
                if (rest.equals("自己") || rest.equals("我")) return "kill @s";
                return "kill @e[type=minecraft:" + rest + "]";
            }
        }
        for (String v : new String[]{"生成", "召唤", "刷"}) {
            if (t.startsWith(v)) {
                String rest = clean(t.substring(v.length()));
                if (rest.isEmpty()) return null;
                return "summon minecraft:" + rest + " ~ ~ ~";
            }
        }
        for (String v : new String[]{"给我", "给予", "给"}) {
            if (t.startsWith(v)) {
                String rest = clean(t.substring(v.length()));
                if (rest.isEmpty()) return null;
                String[] parts = rest.split("\\s+");
                String item = parts[0];
                String count = parts.length > 1 && parts[1].matches("\\d{1,3}") ? parts[1] : "1";
                return "give @s minecraft:" + item + " " + count;
            }
        }
        return null;
    }

    /** 去掉"所有/全部/实体"这些虚词，并把中文名换成注册表 ID。 */
    private static String clean(String s) {
        String t = s.replace("所有", "").replace("全部", "").replace("实体", "").replace("的", "").trim();
        if (t.isEmpty()) return "";
        String id = zhToEntity.get(t.replace(" ", ""));
        if (id != null) return id;
        id = zhToItem.get(t.replace(" ", ""));
        if (id != null) return id;
        // 打错一个字也认
        String near = nearest(t, zhToEntity.keySet(), 1);
        if (near != null) return zhToEntity.get(near);
        return t.length() > 64 ? "" : t;
    }

    // ------------------------------------------------------------ 纠错

    /** 纠正一条指令（不含 /）：指令名、实体/物品 ID 都认。没改动就原样返回。 */
    public static String fix(String body) {
        if (body == null) return null;
        String t = body.trim();
        if (t.isEmpty()) return body;
        build();

        String nat = natural(t);
        if (nat != null) return nat;

        int sp = t.indexOf(' ');
        String head = sp < 0 ? t : t.substring(0, sp);
        String tail = sp < 0 ? "" : t.substring(sp);

        Set<String> names = commandNames();
        if (!names.contains(head)) {
            String near = nearest(head, names, 2);
            if (near != null) head = near;
        }
        return fixSelectors(head + tail);
    }

    /** 把选择器里的 type=/item= 换成注册表里真实存在的 ID。 */
    private static String fixSelectors(String cmd) {
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("(type|item)=(!?)([a-z0-9_.\\-]+)").matcher(cmd);
            StringBuilder sb = new StringBuilder();
            while (m.find()) {
                String kind = m.group(1);
                String bang = m.group(2);
                String id = m.group(3);
                String ns = "";
                String path = id;
                int colon = id.indexOf(':');
                if (colon >= 0) {
                    ns = id.substring(0, colon + 1);
                    path = id.substring(colon + 1);
                }
                Set<String> pool = "type".equals(kind) ? entityIds : itemIds;
                if (pool != null && !pool.contains(path)) {
                    String near = nearest(path, pool, 3);
                    if (near != null) path = near;
                }
                m.appendReplacement(sb, kind + "=" + bang + ns + path);
            }
            m.appendTail(sb);
            return sb.toString();
        } catch (Throwable ignored) {
            return cmd;
        }
    }

    private static String nearest(String word, Set<String> pool, int max) {
        if (word == null || word.isEmpty() || pool == null) return null;
        String best = null;
        int bestD = max + 1;
        int ties = 0;
        for (String cand : pool) {
            if (Math.abs(cand.length() - word.length()) > max) continue;
            int d = distance(word, cand);
            if (d < bestD) {
                bestD = d;
                best = cand;
                ties = 1;
            } else if (d == bestD) {
                ties++;
            }
        }
        return ties == 1 && bestD <= max ? best : null;
    }

    private static int distance(String a, String b) {
        int n = a.length();
        int m = b.length();
        int[] prev = new int[m + 1];
        int[] cur = new int[m + 1];
        for (int j = 0; j <= m; j++) prev[j] = j;
        for (int i = 1; i <= n; i++) {
            cur[0] = i;
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= m; j++) {
                int cost = ca == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(prev[j] + 1, cur[j - 1] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = cur;
            cur = tmp;
        }
        return prev[m];
    }

    // ------------------------------------------------------------ 候选面板

    /**
     * 聊天框里实时画候选。以 / 开头时列「中文 - 英文」；
     * 直接打中文时列我们那套一句话指令。
     */
    public static void render(GuiGraphicsExtractor g, ChatScreen sc, Minecraft mc) {
        ROWS.clear();
        lastChat = sc;
        EditBox box = inputOf(sc);
        if (box == null) return;
        String text = box.getValue();
        if (text == null) return;
        Font font = mc.font;

        List<String[]> rows = new ArrayList<>();
        if (text.startsWith("#")) {
            // 中文逐词指令：按 # 就列词，Tab/点击补全当前这个词。
            String body = text.substring(1);
            int sp = body.lastIndexOf(' ');
            String before = sp < 0 ? "" : body.substring(0, sp + 1);
            String cur = sp < 0 ? body : body.substring(sp + 1);
            for (ChineseWords.Word w : ChineseWords.candidates(cur, 8)) {
                rows.add(new String[]{w.zh(), w.en(), "#" + before + w.zh()});
            }
            if (rows.isEmpty()) return;
        }
        if (rows.isEmpty()) return;

        int w = 0;
        for (String[] r : rows) {
            w = Math.max(w, font.width(r[0]) + (r[1] == null ? 0 : font.width(" - ") + font.width(r[1])));
        }
        w += 12;
        int h = rows.size() * ROW_H + 4;
        int x = 4;
        int y = Math.max(4, sc.height - 18 - h);
        rowX = x;
        rowY = y;
        rowW = w;

        Paint.roundRect(g, x, y, w, h, 4, 0xE0101416);
        Paint.roundRect(g, x, y, w, 1, 1, 0x30FFFFFF);
        int ty = y + 3;
        for (String[] r : rows) {
            int tx = x + 5;
            g.text(font, r[0], tx, ty, 0xFF8FE3B8, false);
            if (r[1] != null) {
                int sepX = tx + font.width(r[0]);
                g.text(font, " - ", sepX, ty, 0xFF5E736C, false);
                g.text(font, r[1], sepX + font.width(" - "), ty, 0xFFD8E6E0, false);
            }
            ROWS.add(r);
            ty += ROW_H;
        }
    }

    /** 候选面板被点到了就补全，返回 true 表示这次点击归我们。 */
    public static boolean click(double mx, double my) {
        if (ROWS.isEmpty() || lastChat == null) return false;
        if (mx < rowX || mx > rowX + rowW) return false;
        int index = (int) ((my - rowY - 1) / ROW_H);
        if (index < 0 || index >= ROWS.size()) return false;
        EditBox box = inputOf(lastChat);
        if (box == null) return false;
        box.setValue(ROWS.get(index)[2]);
        box.setCursorPosition(box.getValue().length());
        return true;
    }

    /** Tab：补全 # 后面当前这个中文词；多个候选时补到公共前缀，再点候选区选。 */
    public static boolean completeHash(ChatScreen sc) {
        EditBox box = inputOf(sc);
        if (box == null) return false;
        String text = box.getValue();
        if (text == null || !text.startsWith("#")) return false;
        String body = text.substring(1);
        int sp = body.lastIndexOf(' ');
        String before = sp < 0 ? "" : body.substring(0, sp + 1);
        String cur = sp < 0 ? body : body.substring(sp + 1);
        List<ChineseWords.Word> cand = ChineseWords.candidates(cur, 20);
        if (cand.isEmpty()) return false;

        String pick = cand.get(0).zh();
        if (cand.size() > 1) {
            String lcp = cand.get(0).zh();
            for (int i = 1; i < cand.size(); i++) {
                String z = cand.get(i).zh();
                int n = 0;
                while (n < lcp.length() && n < z.length() && lcp.charAt(n) == z.charAt(n)) n++;
                lcp = lcp.substring(0, n);
                if (lcp.isEmpty()) break;
            }
            if (lcp.length() > cur.length()) pick = lcp;
        }
        box.setValue("#" + before + pick);
        box.setCursorPosition(box.getValue().length());
        return true;
    }

    private static EditBox inputOf(ChatScreen sc) {
        try {
            Field f = ChatScreen.class.getDeclaredField("input");
            f.setAccessible(true);
            Object o = f.get(sc);
            return o instanceof EditBox box ? box : null;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
