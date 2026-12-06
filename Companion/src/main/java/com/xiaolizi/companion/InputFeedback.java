package com.xiaolizi.companion;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

import java.util.ArrayDeque;
import java.util.Iterator;

/** Lightweight, global input feedback for keyboard and mouse actions. */
public final class InputFeedback {

    private static final long KEY_DURATION_MS = 760;
    private static final long RIPPLE_DURATION_MS = 480;
    private static final long HIT_MARKER_MS = 190;
    private static final ArrayDeque<Ripple> RIPPLES = new ArrayDeque<>();
    private static String lastKey = "";
    private static long keyPressedAt;
    private static long lastRippleAt;
    private static int lastRippleX = Integer.MIN_VALUE;
    private static int lastRippleY = Integer.MIN_VALUE;
    private static LivingEntity hitTarget;
    private static float hitTargetHealth;
    private static long hitTargetAt;
    private static long hitMarkerAt;

    private record Ripple(int x, int y, long startedAt) {
    }

    private InputFeedback() {
    }

    public static void onScreenKey(ScreenEvent.KeyPressed.Pre event) {
        recordKey(event.getKeyEvent());
    }

    public static void onWorldKey(InputEvent.Key event) {
        if (event.getAction() == 1) recordKey(event.getKeyEvent());
    }

    public static void onScreenClick(ScreenEvent.MouseButtonPressed.Pre event) {
        addRipple((int) event.getMouseX(), (int) event.getMouseY());
    }

    /** 界面自己重写了 mouseClicked、又没走基类事件时，在方法开头显式调一次。 */
    public static void screenClick(MouseButtonEvent event) {
        addRipple((int) event.x(), (int) event.y());
    }

