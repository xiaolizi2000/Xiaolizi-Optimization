package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 多人游戏快捷私信：列出当前在线玩家，选一个，输入内容后回车或点「发送」。
 * 实际走原版 {@code /msg <玩家> <内容>}，不自己拼聊天包。
 */
public final class PrivateMessageScreen extends GlassScreen {

    private static final int ROW_H = 22;

    private List<String> players = List.of();
    private String selected;
    private EditBox input;
    private Button sendButton;
    private String status = "先选择要私信的玩家";

    public PrivateMessageScreen(Screen parent) {
        super(Component.literal("私信"), parent);
    }

    /** 只有除自己以外还有在线玩家时才给入口。 */
    static boolean available(Minecraft mc) {
        return !onlinePlayers(mc).isEmpty();
    }

    private static List<String> onlinePlayers(Minecraft mc) {
        if (mc.getConnection() == null) return List.of();
        String self = mc.getUser() == null ? "" : mc.getUser().getName();
        List<String> names = new ArrayList<>();
        for (PlayerInfo info : mc.getConnection().getOnlinePlayers()) {
            String name = info.getProfile().name();
            if (name != null && !name.isBlank() && !name.equalsIgnoreCase(self)) {
                names.add(name);
            }
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    @Override
    protected int rowH(int count) {
        return ROW_H;
    }

    @Override
    protected int footerH() {
        return 76;
    }

    @Override
    protected void init() {
        super.init();
        players = onlinePlayers(Minecraft.getInstance());
        selected = null;
        listScroll = 0;
        status = players.isEmpty() ? "当前没有其他在线玩家" : "先选择要私信的玩家";

        int inputY = listBottom() + 12;
        int sendW = 62;
        input = new EditBox(font, contentX(), inputY, Math.max(40, contentW() - sendW - 8), 20,
                Component.literal("要发送的消息"));
        input.setMaxLength(200);
        input.setHint(Component.literal("输入要发送的消息…"));
        input.setResponder(s -> updateSend());
        addRenderableWidget(input);

        sendButton = Button.builder(Component.literal("发送"), b -> send())
                .bounds(contentX() + contentW() - sendW, inputY, sendW, 20)
                .build();
        addRenderableWidget(sendButton);
        setInitialFocus(input);
        updateSend();
    }

    private void updateSend() {
        if (sendButton != null) {
            sendButton.active = selected != null && input != null && !input.getValue().trim().isEmpty();
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        drawFrame(g);
        drawHeader(g, "私信", "多人游戏 · 选择玩家后输入消息", players.size() + " 人在线");

        clampScroll(players.size());
        beginListClip(g);
        if (players.isEmpty()) {
            String empty = "没有其他在线玩家";
            g.text(font, empty, contentX() + (contentW() - font.width(empty)) / 2,
                    listTop() + 24, Paint.withAlpha(Theme.inkMuted(), fade()), false);
        }
        for (int i = 0; i < players.size(); i++) {
            int y = rowTop(i, players.size());
            if (!rowVisible(y, players.size())) continue;
            String name = players.get(i);
            boolean hover = mouseX >= contentX() && mouseX <= contentX() + contentW()
                    && mouseY >= y && mouseY < y + ROW_H - 2;
            Glass.row(g, contentX(), y, contentW(), ROW_H - 2, accent(),
                    hover || name.equalsIgnoreCase(String.valueOf(selected)), anim());
            g.text(font, name, contentX() + 10, y + 6,
                    Paint.withAlpha(name.equalsIgnoreCase(String.valueOf(selected)) ? accent() : Theme.inkSoft(), fade()), false);
            if (name.equalsIgnoreCase(String.valueOf(selected))) {
                String tag = "已选择";
                g.text(font, tag, contentX() + contentW() - 10 - font.width(tag), y + 6,
                        Paint.withAlpha(accent(), fade()), false);
            }
        }
        endListClip(g);
        drawScrollbar(g, players.size());

        // 输入区和底部提示
        int lineY = listBottom();
        Glass.divider(g, contentX(), lineY, contentW(), fade());
        String hint = "回车发送 · Esc 返回聊天";
        g.text(font, hint, contentX(), panelY() + panelH() - 14,
                Paint.withAlpha(Theme.inkMuted(), fade()), false);
        String right = status;
        int max = contentW();
        g.text(font, fit(right, max), contentX(), lineY + 38,
                Paint.withAlpha(Theme.inkMuted(), fade()), false);

        super.extractRenderState(g, mouseX, mouseY, partialTick);
    }

    private String fit(String text, int width) {
        if (font.width(text) <= width) return text;
        String dots = "…";
        int room = width - font.width(dots);
        return room <= 0 ? "" : font.plainSubstrByWidth(text, room) + dots;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (Clicks.isLeft(event) && event.y() >= listTop() && event.y() <= listBottom()) {
            int idx = (int) ((event.y() - listTop() - 3 + listScroll) / ROW_H);
            if (event.x() >= contentX() && event.x() <= contentX() + contentW()
                    && idx >= 0 && idx < players.size()) {
                selected = players.get(idx);
                status = "已选择 " + selected + "，输入消息后回车发送";
                updateSend();
                if (input != null) setInitialFocus(input);
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == 257 && input != null && input.isFocused()) {
            send();
            return true;
        }
        return super.keyPressed(event);
    }

    private void send() {
        if (selected == null) {
            status = "先选择要私信的玩家";
            return;
        }
        String message = input == null ? "" : input.getValue().trim();
        if (message.isEmpty()) {
            status = "先输入要发送的消息";
            return;
        }
        if (Minecraft.getInstance().getConnection() == null) {
            status = "当前不在多人游戏里";
            return;
        }
        Minecraft.getInstance().getConnection().sendCommand("msg " + selected + " " + message);
        status = "已发送给 " + selected;
        if (input != null) {
            input.setValue("");
            setInitialFocus(input);
        }
        updateSend();
    }
}
