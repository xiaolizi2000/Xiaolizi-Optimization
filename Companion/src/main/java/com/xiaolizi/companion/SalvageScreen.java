package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 拆解台：左侧抽屉里列出背包中所有能拆的成品，单击一行拆一件。
 *
 * <p>界面只负责选和显示，真正扣物品、给材料在整合服务端线程上做，
 * 所以单人存档里拆完立刻同步回来。多人服务器（没有本地整合服务端）下会提示只能单人用。</p>
 */
public final class SalvageScreen extends GlassScreen {

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("xiaolizi-companion/salvage");

    private static final int ROW_H = 30;

    private final List<Entry> entries = new ArrayList<>();
    private double scroll = 0;
    private String notice = "";
    private long noticeAt = 0;
    private int refreshTicks;
    private boolean autoOnce;
    private boolean autoDone;

    private record Entry(ItemStack proto, int total) {
    }

    public SalvageScreen(Screen parent) {
        super(Component.literal("拆解台"), parent);
        refresh();
    }

    /** 自检用：开屏后自动拆第一件（无鼠标注入的实机验证）。 */
    public void requestAutoTest() {
        autoOnce = true;
    }

    /** 重新扫一遍背包。 */
    private void refresh() {
        entries.clear();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        Map<String, Entry> grouped = new LinkedHashMap<>();
        var inv = mc.player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty() || !SalvageRules.canSalvage(s)) continue;
            String key = net.minecraft.core.registries.BuiltInRegistries.ITEM
                    .getKey(s.getItem()).toString();
            Entry old = grouped.get(key);
            if (old == null) {
                grouped.put(key, new Entry(s.copyWithCount(1), s.getCount()));
            } else {
                grouped.put(key, new Entry(old.proto(), old.total() + s.getCount()));
            }
        }
        entries.addAll(grouped.values());
    }

    private int viewH() {
        return Math.max(20, listBottom() - listTop());
    }

    private double maxScroll() {
        return Math.max(0, entries.size() * ROW_H - viewH());
    }

    @Override
    protected void init() {
        scroll = 0;
    }

    @Override
    public void tick() {
        if (++refreshTicks % 20 == 0) refresh();
        if (autoOnce && !autoDone && refreshTicks > 10 && !entries.isEmpty()) {
            autoDone = true;
            salvage(entries.get(0));
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        drawFrame(g);
        float t = anim();
        int f = fade();
        int x = contentX();
        int w = contentW();

        drawHeader(g, "拆解台", "成品拆解为材料，返还 50%（向上取整）",
                entries.isEmpty() ? "没有可拆的" : entries.size() + " 种可拆");

        int top = listTop();
        int bottom = listBottom();
        if (scroll < 0) scroll = 0;
        if (scroll > maxScroll()) scroll = maxScroll();

        if (entries.isEmpty()) {
            g.text(font, "背包中没有可拆解的物品。", x + 6, top + 10, Paint.withAlpha(Theme.inkMuted(), f), false);
        }

        int y = (int) (top - scroll);
        g.enableScissor(x, top - 2, x + w, bottom + 2);
        try {
            for (Entry e : entries) {
                if (y + ROW_H >= top && y <= bottom) {
                    drawRow(g, e, x, y, w, mouseX, mouseY, t);
                }
                y += ROW_H;
            }
        } finally {
            g.disableScissor();
        }

        if (maxScroll() > 1) {
            int trackX = panelX() + panelW() - 9;
            int trackH = viewH();
            int barH = Math.max(18, (int) (trackH * (double) trackH / (entries.size() * ROW_H)));
            int barY = top + (int) ((trackH - barH) * (scroll / maxScroll()));
            Paint.roundRect(g, trackX, top, 4, trackH, 2, Paint.withAlpha(Theme.pick(0xFFFFFF, 0x17211D), Theme.mixAlpha(22, 40)));
            int bw = bar.dragging() ? 6 : 4;
            Paint.roundRect(g, trackX + (4 - bw) / 2, barY, bw, barH, 3,
                    Paint.withAlpha(accent(), bar.dragging() ? 255 : 205));
            bar.update(trackX, top, trackH, barY, barH);
        } else {
            bar.hide();
        }

        drawFooter(g, "滚轮翻动，单击拆一件，ESC 返回",
                (!notice.isEmpty() && Util.getMillis() - noticeAt < 4000) ? notice : null);
    }

    private void drawRow(GuiGraphicsExtractor g, Entry e, int x, int y, int w,
                         int mouseX, int mouseY, float t) {
        boolean hover = mouseX >= x && mouseX <= x + w
                && mouseY >= y && mouseY <= y + ROW_H - 3;
        Glass.row(g, x, y + 1, w, ROW_H - 4, accent(), hover, t);
        g.item(e.proto(), x + 7, y + 7);
        g.itemDecorations(font, e.proto(), x + 7, y + 7);
        String name = e.proto().getHoverName().getString() + " ×" + e.total();
        g.text(font, name, x + 29, y + 5, Paint.withAlpha(Theme.ink(), fade()), false);
        StringBuilder sb = new StringBuilder();
        for (SalvageRules.Out o : SalvageRules.salvageOf(e.proto())) {
            if (sb.length() > 0) sb.append(" + ");
            sb.append(new ItemStack(o.item()).getHoverName().getString()).append(" ×").append(o.count());
        }
        String out = sb.length() > 0 ? sb.toString() : "—";
        if (font.width(out) > w - 74) {
            out = font.plainSubstrByWidth(out, w - 78) + "…";
        }
        g.text(font, out, x + 29, y + 16, Paint.withAlpha(Theme.inkMuted(), fade()), false);
        String act = "拆解";
        g.text(font, act, x + w - 12 - font.width(act), y + 10,
                Paint.withAlpha(hover ? accent() : Theme.inkMuted(), fade()), false);
    }

    private final ScrollBar bar = new ScrollBar();

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        scroll -= scrollY * 24;
        scroll = Math.max(0, Math.min(maxScroll(), scroll));
        return true;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        if (Clicks.isLeft(event) && bar.press(event.x(), event.y())) {
            scroll = bar.dragTo(event.y(), maxScroll());
            return true;
        }
        if (Clicks.isLeft(event)) {
            int mx = (int) event.x();
            int my = (int) event.y();
            if (mx >= contentX() && mx <= contentX() + contentW()
                    && my >= listTop() && my <= listBottom()) {
                int index = (int) ((my - listTop() + scroll) / ROW_H);
                if (index >= 0 && index < entries.size()) {
                    salvage(entries.get(index));
                    return true;
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (bar.dragging()) {
            scroll = bar.dragTo(event.y(), maxScroll());
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (bar.dragging()) {
            bar.release();
            return true;
        }
        return super.mouseReleased(event);
    }

    private void salvage(Entry entry) {
        Minecraft mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) {
            notice = "仅支持单人存档";
            noticeAt = Util.getMillis();
            return;
        }
        var uuid = mc.player.getUUID();
        List<SalvageRules.Out> outs = SalvageRules.salvageOf(entry.proto());
        String itemKey = net.minecraft.core.registries.BuiltInRegistries.ITEM
                .getKey(entry.proto().getItem()).toString();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayers().stream()
                    .filter(p -> p.getUUID().equals(uuid)).findFirst().orElse(null);
            if (sp == null) return;
            var inv = sp.getInventory();
            int slot = -1;
            for (int i = 0; i < inv.getContainerSize(); i++) {
                ItemStack s = inv.getItem(i);
                if (s.isEmpty()) continue;
                String k = net.minecraft.core.registries.BuiltInRegistries.ITEM
                        .getKey(s.getItem()).toString();
                if (k.equals(itemKey)) {
                    slot = i;
                    break;
                }
            }
            if (slot < 0) return;
            ItemStack stack = inv.getItem(slot);
            stack.shrink(1);
            if (stack.isEmpty()) inv.setItem(slot, ItemStack.EMPTY);
            StringBuilder log = new StringBuilder("[xl-salvage] ").append(itemKey).append(" -> ");
            for (SalvageRules.Out o : outs) {
                int before = 0;
                for (int i = 0; i < inv.getContainerSize(); i++) {
                    if (inv.getItem(i).getItem() == o.item()) before += inv.getItem(i).getCount();
                }
                ItemStack add = new ItemStack(o.item(), o.count());
                if (!inv.add(add)) sp.drop(add, false, null);
                int after = 0;
                for (int i = 0; i < inv.getContainerSize(); i++) {
                    if (inv.getItem(i).getItem() == o.item()) after += inv.getItem(i).getCount();
                }
                log.append(o.item()).append(" +").append(after - before).append(" ");
            }
            LOG.info(log.toString());
            inv.setChanged();
            sp.containerMenu.broadcastChanges();
            sp.inventoryMenu.broadcastChanges();
        });
        notice = "已拆解 " + entry.proto().getHoverName().getString();
        noticeAt = Util.getMillis();
        refresh();
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == 264) return true;
        return super.keyPressed(event);
    }
}

