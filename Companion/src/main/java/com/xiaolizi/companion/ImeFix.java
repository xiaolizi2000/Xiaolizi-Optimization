package com.xiaolizi.companion;

import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import org.lwjgl.sdl.SDLKeyboard;
import org.lwjgl.sdl.SDLProperties;
import org.lwjgl.sdl.SDL_Rect;
import org.lwjgl.sdl.SDLVideo;
import org.lwjgl.system.MemoryStack;

import java.lang.reflect.Field;

/**
 * 把聊天框的「文本输入区域」按窗口像素坐标重新告诉 SDL。
 *
 * <p>原版 {@code EditBox} 传的是 GUI 缩放坐标，GUI Scale 不是 1 时
 * 系统输入法的候选窗会被放到左上角甚至屏幕外，看起来像“候选不显示”。
 * 这里每帧按窗口实际像素把光标附近的一块区域设回去，让 Windows
 * 自己的候选窗跟着聊天框走。</p>
 */
final class ImeFix {

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("xiaolizi-companion");
    private static Field chatInputField;
    private static boolean logged;

    private ImeFix() {
    }

    static void apply(ChatScreen screen) {
        try {
            Minecraft mc = Minecraft.getInstance();
            Window window = mc.getWindow();
            if (window == null) return;
            long handle = window.handle();
            if (handle == 0L) return;

            EditBox box = inputOf(screen);
            if (box == null || !box.isFocused()) return;

            int guiW = Math.max(1, window.getGuiScaledWidth());
            int guiH = Math.max(1, window.getGuiScaledHeight());
            int pxW = Math.max(1, window.getWidth());
            int pxH = Math.max(1, window.getHeight());
            double sx = pxW / (double) guiW;
            double sy = pxH / (double) guiH;

            // 输入框左边缘到光标之间给一块区域；高度按一行字高。
            int x = (int) Math.round(box.getX() * sx);
            int y = (int) Math.round(box.getY() * sy);
            int w = Math.max(1, (int) Math.round(box.getWidth() * sx));
            int h = Math.max(1, (int) Math.round(Math.max(9, box.getHeight()) * sy));

            try (MemoryStack stack = MemoryStack.stackPush()) {
                SDL_Rect.Buffer rect = SDL_Rect.malloc(1, stack);
                rect.x(x).y(y).w(w).h(h);
                SDLKeyboard.SDL_SetTextInputArea(handle, rect, 0);
            }

            if (!logged) {
                logged = true;
                LOG.info(
                        "[xl-ime] 聊天框输入区域 GUI={}x{} px={}x{} scale={}x{} area={},{},{},{}",
                        guiW, guiH, pxW, pxH, sx, sy, x, y, w, h);
            }
        } catch (Throwable ignored) {
        }
    }

    /** SDL 的窗口句柄是 SDL_Window*，IMM32 要的是 Win32 HWND，这里转一下。 */
    static long hwnd(Window window) {
        try {
            long sdlWindow = window.handle();
            if (sdlWindow == 0L) return 0L;
            int props = SDLVideo.SDL_GetWindowProperties(sdlWindow);
            if (props == 0) return 0L;
            return SDLProperties.SDL_GetPointerProperty(
                    props, SDLVideo.SDL_PROP_WINDOW_WIN32_HWND_POINTER, 0L);
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    static EditBox inputOf(ChatScreen screen) {        try {
            if (chatInputField == null) {
                chatInputField = ChatScreen.class.getDeclaredField("input");
                chatInputField.setAccessible(true);
            }
            Object value = chatInputField.get(screen);
            return value instanceof EditBox box ? box : null;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
