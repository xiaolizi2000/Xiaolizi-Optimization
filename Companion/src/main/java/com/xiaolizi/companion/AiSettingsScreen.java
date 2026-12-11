package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

/**
 * AI 设置页：接口地址、Key、模型名和指令权限。
 * 三个输入框都是自绘的，风格和工具箱里的其他面板一致；
 * 保存后立刻生效，不用重启。
 */
public final class AiSettingsScreen extends GlassScreen implements ImeGate.TextInputOwner {

    private static final String[] LABELS = {"接口地址", "API Key", "模型名"};
    private static final String[] HINTS = {
            "https://api.openai.com/v1",
            "sk-...；本地 Ollama 可留空",
            "gpt-4o-mini / deepseek-chat / 豆包接入点 ID"
    };
    private final String[] values = new String[3];
    private int active = -1;
    private String edit = "";
    private String notice = "支持 OpenAI 兼容接口；地址填到 /v1 或 /api/v3 即可";

    public AiSettingsScreen(Screen parent) {
        super(Component.literal("AI 对话"), parent);
        values[0] = CompanionConfig.aiBaseUrl();
        values[1] = CompanionConfig.aiApiKey();
        values[2] = CompanionConfig.aiModel();
    }

    private int fieldTop(int index) {
        return listTop() + 2 + (index == 0 ? 0 : 29);
    }

    private int fieldX(int index) {
        if (index == 0) return contentX();
        int half = (contentW() - 6) / 2;
        return index == 1 ? contentX() : contentX() + half + 6;
    }

    private int fieldW(int index) {
        return index == 0 ? contentW() : (contentW() - 6) / 2;
    }

    private int boxTop(int index) {
        return fieldTop(index) + 10;
    }

    private int toggleTop() {
        return fieldTop(1) + 30;
    }

    private int actionTop() {
        return toggleTop() + 24;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        drawFrame(g);
        drawHeader(g, "AI 对话", "聊天栏 #问题，模型可回指令或公屏", "OpenAI 兼容");
        int x = contentX();
        int w = contentW();
        for (int i = 0; i < 3; i++) {
            int top = fieldTop(i);
            int fx = fieldX(i);
            int fw = fieldW(i);
            g.text(font, LABELS[i], fx, top, Paint.withAlpha(Theme.inkSoft(), fade()), false);
            Paint.roundRect(g, fx, boxTop(i), fw, 18, 7,
                    Paint.withAlpha(Theme.field(), 220));
            if (active == i) Paint.stroke(g, fx, boxTop(i), fw, 18, 7, accent());
            String shown = i == 1 && active != 1 && !values[1].isEmpty()
                    ? "已保存 · " + values[1].length() + " 位，点击编辑"
                    : (values[i].isEmpty() ? HINTS[i] : values[i]);
            int color = values[i].isEmpty() ? Theme.inkMuted()
                    : (i == 1 && active != 1 ? Theme.inkMuted() : Theme.ink());
            String clipped = fitTail(shown, fw - 16);
            g.text(font, clipped, fx + 8, boxTop(i) + 5,
                    Paint.withAlpha(color, fade()), false);
            if (active == i && (Util.getMillis() / 500) % 2 == 0) {
                int cx = fx + 8 + Math.min(fw - 16, font.width(clipped));
                g.fill(cx, boxTop(i) + 4, cx + 1, boxTop(i) + 14, Paint.withAlpha(accent(), fade()));
            }
        }

        int ty = toggleTop();
        int half = (w - 6) / 2;
        boolean hoverT = mouseX >= x && mouseX <= x + half && mouseY >= ty && mouseY <= ty + 24;
        Glass.row(g, x, ty, half, 24, accent(), hoverT, anim());
        g.text(font, "允许 AI 执行指令", x + 8, ty + 7,
                Paint.withAlpha(Theme.ink(), fade()), false);
        String cmd = CompanionConfig.aiCommands() ? "开" : "关";
        g.text(font, cmd, x + half - 10 - font.width(cmd), ty + 7,
                Paint.withAlpha(CompanionConfig.aiCommands() ? accent() : Theme.inkMuted(), fade()), false);

        boolean hoverC = mouseX >= x + half + 6 && mouseX <= x + w && mouseY >= ty && mouseY <= ty + 24;
        Glass.row(g, x + half + 6, ty, half, 24, accent(), hoverC, anim());
        g.text(font, "允许 AI 公屏发言", x + half + 14, ty + 7,
                Paint.withAlpha(Theme.ink(), fade()), false);
        String chat = CompanionConfig.aiChat() ? "开" : "关";
        g.text(font, chat, x + w - 10 - font.width(chat), ty + 7,
                Paint.withAlpha(CompanionConfig.aiChat() ? accent() : Theme.inkMuted(), fade()), false);

        int ay = actionTop();
        drawAction(g, x, ay, half, "测试连接", mouseX, mouseY);
        drawAction(g, x + half + 6, ay, half, "保存并返回", mouseX, mouseY);

        int ny = ay + 27;
        if (ny + 9 <= listBottom()) {
            String status = AiChat.lastTest();
            g.text(font, fit(status == null || status.isEmpty() ? notice : status, w), x, ny,
                    Paint.withAlpha(Theme.inkMuted(), fade()), false);
        }
        drawFooter(g, "点输入框后直接打字；Enter 换下一项，Esc 返回", "Key 只存本机");
    }

