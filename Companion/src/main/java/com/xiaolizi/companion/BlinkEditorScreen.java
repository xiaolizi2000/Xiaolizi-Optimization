package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;

/**
 * 眼睑编辑器：把当前皮肤的脸放大，直接拖动两条眼睑。
 *
 * <p>皮肤眼睛画在哪、眼皮多宽多厚，每张皮肤都不一样，所以这里不写死；
 * 调完按皮肤贴图路径存，换皮肤会读另一套参数。</p>
 */
public final class BlinkEditorScreen extends GlassScreen {

    private static final float FACE_SCALE = 22.0F;

    private BlinkStyle.Entry style;
    private String skinKey = "default";
    private boolean left = true;
    private boolean dragging;
    private int previewX;
    private int previewY;
    private int previewSize;

    private int[] leftBtn = new int[4];
    private int[] rightBtn = new int[4];
    private int[] mirrorBtn = new int[4];
    private int[] widthMinus = new int[4];
    private int[] widthPlus = new int[4];
    private int[] heightMinus = new int[4];
    private int[] heightPlus = new int[4];
    private int[] styleMinus = new int[4];
    private int[] stylePlus = new int[4];
    private int[] colorMinus = new int[4];
    private int[] colorPlus = new int[4];
    private int[] periodMinus = new int[4];
    private int[] periodPlus = new int[4];
    private int[] resetBtn = new int[4];
    private int[] doneBtn = new int[4];

    public BlinkEditorScreen(Screen parent) {
        super(Component.literal("眼睑编辑"), parent);
    }

