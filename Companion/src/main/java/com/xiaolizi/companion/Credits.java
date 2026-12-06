package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;

/**
 * 制作人员名单的唯一入口：直接开自动滚动的名单（原版 WinScreen 的 credits 模式），
 * 内容就是我们覆盖的 {@code assets/minecraft/texts/credits.json}。
 *
 * <p>第一段是 Xiaolizi Studios，后面接原版中文名单；滚动、跳过、结束全部沿用原版，
 * 所以通关之后自动播的那一份，和这里点开的完全一样。</p>
 */
public final class Credits {

    private Credits() {
    }

    public static void open(Screen parent) {
        Minecraft mc = Minecraft.getInstance();
        Screen back = parent != null ? parent : new TitleScreen();
        mc.setScreenAndShow(new XlWinScreen(false, () -> mc.setScreenAndShow(back)));
    }

    /** 返回界面对象，给需要 preload 的场景用。 */
    public static Screen screen(Screen parent) {
        Minecraft mc = Minecraft.getInstance();
        Screen back = parent != null ? parent : new TitleScreen();
        return new XlWinScreen(false, () -> mc.setScreenAndShow(back));
    }
}
