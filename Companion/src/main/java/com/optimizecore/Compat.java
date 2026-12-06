package com.optimizecore;

/**
 * 装了什么大型优化模组，这里统一问一次。
 *
 * <p>Sodium 会自己重写区块与实体的提交路径，我们再叠一层剔除容易两边打架
 * （实体忽隐忽现、区块缝）。检测到它就把自家那两处剔除让开，其余设置照旧。</p>
 */
public final class Compat {

    private static Boolean sodium;

    private Compat() {
    }

    public static boolean sodium() {
        if (sodium == null) {
            boolean v = false;
            try {
                v = net.neoforged.fml.ModList.get().isLoaded("sodium");
            } catch (Throwable ignored) {
            }
            sodium = v;
        }
        return sodium;
    }

    public static String summary() {
        return sodium() ? "Sodium 已适配" : "";
    }
}
