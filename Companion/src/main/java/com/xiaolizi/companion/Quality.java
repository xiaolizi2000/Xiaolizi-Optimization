package com.xiaolizi.companion;

import java.util.Locale;

/**
 * 画质档位：认出来是软件渲染（llvmpipe / softpipe / SwiftShader / 远程桌面基本渲染）
 * 就把贵的层砍掉。这类环境下每一个 fill 都是 CPU 在填像素，全屏模糊更是灾难。
 */
public final class Quality {

    private static Boolean soft;

    private Quality() {
    }

    /** 是否是软件光栅化（没有真显卡在用）。 */
    public static boolean soft() {
        if (soft != null) return soft;
        boolean s = false;
        try {
            String r = org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_RENDERER);
            if (r != null) {
                String l = r.toLowerCase(Locale.ROOT);
                s = l.contains("llvmpipe") || l.contains("softpipe") || l.contains("swiftshader")
                        || l.contains("software") || l.contains("basic render");
            }
        } catch (Throwable ignored) {
            // 拿不到就当有显卡，别把正常机器降档了
        }
        soft = s;
        return s;
    }

    /** 渐变分段步长：软渲染下画粗一点，少几百次 fill。 */
    public static int gradientStep() {
        return soft() ? 6 : 3;
    }
}
