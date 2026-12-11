package com.xiaolizi.companion;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.MouseButtonEvent;

/**
 * 鼠标键位：26.3 的 GuiEventListener 事件把键位改成 1 起算（左 1、中 2、右 3），
 * 老版本那套 {@code button == 0} 判断在新事件上永远不成立 —— 界面就整体点不动了。
 */
public final class Clicks {

    public static final int LEFT = 1;
    public static final int MIDDLE = 2;
    public static final int RIGHT = 3;

    private Clicks() {
    }

    public static boolean isLeft(MouseButtonEvent event) {
        return event != null && event.button() == LEFT;
    }

    public static boolean isRight(MouseButtonEvent event) {
        // 26.3 把 GLFW 的键位整体加了 1，但中键/右键谁在前面各家说法不一：
        // 两个都当右键收下，中键顶多提前弹一次菜单，不会误操作。
        return event != null && (event.button() == 2 || event.button() == 3);
    }

    /** 真实按键状态；事件里的 modifiers 在部分输入路径会丢，粘贴/快捷键用它兜底。 */
    public static boolean ctrlHeld() {
        return InputConstants.isKeyDown(341) || InputConstants.isKeyDown(345);
    }

    public static boolean shiftHeld() {
        return InputConstants.isKeyDown(340) || InputConstants.isKeyDown(344);
    }
}
