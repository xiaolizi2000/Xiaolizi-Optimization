package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Read-only inventory search by translated item name or registry identifier. */
public final class InventorySearchScreen extends GlassScreen implements ImeGate.TextInputOwner {

    private static final int ROW_H = 24;
    private final List<Entry> results = new ArrayList<>();
    private EditBox box;
    private double scroll;
    private String previousQuery = "";
    private String notice = "点击条目复制物品 ID";
    private long noticeAt;

    private record Entry(String name, String id, int count, int slot) {
    }

    public InventorySearchScreen(Screen parent) {
        super(Component.literal("背包物品搜索"), parent);
    }

    @Override
    protected void init() {
        box = new EditBox(font, contentX() + 12, listTop() + 8, contentW() - 24, 16,
                Component.literal("搜索物品"));
        box.setMaxLength(80);
        box.setBordered(false);
        box.setTextColor(Theme.ink());
        box.setHint(Component.literal("输入名称或 minecraft:item_id"));
        box.setFocused(true);
        refresh();
    }

    @Override
    public void tick() {
        if (box != null) box.setFocused(true);
        refresh();
    }

    private void refresh() {
        results.clear();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        String query = box == null || box.getValue() == null ? "" : box.getValue().trim().toLowerCase(Locale.ROOT);
        if (!query.equals(previousQuery)) {
            previousQuery = query;
            scroll = 0;
        }
        var inv = mc.player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            var stack = inv.getItem(i);
            if (stack.isEmpty()) continue;
            String name = stack.getHoverName().getString();
            String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            if (!query.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(query)
                    && !id.toLowerCase(Locale.ROOT).contains(query)) continue;
            results.add(new Entry(name, id, stack.getCount(), i));
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        drawFrame(g);
        if (box != null) box.setFocused(true);
        drawHeader(g, "背包物品搜索", "只读搜索，不移动或修改物品", results.size() + " 组");
        int x = contentX();
        int w = contentW();
        Paint.roundRect(g, x, listTop() + 3, w, 26, 8, Paint.withAlpha(Theme.field(), 215));
        String value = box == null ? "" : box.getValue();
        String shown = value.isEmpty() ? "输入名称或 minecraft:item_id" : value;
        g.text(font, shown, x + 12, listTop() + 11,
                Paint.withAlpha(value.isEmpty() ? Theme.inkMuted() : Theme.ink(), fade()), false);

        int top = listTop() + 34;
        int bottom = listBottom();
        int viewHeight = Math.max(1, bottom - top);
        double maxScroll = Math.max(0, results.size() * ROW_H - viewHeight);
        scroll = Math.max(0, Math.min(scroll, maxScroll));
        g.enableScissor(x - 2, top, x + w + 2, bottom + 1);
        for (int i = 0; i < results.size(); i++) {
            Entry entry = results.get(i);
            int y = top + i * ROW_H - (int) scroll;
            if (y + ROW_H < top || y > bottom) continue;
            boolean hover = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY < y + ROW_H - 2;
            Glass.row(g, x, y, w, ROW_H - 2, accent(), hover, anim());
            String label = entry.name() + " ×" + entry.count();
            g.text(font, fit(label, w - 24), x + 10, y + 3,
                    Paint.withAlpha(hover ? Theme.ink() : Theme.ink(), fade()), false);
            g.text(font, fit(entry.id() + "，槽位 " + entry.slot(), w - 24), x + 10, y + 13,
                    Paint.withAlpha(Theme.inkMuted(), fade()), false);
        }
        g.disableScissor();
        String footer = Util.getMillis() - noticeAt < 4000 ? notice : "点击条目复制物品 ID，输入可即时筛选";
        drawFooter(g, footer, results.size() + " 组");
    }

    private String fit(String text, int maxWidth) {
        if (font.width(text) <= maxWidth) return text;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            if (font.width(out.toString() + text.charAt(i) + "…") > maxWidth) break;
            out.append(text.charAt(i));
        }
        return out + "…";
    }

    @Override
    public boolean wantsTextInput() {
        return box != null;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        return box != null && box.charTyped(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == 256) {
            onClose();
            return true;
        }
        return box != null && box.keyPressed(event) || super.keyPressed(event);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        if (box != null && box.mouseClicked(event, doubleClick)) return true;
        if (Clicks.isLeft(event)) {
            int top = listTop() + 34;
            int index = (int) ((event.y() - top + scroll) / ROW_H);
            if (event.x() >= contentX() && event.x() <= contentX() + contentW()
                    && event.y() >= top && index >= 0 && index < results.size()) {
                Entry entry = results.get(index);
                Minecraft mc = Minecraft.getInstance();
                if (mc.keyboardHandler != null) mc.keyboardHandler.setClipboard(entry.id());
                notice = "已复制 " + entry.id();
                noticeAt = Util.getMillis();
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int top = listTop() + 34;
        double maxScroll = Math.max(0, results.size() * ROW_H - Math.max(1, listBottom() - top));
        scroll = Math.max(0, Math.min(maxScroll, scroll - scrollY * ROW_H));
        return true;
    }
}