    private void drawAction(GuiGraphicsExtractor g, int x, int y, int w, String label,
                            int mouseX, int mouseY) {
        boolean hover = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + 24;
        Glass.row(g, x, y, w, 24, accent(), hover, anim());
        g.text(font, label, x + (w - font.width(label)) / 2, y + 7,
                Paint.withAlpha(hover ? accent() : Theme.ink(), fade()), false);
    }

    private String fitTail(String text, int maxWidth) {
        if (font.width(text) <= maxWidth) return text;
        StringBuilder out = new StringBuilder();
        for (int i = text.length() - 1; i >= 0; i--) {
            String next = text.charAt(i) + out.toString();
            if (font.width("…" + next) > maxWidth) break;
            out.insert(0, text.charAt(i));
        }
        return "…" + out;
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
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        if (!Clicks.isLeft(event)) return super.mouseClicked(event, doubleClick);
        int mx = (int) event.x();
        int my = (int) event.y();
        int x = contentX();
        int w = contentW();
        for (int i = 0; i < 3; i++) {
            int fx = fieldX(i);
            int fw = fieldW(i);
            if (mx >= fx && mx <= fx + fw && my >= boxTop(i) && my <= boxTop(i) + 18) {
                commitField();
                active = i;
                edit = values[i];
                return true;
            }
        }
        int half = (w - 6) / 2;
        if (my >= toggleTop() && my <= toggleTop() + 24) {
            if (mx >= x && mx <= x + half) {
                commitField();
                CompanionConfig.setAiCommands(!CompanionConfig.aiCommands());
                notice = CompanionConfig.aiCommands() ? "已允许 AI 发送游戏指令" : "AI 只能聊天，不再执行指令";
                return true;
            }
            if (mx >= x + half + 6 && mx <= x + w) {
                commitField();
                CompanionConfig.setAiChat(!CompanionConfig.aiChat());
                notice = CompanionConfig.aiChat() ? "已允许 AI 替你在公屏发言" : "AI 不会再发公屏消息";
                return true;
            }
        }
        int ay = actionTop();
        if (my >= ay && my <= ay + 24) {
            if (mx >= x && mx <= x + half) {
                commitAll();
                notice = "已发送测试请求，回复会出现在聊天栏";
                AiChat.test();
                return true;
            }
            if (mx >= x + half + 6 && mx <= x + w) {
                commitAll();
                onClose();
                return true;
            }
        }
        commitField();
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean wantsTextInput() {
        return active >= 0;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (active < 0) return super.charTyped(event);
        int cp = event.codepoint();
        if (cp == 0) return true;
        edit += new String(Character.toChars(cp));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (active >= 0) {
            if (key == 256) {
                commitField();
                return true;
            }
            if (key == 259) {
                if (!edit.isEmpty()) edit = edit.substring(0, edit.length() - 1);
                return true;
            }
            if (key == 257 || key == 258 || key == 335) {
                commitField();
                active = (active + 1) % 3;
                edit = values[active];
                return true;
            }
            if (key == 86 && ((event.modifiers() & 2) != 0 || Clicks.ctrlHeld())) {
                String clip = Minecraft.getInstance().keyboardHandler.getClipboard();
                if (clip != null) edit += clip.replace('\n', ' ').replace('\r', ' ');
                return true;
            }
            return true;
        }
        if (key == 256) {
            commitAll();
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    private void commitField() {
        if (active < 0) return;
        values[active] = edit == null ? "" : edit.trim();
        active = -1;
        edit = "";
    }

    private void commitAll() {
        commitField();
        CompanionConfig.setAiBaseUrl(values[0]);
        CompanionConfig.setAiApiKey(values[1]);
        CompanionConfig.setAiModel(values[2]);
    }

    @Override
    public void onClose() {
        commitAll();
        super.onClose();
    }
}
