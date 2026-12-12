package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;

/**
 * 没在文本框里时主动关掉 SDL 的文本输入。
 *
 * <p>MC 26.3 有个毛病：世界里的 W/A/S/D 也会被系统输入法吃掉，
 * 走动时后台攒出一串 composition，等打开聊天框再一次性倒进来。
 * 这里在“当前界面没有聚焦的输入框”时调用原版自己的
 * {@code TextInputManager.stopTextInput()}，让输入法彻底休眠；
 * 一旦点进聊天框 / 搜索框，原版会自己重新 start。</p>
 */
final class ImeGate {

    /** 自绘输入框的界面自己报告“现在要收键盘文字”，不依赖 Screen.getFocused()。 */
    interface TextInputOwner {
        boolean wantsTextInput();
    }

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("xiaolizi-companion");
    private static boolean textWasFocused = true;
    private static long savedIme = -1L;

    private ImeGate() {
    }

    static void tick(Minecraft mc) {
        try {
            boolean focused = false;
            boolean customText = false;
            Screen screen = mc.gui.screen();
            if (screen != null) {
                boolean editBoxFocused = screen.getFocused() instanceof EditBox;
                customText = screen instanceof TextInputOwner owner && owner.wantsTextInput();
                focused = editBoxFocused || customText;
                // 自绘输入框没有注册 EditBox，原版不会替我们打开 SDL 文本输入；
                // 只挂 IME 上下文还不够，必须显式 start，否则收不到任何字符。
                if (customText && !editBoxFocused) {
                    mc.textInputManager().startTextInput(screen);
                }
            }
            if (focused != textWasFocused) {
                textWasFocused = focused;
                long hwnd = ImeFix.hwnd(mc.getWindow());
                if (!focused) {
                    ImeCandidates.cancelComposition(mc);
                    long old = ImeCandidates.detachIme(hwnd);
                    if (old != 0L) savedIme = old;
                    mc.textInputManager().stopTextInput();
                    LOG.info("[xl-ime] gate off hwnd={} old={} saved={}", hwnd, old, savedIme);
                } else {
                    long ctx = savedIme;
                    if (ctx <= 0L) ctx = ImeCandidates.ensureIme(hwnd);
                    ImeCandidates.attachIme(hwnd, ctx);
                    savedIme = -1L;
                    LOG.info("[xl-ime] gate on hwnd={} ctx={}", hwnd, ctx);
                }
            }
        } catch (Throwable ignored) {
        }
    }
}
