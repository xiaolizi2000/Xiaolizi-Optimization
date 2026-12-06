package com.xiaolizi.companion;

import com.mojang.brigadier.tree.CommandNode;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 原版指令的中文说明。
 *
 * <p>指令列表本身是从服务器发来的指令树里读的（{@code getConnection().getCommands()}），
 * 所以装了哪些数据包、有没有权限，列表都跟着变；中文说明是我们自己补的一张表。
 * 本模组自己的 {@code /xl} 不进来——这里只管"非 mod 的原版指令"。</p>
 */
public final class VanillaCommandZh {

    /** 一条指令。 */
    public record Cmd(String name, String usage, String zh, String example) {
    }

    private static final Map<String, String> ZH = new LinkedHashMap<>();
    private static final Map<String, String> EXAMPLE = new LinkedHashMap<>();

    static {
        ZH.put("advancement", "查看／发放进度成就");
        ZH.put("attribute", "查看或修改实体属性（移速、血量上限等）");
        ZH.put("ban", "封禁玩家");
        ZH.put("ban-ip", "按 IP 封禁");
        ZH.put("banlist", "查看封禁名单");
        ZH.put("bossbar", "增删改顶部的 Boss 血条");
        ZH.put("clear", "清空玩家背包或指定物品");
        ZH.put("clone", "复制一片区域方块到另一处");
        ZH.put("damage", "对实体造成指定类型伤害");
        ZH.put("data", "读写方块／实体的 NBT 数据");
        ZH.put("datapack", "启用或停用数据包");
        ZH.put("debug", "调试用（性能分析、区块等）");
        ZH.put("defaultgamemode", "设置新玩家默认游戏模式");
        ZH.put("deop", "取消管理员权限");
        ZH.put("difficulty", "切换难度");
        ZH.put("effect", "给实体加／清除状态效果");
        ZH.put("enchant", "给手持物品附魔");
        ZH.put("execute", "条件执行：在某处／某条件下运行别的指令");
        ZH.put("experience", "给玩家加减经验");
        ZH.put("fill", "用方块填充一片区域");
        ZH.put("fillbiome", "改一片区域的生物群系");
        ZH.put("forceload", "强制加载／卸载区块");
        ZH.put("function", "运行数据包里的函数");
        ZH.put("gamemode", "切换游戏模式");
        ZH.put("gamerule", "查看／修改游戏规则");
        ZH.put("give", "给玩家物品");
        ZH.put("help", "查看指令帮助");
        ZH.put("item", "替换／修改容器或实体身上的物品");
        ZH.put("jfr", "启动 JFR 性能记录");
        ZH.put("kick", "踢出玩家");
        ZH.put("kill", "杀死实体");
        ZH.put("list", "列出在线玩家");
        ZH.put("locate", "定位最近的建筑（要塞、村庄、古城等）");
        ZH.put("loot", "把战利品表的结果给玩家或塞进容器");
        ZH.put("me", "发一条动作消息");
        ZH.put("msg", "私聊");
        ZH.put("op", "给玩家管理员权限");
        ZH.put("pardon", "解除封禁");
        ZH.put("pardon-ip", "解除 IP 封禁");
        ZH.put("particle", "在指定位置生成粒子");
        ZH.put("perf", "性能数据（与 /debug 类似）");
        ZH.put("place", "按结构／模板／拼图放置");
        ZH.put("playsound", "给玩家播放音效");
        ZH.put("profile", "生成性能分析报告");
        ZH.put("publish", "把单人存档开成局域网房");
        ZH.put("random", "随机数：抽值、掷骰");
        ZH.put("recipe", "解锁／锁定玩家配方");
        ZH.put("reload", "重载数据包与资源");
        ZH.put("return", "在函数里提前返回并带结果");
        ZH.put("ride", "让实体骑乘／被骑乘");
        ZH.put("rotate", "旋转实体朝向");
        ZH.put("save-all", "立即存档");
        ZH.put("save-off", "关闭自动存档");
        ZH.put("save-on", "开启自动存档");
        ZH.put("say", "全服广播一句话");
        ZH.put("schedule", "定时执行函数");
        ZH.put("scoreboard", "计分板：目标、玩家分数、队伍");
        ZH.put("seed", "查看世界种子");
        ZH.put("setblock", "在指定坐标放一个方块");
        ZH.put("setidletimeout", "挂机踢人倒计时");
        ZH.put("setworldspawn", "设置世界出生点");
        ZH.put("spawnpoint", "设置某个玩家的重生点");
        ZH.put("spectate", "旁观指定实体");
        ZH.put("spreadplayers", "把玩家随机分散到一片区域");
        ZH.put("stop", "关闭服务器");
        ZH.put("stopsound", "停止播放声音");
        ZH.put("summon", "生成一个实体");
        ZH.put("tag", "给实体打／去标签");
        ZH.put("team", "队伍管理（同 /scoreboard teams）");
        ZH.put("teammsg", "给队伍发消息");
        ZH.put("teleport", "传送实体到坐标或别的实体");
        ZH.put("tell", "私聊");
        ZH.put("tellraw", "给玩家发一段 JSON 富文本");
        ZH.put("test", "游戏测试框架：跑／清测试");
        ZH.put("tick", "控制游戏刻推进（冻结、加速、步进）");
        ZH.put("time", "查询／设置世界时间");
        ZH.put("title", "屏幕标题、副标题、动作栏");
        ZH.put("tm", "给队伍发消息");
        ZH.put("tp", "传送（/teleport 的简写）");
        ZH.put("transfer", "把玩家转到另一个服务器");
        ZH.put("trigger", "触发计分板触发器");
        ZH.put("unpublish", "关闭局域网房");
        ZH.put("version", "查看服务器版本");
        ZH.put("w", "私聊");
        ZH.put("weather", "设置天气（晴／雨／雷）");
        ZH.put("whitelist", "白名单管理");
        ZH.put("worldborder", "世界边界设置");
        ZH.put("xp", "加减经验（/experience 简写）");

        EXAMPLE.put("give", "/give @s minecraft:diamond 16");
        EXAMPLE.put("tp", "/tp @s 0 70 0");
        EXAMPLE.put("teleport", "/tp @s 0 70 0");
        EXAMPLE.put("time", "/time set day");
        EXAMPLE.put("weather", "/weather clear");
        EXAMPLE.put("gamemode", "/gamemode creative @s");
        EXAMPLE.put("difficulty", "/difficulty peaceful");
        EXAMPLE.put("effect", "/effect give @s minecraft:night_vision 600 0");
        EXAMPLE.put("enchant", "/enchant @s minecraft:efficiency 5");
        EXAMPLE.put("summon", "/summon minecraft:zombie ~ ~ ~");
        EXAMPLE.put("locate", "/locate structure minecraft:stronghold");
        EXAMPLE.put("setblock", "/setblock ~ ~ ~ minecraft:stone");
        EXAMPLE.put("fill", "/fill ~-3 ~-1 ~-3 ~3 ~3 ~3 minecraft:glass");
        EXAMPLE.put("clone", "/clone ~ ~ ~ ~5 ~5 ~5 ~10 ~ ~");
        EXAMPLE.put("kill", "/kill @e[type=minecraft:zombie,distance=..10]");
        EXAMPLE.put("clear", "/clear @s minecraft:cobblestone");
        EXAMPLE.put("seed", "/seed");
        EXAMPLE.put("spawnpoint", "/spawnpoint @s ~ ~ ~");
        EXAMPLE.put("setworldspawn", "/setworldspawn ~ ~ ~");
        EXAMPLE.put("gamerule", "/gamerule keepInventory true");
        EXAMPLE.put("xp", "/xp add @s 30 levels");
        EXAMPLE.put("experience", "/experience add @s 30 levels");
        EXAMPLE.put("list", "/list");
        EXAMPLE.put("seed_", "/seed");
    }

    private VanillaCommandZh() {
    }

    public static String zhOf(String name) {
        return ZH.getOrDefault(name, "（原版指令，暂无中文说明）");
    }

    public static String exampleOf(String name, String usage) {
        String ex = EXAMPLE.get(name);
        if (ex != null) return ex;
        return "/" + (usage == null || usage.isBlank() ? name : usage);
    }

    /** 从当前连接的指令树里抓一份列表；没连服务器（标题屏）时返回空。 */
    public static List<Cmd> build() {
        List<Cmd> out = new ArrayList<>();
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null) return out;
        try {
            var root = mc.getConnection().getCommands().getRoot();
            List<CommandNode<?>> children = new ArrayList<>(root.getChildren());
            children.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
            for (CommandNode<?> node : children) {
                String name = node.getName();
                if ("xl".equalsIgnoreCase(name)) continue;
                // 中文别名也挂在根节点上（供补全用），不是真指令，列表里排除
                if (!name.matches("[a-z0-9_-]+")) continue;
                String usage = node.getUsageText();
                out.add(new Cmd(name, usage, zhOf(name), exampleOf(name, usage)));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }
}