    public static void onWorldClick(InputEvent.MouseButton.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getAction() != 1) return;
        boolean screen = mc.gui.screen() != null;
        // 游戏内（鼠标已锁定）不画点击涟漪，避免落在准心处；界面里仍保留
        if (!screen && mc.mouseHandler.isMouseGrabbed()) return;
        int x;
        int y;
        if (!screen) {
            x = (int) mc.mouseHandler.getScaledXPos(mc.getWindow());
            y = (int) mc.mouseHandler.getScaledYPos(mc.getWindow());
        } else {
            x = (int) mc.mouseHandler.getScaledXPos(mc.getWindow());
            y = (int) mc.mouseHandler.getScaledYPos(mc.getWindow());
        }
        addRipple(x, y);
    }

    /** 玩家按下攻击键且准心对着生物时，记下目标；下一 tick 确认真的掉血再出命中反馈。 */
    public static void onAttack(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isAttack()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.gui.screen() != null) return;
        if (!(mc.crosshairPickEntity instanceof LivingEntity living) || living == mc.player) return;
        if (!living.isAlive() || living.isSpectator()) return;
        if (mc.player.distanceToSqr(living) > 36.0) return;
        hitTarget = living;
        hitTargetHealth = living.getHealth();
        hitTargetAt = System.currentTimeMillis();
    }

    /** 攻击后 1~3 tick 内确认目标掉血（或进入受击状态），避免空挥也出命中标记。 */
    public static void onClientTick(ClientTickEvent.Post event) {
        if (hitTarget == null) return;
        long now = System.currentTimeMillis();
        if (now - hitTargetAt < 55) return;
        boolean damaged = hitTarget.hurtTime > 0
                || hitTarget.getHealth() < hitTargetHealth - 1.0E-4f
                || hitTarget.getHealth() <= 0f;
        if (damaged) {
            hitMarkerAt = now;
            hitTarget = null;
        } else if (now - hitTargetAt > 260) {
            hitTarget = null;
        }
    }

    private static void addRipple(int x, int y) {
        long now = System.currentTimeMillis();
        // 界面点击可能同时走 ScreenEvent 和 InputEvent，同一次点击只留一个涟漪
        if (now - lastRippleAt < 25 && x == lastRippleX && y == lastRippleY) return;
        lastRippleAt = now;
        lastRippleX = x;
        lastRippleY = y;
        if (RIPPLES.size() >= 5) RIPPLES.removeFirst();
        RIPPLES.addLast(new Ripple(x, y, now));
    }

    public static void renderScreen(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        render(graphics, mouseX, mouseY);
    }

    public static void renderHud(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() != null) return;
        long now = System.currentTimeMillis();
        // 世界内只保留按键提示和命中标记，不再画鼠标点击涟漪
        renderKeyBadge(event.getGuiGraphics(), now);
        renderHitMarker(event.getGuiGraphics(), now);
    }

    private static void recordKey(KeyEvent event) {
        String label = keyLabel(event);
        if (label.isEmpty()) return;
        lastKey = label;
        keyPressedAt = System.currentTimeMillis();
    }

    private static String keyLabel(KeyEvent event) {
        InputConstants.Key key = InputConstants.getKey(event);
        if (key == InputConstants.UNKNOWN) return "";
        String name = key.getDisplayName().getString();
        if (name.isBlank()) return "";
        // 太长的修饰键本地化名（例如「左 Shift」）保留完整，超宽时由徽标自己撑开
        return name.length() > 9 ? key.getName().toUpperCase() : name;
    }

    private static void render(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        long now = System.currentTimeMillis();
        renderRipples(g, now);
        renderKeyBadge(g, now);
        renderCursor(g, mouseX, mouseY, now);
    }

    private static void renderRipples(GuiGraphicsExtractor g, long now) {
        Iterator<Ripple> iterator = RIPPLES.iterator();
        while (iterator.hasNext()) {
            Ripple ripple = iterator.next();
            float t = (now - ripple.startedAt()) / (float) RIPPLE_DURATION_MS;
            if (t >= 1f) {
                iterator.remove();
                continue;
            }
            float eased = Paint.easeOut(t);
            int radius = 7 + Math.round(24 * eased);
            int alpha = Math.round(165 * (1f - t) * (1f - t));
            int color = Paint.withAlpha(LauncherInfo.accentColor(), alpha);
            Paint.stroke(g, ripple.x() - radius, ripple.y() - radius, radius * 2, radius * 2,
                    radius, color);
            int inner = Math.max(3, radius - 7);
            Paint.stroke(g, ripple.x() - inner, ripple.y() - inner, inner * 2, inner * 2,
                    inner, Paint.withAlpha(0xFFFFFF, alpha / 2));
            if (t < 0.22f) {
                int dot = 2 + Math.round(3 * (1f - t / 0.22f));
                Paint.roundRect(g, ripple.x() - dot, ripple.y() - dot, dot * 2, dot * 2,
                        dot, Paint.withAlpha(0xFFFFFF, alpha));
            }
        }
    }

    /** 命中反馈：准心外圈短暂弹出四道对角线，像 FPS 的 hit marker。 */
    private static void renderHitMarker(GuiGraphicsExtractor g, long now) {
        if (hitMarkerAt <= 0L) return;
        long elapsed = now - hitMarkerAt;
        if (elapsed < 0L || elapsed >= HIT_MARKER_MS) return;
        float t = elapsed / (float) HIT_MARKER_MS;
        int alpha = Math.round(240 * (1f - t) * (1f - t));
        int cx = g.guiWidth() / 2;
        int cy = g.guiHeight() / 2;
        int gap = 3 + Math.round(3 * Paint.easeOut(t));
        int length = 5 + Math.round(4 * t);
        int thickness = 2;
        int color = Paint.withAlpha(0xFFFFFF, alpha);
        int shadow = Paint.withAlpha(0x000000, alpha / 2);
        for (int i = 0; i < length; i++) {
            int d = gap + i;
            // 右下
            g.fill(cx + d + 1, cy + d + 1, cx + d + 1 + thickness, cy + d + 1 + thickness, shadow);
            g.fill(cx + d, cy + d, cx + d + thickness, cy + d + thickness, color);
            // 左下
            g.fill(cx - d - 1, cy + d + 1, cx - d - 1 + thickness, cy + d + 1 + thickness, shadow);
            g.fill(cx - d - thickness, cy + d, cx - d, cy + d + thickness, color);
            // 右上
            g.fill(cx + d + 1, cy - d - 1, cx + d + 1 + thickness, cy - d - 1 + thickness, shadow);
            g.fill(cx + d, cy - d - thickness, cx + d + thickness, cy - d, color);
            // 左上
            g.fill(cx - d - 1, cy - d - 1, cx - d - 1 + thickness, cy - d - 1 + thickness, shadow);
            g.fill(cx - d - thickness, cy - d - thickness, cx - d, cy - d, color);
        }
    }

    private static void renderKeyBadge(GuiGraphicsExtractor g, long now) {
        if (!CompanionConfig.keyBadgeEnabled()) return;
        long elapsed = now - keyPressedAt;
        if (lastKey.isEmpty() || elapsed < 0 || elapsed >= KEY_DURATION_MS) return;
        float progress = elapsed / (float) KEY_DURATION_MS;
        float enter = Paint.easeOut(Math.min(1f, elapsed / 150f));
        float fade = progress < 0.55f ? 1f : 1f - Paint.easeOut((progress - 0.55f) / 0.45f);
        int alpha = Math.round(235 * fade);
        int labelWidth = Math.max(18, Minecraft.getInstance().font.width(lastKey) + 10);
        int width = labelWidth + 34;
        int height = 30;
        int x = (g.guiWidth() - width) / 2;
        int y = 10 - Math.round(12 * (1f - enter));
        int accent = Paint.withAlpha(LauncherInfo.accentColor(), alpha);
        Paint.shadow(g, x, y, width, height, 10, Math.round(40 * fade));
        Paint.roundRect(g, x, y, width, height, 10, Paint.withAlpha(0x11191B, Math.round(225 * fade)));
        Paint.roundRect(g, x + 1, y + 1, width - 2, height - 2, 9,
                Paint.withAlpha(0xFFFFFF, Math.round(12 * fade)));
        Paint.roundRect(g, x + 8, y + 6, labelWidth, 18, 5, Paint.withAlpha(LauncherInfo.accentColor(), Math.round(42 * fade)));
        Paint.stroke(g, x + 8, y + 6, labelWidth, 18, 5, Paint.withAlpha(LauncherInfo.accentColor(), Math.round(150 * fade)));
        g.centeredText(Minecraft.getInstance().font, lastKey, x + 8 + labelWidth / 2, y + 11,
                Paint.withAlpha(0xFFFFFF, alpha));
        Paint.roundRect(g, x + width - 8, y + 8, 2, 14, 1, accent);
    }

    private static void renderCursor(GuiGraphicsExtractor g, int mouseX, int mouseY, long now) {
        if (mouseX < 0 || mouseY < 0 || RIPPLES.isEmpty()) return;
        long elapsed = now - RIPPLES.getLast().startedAt();
        if (elapsed < 0 || elapsed >= 220) return;
        float t = elapsed / 220f;
        int alpha = Math.round(80 * (1f - t));
        int radius = 3 + Math.round(4 * Paint.easeOut(t));
        Paint.stroke(g, mouseX - radius, mouseY - radius, radius * 2, radius * 2,
                radius, Paint.withAlpha(0xFFFFFF, alpha));
    }
}


