package com.xiaolizi.companion;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 内置指南页：不依赖网络，直接把模组自己的按键、生存、堆叠、地图、指令讲清楚。
 *
 * <p>它跑在浏览器界面的「指南」标签里，和真实网页共用同一套滚动与搜索。</p>
 */
public final class GuidePage {

    public record Entry(String tag, String title, String body) {
    }

    private static final List<Entry> ENTRIES = List.of(
            new Entry("开始", "第一次进世界",
                    "F9 打开主面板，F7 工具箱，F10 设置。所有功能都是客户端模组，单人/LAN 房主可用；专用服务器不会加载。"),
            new Entry("按键", "常驻快捷键",
                    "M 地图，J 聊天记录，G 材料账本，K 复制坐标，P 快速堆叠，V 眼睑编辑，B 内置浏览器（游戏内；标题屏点浏览器图标），` 连锁挖掘，End 音乐。"),
            new Entry("按键", "F7~F10",
                    "F7 工具箱，F8 联机，F9 主面板，F10 设置；F1~F6、F11 保持原版不占用。"),
            new Entry("生存", "尸体与掉落",
                    "死亡后原地留下可打开的遗体，默认保留 20 分钟；背包、装备、经验都在里面，超时会原地掉落，不会吞物品。"),
            new Entry("生存", "死亡坐标",
                    "死亡时聊天栏红字给出坐标，整行可点击复制；K 键也能随时复制当前坐标。"),
            new Entry("生存", "耐久告急",
                    "背包与护甲剩余耐久低于 10% 时黄字提醒，同一件物品 30 秒冷却；可在设置里改阈值或关闭。"),
            new Entry("生存", "口渴",
                    "口渴值随活动下降，喝水恢复；配置里可以整体关闭。"),
            new Entry("堆叠", "更高堆叠上限",
                    "普通物品默认 99，工具/武器/护甲/盾默认 16；改上限需要重启游戏，旧存档物品不追溯。"),
            new Entry("堆叠", "装备爆掉自动换新",
                    "整叠共用一条耐久，爆掉一件自动扣一件，表现就是换叠里下一把新的；装备槽彻底空了会从背包补回同款。"),
            new Entry("地图", "原版地图瓦片",
                    "小地图与大地图直接用原版地图像素，128×128 瓦片按世界坐标拼成 512×512；导出也是原版颜色，不是截图画。"),
            new Entry("远征", "时间线与导航",
                    "自动记录死亡点、维度切换、发现点与地下足迹；HUD 会指向当前远征目标并给出方位和距离。"),
            new Entry("远征", "营地清单",
                    "食物、火把、方块、盾牌、水桶、床六项准备，勾选后跨会话保存。"),
            new Entry("材料", "材料账本",
                    "G 记录准星白框方块的区域，统计已放与缺口；适合照着蓝图备料。"),
            new Entry("指令", "/xlstack [半径]",
                    "把背包里与附近箱子已有相同的堆叠并进去，默认半径 8，可填 2~24；不动装备。"),
            new Entry("指令", "客户端提示",
                    "26.3 没有 displayClientMessage，所有提示走聊天栏 sendSystemMessage，看到的是系统消息不是广播。"),
            new Entry("外观", "眨眼与眼睑",
                    "V 打开眼睑编辑器，按当前皮肤的脸放大后拖动左右眼睑；宽度、厚度、样式、颜色、间隔都按皮肤保存。"),
            new Entry("外观", "披风灵动",
                    "在原版披风摆动上叠一层正弦风，走得越快幅度越大；每个人相位不同，不会同频。"),
            new Entry("浏览器", "完整 Chrome 内核",
                    "调用本机 Edge/Chrome 的 Chromium 内核，能登录、看视频、跑 JS；页面通过本地调试协议投到游戏里，不额外塞 200MB 内核。"),
            new Entry("浏览器", "轻量网页视图",
                    "找不到 Chrome/Edge 时自动退回轻量视图：只抓正文和链接，不跑复杂脚本，胜在稳定和省内存。"),
            new Entry("浏览器", "隐私",
                    "浏览器使用独立的 config/xiaolizi-browser/profile，和日常浏览器账号隔离；关闭界面会结束进程。")
    );

