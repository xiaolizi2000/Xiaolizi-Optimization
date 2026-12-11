package com.xiaolizi.companion;

/**
 * 音乐快捷键：小键盘点歌 + 方向键切歌。
 *
 * <p>小键盘 1~9 直接播第 1~9 首，小键盘 0 上一首，小键盘小数点下一首；
 * 方向键 上/右 下一首，下/左 上一首。游戏里和标题屏都生效，聊天框里不会抢键。</p>
 *
 * <p>键码用 GLFW 的数值（小键盘 1-9 = 321-329，0 = 320，小数点 = 330，
 * 方向键 右262 左263 下264 上265），避开 switch 里引用常量的问题。</p>
 */
public final class MusicKeys {

    private static final int IC = 0;
    private static final int KP_0 = com.mojang.blaze3d.platform.InputConstants.KEY_NUMPAD0;
    private static final int KP_1 = com.mojang.blaze3d.platform.InputConstants.KEY_NUMPAD1;
    private static final int KP_9 = com.mojang.blaze3d.platform.InputConstants.KEY_NUMPAD9;
    private static final int RIGHT = com.mojang.blaze3d.platform.InputConstants.KEY_RIGHT;
    private static final int LEFT = com.mojang.blaze3d.platform.InputConstants.KEY_LEFT;
    private static final int DOWN = com.mojang.blaze3d.platform.InputConstants.KEY_DOWN;
    private static final int UP = com.mojang.blaze3d.platform.InputConstants.KEY_UP;
    /** 26.3 走 SDL scancode，小键盘小数点是 99（InputConstants 无现成常量）。 */
    private static final int KP_DECIMAL = 99;

    private MusicKeys() {
    }

    /** 返回 true 表示这个键被音乐吃掉了。 */
    public static boolean handle(int key) {
        if (!MusicPlayer.enabled()) return false;
        if (key >= KP_1 && key <= KP_9) {
            MusicPlayer.playAt(key - KP_1);
            return true;
        }
        if (key == KP_0 || key == DOWN || key == LEFT) {
            MusicPlayer.previous();
            return true;
        }
        if (key == KP_DECIMAL || key == UP || key == RIGHT) {
            MusicPlayer.next();
            return true;
        }
        return false;
    }

    public static String hint() {
        return "空格 暂停/播放，小键盘 1-9 点歌 / 0 上一首 / . 下一首，↑↓←→ 切歌";
    }
}