    @Override
    protected void init() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            this.skinKey = "default";
            this.style = new BlinkStyle.Entry();
            return;
        }
        PlayerSkin skin = mc.player.getSkin();
        this.skinKey = BlinkStyle.key(skin);
        this.style = BlinkStyle.getOrCreate(skin).copy();
    }

    @Override
    protected int panelW() {
        return Math.max(1, Math.min(500, this.width - MARGIN * 2));
    }

    @Override
    protected int panelH() {
        return Math.max(1, Math.min(286, this.height - MARGIN * 2));
    }

    private void layout() {
        int top = listTop() + 8;
        previewSize = Math.round(8 * FACE_SCALE);
        previewX = contentX();
        previewY = top;

        int cx = previewX + previewSize + 16;
        int cw = contentX() + contentW() - cx;
        int row = 22;
        int gap = 6;
        int y = top;
        leftBtn = rect(cx, y, 42, row - 4);
        rightBtn = rect(cx + 46, y, 42, row - 4);
        mirrorBtn = rect(cx + cw - 64, y, 64, row - 4);
        y += row + gap;
        int bw = 22;
        widthMinus = rect(cx, y, bw, row - 4);
        widthPlus = rect(cx + cw - bw, y, bw, row - 4);
        y += row + gap;
        heightMinus = rect(cx, y, bw, row - 4);
        heightPlus = rect(cx + cw - bw, y, bw, row - 4);
        y += row + gap;
        styleMinus = rect(cx, y, bw, row - 4);
        stylePlus = rect(cx + cw - bw, y, bw, row - 4);
        y += row + gap;
        colorMinus = rect(cx, y, bw, row - 4);
        colorPlus = rect(cx + cw - bw, y, bw, row - 4);
        y += row + gap;
        periodMinus = rect(cx, y, bw, row - 4);
        periodPlus = rect(cx + cw - bw, y, bw, row - 4);
        y += row + gap + 2;
        resetBtn = rect(cx, y, 64, 24);
        doneBtn = rect(cx + cw - 64, y, 64, 24);
    }

    private static int[] rect(int x, int y, int w, int h) {
        return new int[]{x, y, w, h};
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        layout();
        drawFrame(g);
        Minecraft mc = Minecraft.getInstance();
        String name = mc.player == null ? "默认皮肤" : mc.player.getName().getString();
        drawHeader(g, "眼睑编辑", name + "，拖动眼睑对准眼睛", skinKey.contains(":") ? "按皮肤保存" : "默认");

        drawPreview(g, mc, mouseX, mouseY);
        drawControls(g, mouseX, mouseY);
        drawFooter(g, "拖动黑条定位，左右眼可分别调；V 再按一次退出，自动保存", STYLE_NAME());
    }

    private String STYLE_NAME() {
        int s = Math.max(0, Math.min(BlinkStyle.STYLE_NAMES.length - 1, style.style));
        return BlinkStyle.STYLE_NAMES[s] + "，" + BlinkStyle.COLOR_NAMES[
                Math.max(0, Math.min(BlinkStyle.COLOR_NAMES.length - 1, style.colorIndex))];
    }

    private void drawPreview(GuiGraphicsExtractor g, Minecraft mc, int mouseX, int mouseY) {
        Paint.shadow(g, previewX, previewY, previewSize, previewSize, 10, 40);
        Paint.roundRect(g, previewX - 4, previewY - 4, previewSize + 8, previewSize + 8, 10, 0xCC10181B);
        Identifier tex = null;
        if (mc.player != null) {
            try {
                tex = mc.player.getSkin().body().texturePath();
            } catch (Throwable ignored) {
            }
        }
        if (tex != null) {
            g.blit(tex, previewX, previewY, previewX + previewSize, previewY + previewSize,
                    8f / 64f, 16f / 64f, 8f / 64f, 16f / 64f);
        } else {
            g.fill(previewX, previewY, previewX + previewSize, previewY + previewSize, 0xFF7A6252);
        }
        for (int i = 1; i < 8; i++) {
            int x = previewX + Math.round(i * FACE_SCALE);
            int y = previewY + Math.round(i * FACE_SCALE);
            g.fill(x, previewY, x + 1, previewY + previewSize, 0x22FFFFFF);
            g.fill(previewX, y, previewX + previewSize, y + 1, 0x22FFFFFF);
        }
        Paint.stroke(g, previewX, previewY, previewSize, previewSize, 4, 0x99DDE8E2);

        drawLidBox(g, style.leftX, style.leftY, style.width, style.height, style.argb(), left);
        drawLidBox(g, style.rightX, style.rightY, style.width, style.height, style.argb(), !left);
    }

    private void drawLidBox(GuiGraphicsExtractor g, float fx, float fy, float w, float h,
                            int color, boolean selected) {
        int x = Math.round(previewX + (fx - w / 2f) * FACE_SCALE);
        int y = Math.round(previewY + (fy - h / 2f) * FACE_SCALE);
        int pw = Math.max(3, Math.round(w * FACE_SCALE));
        int ph = Math.max(2, Math.round(h * FACE_SCALE));
        Paint.roundRect(g, x, y, pw, ph, 2, Paint.withAlpha(color, 230));
        if (selected) Paint.stroke(g, x - 2, y - 2, pw + 4, ph + 4, 3, 0xFF9FE6B8);
    }

    private void drawControls(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        int f = fade();
        drawBtn(g, leftBtn, "左眼", left, mouseX, mouseY, f);
        drawBtn(g, rightBtn, "右眼", !left, mouseX, mouseY, f);
        drawBtn(g, mirrorBtn, "左右镜像", false, mouseX, mouseY, f);

        String w = String.format("宽 %.1f", style.width);
        String h = String.format("高 %.1f", style.height);
        String styleText = "样式 " + BlinkStyle.STYLE_NAMES[Math.max(0, Math.min(2, style.style))];
        String color = "颜色 " + BlinkStyle.COLOR_NAMES[Math.max(0, Math.min(4, style.colorIndex))];
        String period = "间隔 " + style.period + " tick";

        textRow(g, widthMinus, w, "−", "+", f);
        textRow(g, heightMinus, h, "−", "+", f);
        textRow(g, styleMinus, styleText, "−", "+", f);
        textRow(g, colorMinus, color, "−", "+", f);
        textRow(g, periodMinus, period, "−", "+", f);
        drawBtn(g, resetBtn, "重置", false, mouseX, mouseY, f);
        drawBtn(g, doneBtn, "完成", false, mouseX, mouseY, f);
    }

    private void textRow(GuiGraphicsExtractor g, int[] minus, String text, String ml, String pl, int f) {
        drawBtn(g, minus, ml, false, -1, -1, f);
        int[] plus = null;
        if (minus == widthMinus) plus = widthPlus;
        else if (minus == heightMinus) plus = heightPlus;
        else if (minus == styleMinus) plus = stylePlus;
        else if (minus == colorMinus) plus = colorPlus;
        else if (minus == periodMinus) plus = periodPlus;
        if (plus != null) drawBtn(g, plus, pl, false, -1, -1, f);
        int y = minus[1] + 3;
        int cx = minus[0] + minus[2] + 8;
        int cw = (plus == null ? contentX() + contentW() - cx : plus[0] - 8 - cx);
        g.text(font, fit(text, cw), cx, y, Paint.withAlpha(Theme.ink(), f), false);
    }

    private void drawBtn(GuiGraphicsExtractor g, int[] r, String label, boolean active,
                         int mouseX, int mouseY, int fade) {
        boolean hover = mouseX >= r[0] && mouseX <= r[0] + r[2] && mouseY >= r[1] && mouseY <= r[1] + r[3];
        int bgRgb = active ? accent() : 0xFFFFFF;
        int bgAlpha = active ? 190 : (hover ? 54 : 26);
        Paint.roundRect(g, r[0], r[1], r[2], r[3], 6,
                Paint.withAlpha(bgRgb, (int) (bgAlpha * fade / 255f)));
        int color = active ? Paint.withAlpha(0x0E1519, fade) : Paint.withAlpha(Theme.ink(), fade);
        g.text(font, label, r[0] + (r[2] - font.width(label)) / 2, r[1] + (r[3] - 8) / 2, color, false);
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

    private boolean in(int[] r, double x, double y) {
        return x >= r[0] && x <= r[0] + r[2] && y >= r[1] && y <= r[1] + r[3];
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        InputFeedback.screenClick(event);
        if (!Clicks.isLeft(event)) return super.mouseClicked(event, doubleClick);
        double mx = event.x();
        double my = event.y();

        if (in(leftBtn, mx, my)) { left = true; return true; }
        if (in(rightBtn, mx, my)) { left = false; return true; }
        if (in(mirrorBtn, mx, my)) {
            if (left) {
                style.rightX = 8.0F - style.leftX;
                style.rightY = style.leftY;
            } else {
                style.leftX = 8.0F - style.rightX;
                style.leftY = style.rightY;
            }
            save();
            return true;
        }
        if (in(widthMinus, mx, my)) { style.width = clamp(style.width - 0.1F, 0.4F, 5.0F); save(); return true; }
        if (in(widthPlus, mx, my)) { style.width = clamp(style.width + 0.1F, 0.4F, 5.0F); save(); return true; }
        if (in(heightMinus, mx, my)) { style.height = clamp(style.height - 0.05F, 0.15F, 2.5F); save(); return true; }
        if (in(heightPlus, mx, my)) { style.height = clamp(style.height + 0.05F, 0.15F, 2.5F); save(); return true; }
        if (in(styleMinus, mx, my)) { style.style = (style.style + 2) % 3; save(); return true; }
        if (in(stylePlus, mx, my)) { style.style = (style.style + 1) % 3; save(); return true; }
        if (in(colorMinus, mx, my)) { style.colorIndex = (style.colorIndex + 4) % 5; save(); return true; }
        if (in(colorPlus, mx, my)) { style.colorIndex = (style.colorIndex + 1) % 5; save(); return true; }
        if (in(periodMinus, mx, my)) { style.period = Math.max(40, style.period - 20); save(); return true; }
        if (in(periodPlus, mx, my)) { style.period = Math.min(300, style.period + 20); save(); return true; }
        if (in(resetBtn, mx, my)) {
            BlinkStyle.Entry fresh = new BlinkStyle.Entry();
            style.width = fresh.width;
            style.height = fresh.height;
            style.depth = fresh.depth;
            style.style = fresh.style;
            style.colorIndex = fresh.colorIndex;
            style.period = fresh.period;
            style.leftX = fresh.leftX;
            style.leftY = fresh.leftY;
            style.rightX = fresh.rightX;
            style.rightY = fresh.rightY;
            save();
            return true;
        }
        if (in(doneBtn, mx, my)) { onClose(); return true; }

        float fx = (float) ((mx - previewX) / FACE_SCALE);
        float fy = (float) ((my - previewY) / FACE_SCALE);
        if (fx >= 0 && fx <= 8 && fy >= 0 && fy <= 8) {
            float lx = Math.abs(fx - style.leftX);
            float ly = Math.abs(fy - style.leftY);
            float rx = Math.abs(fx - style.rightX);
            float ry = Math.abs(fy - style.rightY);
            if (lx <= style.width / 2f + 0.2f && ly <= style.height / 2f + 0.3f) {
                left = true;
                dragging = true;
            } else if (rx <= style.width / 2f + 0.2f && ry <= style.height / 2f + 0.3f) {
                left = false;
                dragging = true;
            }
            if (dragging) return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (dragging) {
            float fx = clamp((float) ((event.x() - previewX) / FACE_SCALE), 0.0F, 8.0F);
            float fy = clamp((float) ((event.y() - previewY) / FACE_SCALE), 0.0F, 8.0F);
            if (left) {
                style.leftX = fx;
                style.leftY = fy;
            } else {
                style.rightX = fx;
                style.rightY = fy;
            }
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (dragging) {
            dragging = false;
            save();
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == 256) {
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        save();
        Minecraft.getInstance().setScreenAndShow(parent);
    }

    private void save() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        BlinkStyle.Entry stored = BlinkStyle.getOrCreate(mc.player.getSkin());
        stored.leftX = style.leftX;
        stored.leftY = style.leftY;
        stored.rightX = style.rightX;
        stored.rightY = style.rightY;
        stored.width = style.width;
        stored.height = style.height;
        stored.depth = style.depth;
        stored.style = style.style;
        stored.colorIndex = style.colorIndex;
        stored.period = style.period;
        BlinkStyle.save();
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