    private GuidePage() {
    }

    public static List<Entry> filtered(String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return ENTRIES;
        List<Entry> out = new ArrayList<>();
        for (Entry e : ENTRIES) {
            if ((e.title() + e.body() + e.tag()).toLowerCase(Locale.ROOT).contains(q)) out.add(e);
        }
        return out;
    }

    public static int contentHeight(String query, int width, Font font) {
        int total = 8;
        for (Entry e : filtered(query)) {
            total += cardHeight(e, width, font) + 8;
        }
        return total + 8;
    }

    private static int cardHeight(Entry e, int width, Font font) {
        int lines = wrap(e.body(), width - 24, font).size();
        return 26 + lines * 11;
    }

    public static int render(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
                             int scroll, int accent, String query, boolean searchFocused, int fade) {
        boolean light = Theme.light();
        g.fill(x, y, x + w, y + h, light ? 0xFFFFFFFF : 0xF212191C);
        int searchH = 30;
        Paint.roundRect(g, x + 8, y + 8, w - 16, searchH, 8, light ? 0xEDF3EF : 0xFF1B2629);
        if (light) Paint.stroke(g, x + 8, y + 8, w - 16, searchH, 8, Paint.withAlpha(Theme.line(), 28));
        String shown = query == null || query.isEmpty() ? "搜索：尸体、堆叠、地图、指令、浏览器…" : query;
        g.text(font, shown, x + 18, y + 18,
                Paint.withAlpha(query == null || query.isEmpty() ? Theme.inkMuted() : Theme.ink(), fade), false);
        if (searchFocused) Paint.stroke(g, x + 8, y + 8, w - 16, searchH, 8, Paint.withAlpha(accent, fade));

        int listTop = y + searchH + 14;
        int listBottom = y + h - 6;
        int avail = Math.max(1, listBottom - listTop);
        int maxScroll = Math.max(0, contentHeight(query, w - 24, font) - avail);
        int s = Math.max(0, Math.min(scroll, maxScroll));

        g.enableScissor(x + 2, listTop, x + w - 2, listBottom);
        int cy = listTop + 4 - s;
        for (Entry e : filtered(query)) {
            int cardH = cardHeight(e, w - 24, font);
            if (cy + cardH >= listTop - 4 && cy <= listBottom) {
                Paint.roundRect(g, x + 8, cy, w - 16, cardH, 10, light ? 0xF4F7F5 : 0xFF182226);
                if (light) Paint.stroke(g, x + 8, cy, w - 16, cardH, 10, Paint.withAlpha(Theme.line(), 18));
                Paint.roundRect(g, x + 8, cy, 3, cardH, 1, accent);
                g.text(font, e.tag(), x + 20, cy + 7, Paint.withAlpha(light
                        ? Paint.mix(accent & 0xFFFFFF, 0x000000, 0.3f) : accent, fade), false);
                g.text(font, e.title(), x + 20 + font.width(e.tag()) + 10, cy + 7,
                        Paint.withAlpha(Theme.ink(), fade), false);
                int ty = cy + 21;
                for (String line : wrap(e.body(), w - 24, font)) {
                    g.text(font, line, x + 20, ty, Paint.withAlpha(Theme.inkSoft(), fade), false);
                    ty += 11;
                }
            }
            cy += cardH + 8;
        }
        if (filtered(query).isEmpty()) {
            g.text(font, "没有匹配的条目", x + 20, listTop + 8, Theme.inkMuted(), false);
        }
        g.disableScissor();
        return maxScroll;
    }

    private static List<String> wrap(String text, int maxWidth, Font font) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            String next = line.toString() + c;
            if (font.width(next) > maxWidth && line.length() > 0) {
                lines.add(line.toString());
                line.setLength(0);
            }
            line.append(c);
        }
        if (line.length() > 0) lines.add(line.toString());
        return lines;
    }
}
