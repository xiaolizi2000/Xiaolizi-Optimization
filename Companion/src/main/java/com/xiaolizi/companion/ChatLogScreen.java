package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 聊天记录：按世界读取 {@link ChatArchive}，滚轮 / PgUp / PgDn 往上翻，
 * 底部可以导出成 {@code .log} 并打开所在文件夹。
 */
public final class ChatLogScreen extends GlassScreen {

    private static final int CHAT_ROW_H = 34;

    private List<ChatArchive.Entry> entries = List.of();
    private int seenVersion = -1;
    private boolean firstPaint = true;
    private boolean stickBottom = true;
    private String status = "滚轮 / PgUp / PgDn 翻页，双击一条复制";

    private int footerY;
    private int exportX;
    private int exportW;
    private int openX;
    private int openW;

    public ChatLogScreen(Screen parent) {
        super(Component.literal("聊天记录"), parent);
    }

    public static void open(Screen parent) {
        Minecraft.getInstance().setScreenAndShow(new ChatLogScreen(parent));
    }

    @Override
    protected int rowH(int count) {
        return CHAT_ROW_H;
    }

    @Override
    protected void init() {
        super.init();
        seenVersion = -1;
        firstPaint = true;
        stickBottom = true;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        drawFrame(g);
        Minecraft mc = Minecraft.getInstance();
        int v = ChatArchive.version();
        if (v != seenVersion) {
            entries = ChatArchive.snapshot();
            seenVersion = v;
        }
        int count = entries.size();
        drawHeader(g, "聊天记录", "本地保存 · 时间 / 玩家 / 内容", count + " 条");

        double max = maxScroll(count);
        boolean bottom = firstPaint || (stickBottom && listScroll >= max - 2);
        firstPaint = false;
        if (bottom) listScroll = max;
        clampScroll(count);
        stickBottom = bottom;

        beginListClip(g);
        if (count == 0) {
            String empty = ChatArchive.currentFile() == null
                    ? "进入世界后开始记录" : "还没有聊天，先在里面说两句";
            g.text(font, empty, contentX() + (contentW() - font.width(empty)) / 2,
                    listTop() + 30, Paint.withAlpha(Theme.inkMuted(), fade()), false);
        }
        String me = mc.getUser() == null ? "" : mc.getUser().getName();
        for (int i = 0; i < count; i++) {
            int y = rowTop(i, count);
            if (!rowVisible(y, count)) continue;
            ChatArchive.Entry e = entries.get(i);
            boolean hover = mouseX >= contentX() && mouseX <= contentX() + contentW()
                    && mouseY >= y && mouseY < y + CHAT_ROW_H - 2;
            Glass.row(g, contentX(), y, contentW(), CHAT_ROW_H - 2, accent(), hover, anim());
            g.text(font, e.clock(), contentX() + 10, y + 4,
                    Paint.withAlpha(Theme.inkMuted(), fade()), false);
            int nameColor = e.system() ? Theme.inkMuted()
                    : (e.sender().equalsIgnoreCase(me) ? accent() : Theme.inkSoft());
            g.text(font, fit(e.sender(), 90), contentX() + 68, y + 4,
                    Paint.withAlpha(nameColor, fade()), false);
            List<String> lines = wrap(e.content(), contentW() - 20, 2);
            for (int line = 0; line < lines.size(); line++) {
                g.text(font, lines.get(line), contentX() + 10, y + 14 + line * 9,
                        Paint.withAlpha(e.system() ? 0xAABDB6 : Theme.ink(), fade()), false);
            }
        }
        endListClip(g);
        drawScrollbar(g, count);
        drawChatFooter(g, count);
    }

    private void drawChatFooter(GuiGraphicsExtractor g, int count) {
        int f = fade();
        footerY = panelY() + panelH() - footerH();
        Glass.divider(g, contentX(), footerY, contentW(), f);

        String exp = "导出日志";
        String open = "打开文件夹";
        exportW = font.width(exp) + 16;
        openW = font.width(open) + 16;
        int gap = 6;
        openX = contentX() + contentW() - openW;
        exportX = openX - gap - exportW;
        int pillY = footerY + 7;
        Glass.pill(g, font, openX + openW, pillY, open, accent(), f);
        Glass.pill(g, font, exportX + exportW, pillY, exp, 0x8FD8C0, f);

        int hintMax = Math.max(20, exportX - contentX() - 8);
        g.text(font, fit(status, hintMax), contentX(), footerY + 9,
                Paint.withAlpha(Theme.inkMuted(), f), false);
        String right = count + " 条";
        if (font.width(right) + 8 < openX - contentX()) {
            g.text(font, right, openX - 8 - font.width(right), footerY + 9,
                    Paint.withAlpha(Theme.inkMuted(), f), false);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        int y = (int) event.y();
        if (Clicks.isLeft(event) && y >= footerY + 4 && y <= footerY + 22) {
            int x = (int) event.x();
            if (x >= exportX && x <= exportX + exportW) {
                export();
                return true;
            }
            if (x >= openX && x <= openX + openW) {
                status = ChatArchive.openExportFolder() ? "已打开导出文件夹" : "无法打开文件夹";
                return true;
            }
        }
        if (Clicks.isLeft(event) && doubleClick) {
            int idx = (int) ((event.y() - listTop() - 3 + listScroll) / CHAT_ROW_H);
            if (event.x() >= contentX() && event.x() <= contentX() + contentW()
                    && event.y() >= listTop() && event.y() <= listBottom()
                    && idx >= 0 && idx < entries.size()) {
                ChatArchive.Entry e = entries.get(idx);
                Minecraft mc = Minecraft.getInstance();
                if (mc.keyboardHandler != null) {
                    mc.keyboardHandler.setClipboard("[" + e.clock() + "] <" + e.sender() + "> " + e.content());
                }
                status = "已复制这一条";
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    private void export() {
        try {
            Path out = ChatArchive.exportCurrent();
            status = "已导出 " + out.getFileName();
            ChatArchive.openExportFolder();
        } catch (IOException e) {
            status = "导出失败：" + (e.getMessage() == null ? "没有记录" : e.getMessage());
        } catch (Throwable t) {
            status = "导出失败";
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        stickBottom = listScroll >= maxScroll(entries.size()) - 2;
        return true;
    }

    private double maxScroll(int count) {
        return Math.max(0, count * CHAT_ROW_H - listContentHeight());
    }

    private String fit(String text, int maxWidth) {
        if (text == null) return "";
        if (font.width(text) <= maxWidth) return text;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            if (font.width(out.toString() + text.charAt(i) + "…") > maxWidth) break;
            out.append(text.charAt(i));
        }
        return out + "…";
    }

    private List<String> wrap(String text, int maxWidth, int maxLines) {
        List<String> out = new ArrayList<>();
        String rest = text == null ? "" : text;
        while (!rest.isEmpty() && out.size() < maxLines) {
            StringBuilder line = new StringBuilder();
            int used = 0;
            while (used < rest.length()) {
                String next = line.toString() + rest.charAt(used);
                if (font.width(next) > maxWidth) break;
                line.append(rest.charAt(used));
                used++;
            }
            if (used == 0) {
                line.append(rest.charAt(0));
                used = 1;
            }
            out.add(line.toString());
            rest = rest.substring(used);
        }
        if (!rest.isEmpty() && !out.isEmpty()) {
            String last = out.get(out.size() - 1);
            while (!last.isEmpty() && font.width(last + "…") > maxWidth) {
                last = last.substring(0, last.length() - 1);
            }
            out.set(out.size() - 1, last + "…");
        }
        return out;
    }
}
