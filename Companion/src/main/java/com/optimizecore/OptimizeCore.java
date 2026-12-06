package com.optimizecore;

import com.optimizecore.client.ClientHooks;
import com.optimizecore.server.ServerTicker;
import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

/**
 * 优化内核入口（原先是一个独立模组 OptimizeCore，现已并入 Xiaolizi's Companion）。
 *
 * <p>不再带 {@code @Mod}：一个 jar 只允许一个模组入口，改由
 * {@code XiaoliziCompanion} 的构造函数调用 {@link #init(IEventBus)} 点火。
 * 三个 mixin 仍由 {@code optimizecore.mixins.json} 声明，挂在本模组清单下。</p>
 */
public final class OptimizeCore {

    /** 保留旧 id，只用于日志和配置文件名，不再注册成独立模组。 */
    public static final String MOD_ID = "optimizecore";
    public static final Logger LOGGER = LogUtils.getLogger();

    private static boolean started;

    private OptimizeCore() {
    }

    public static void init(IEventBus modEventBus) {
        if (started) return;
        started = true;

        OptimizeConfig.load();

        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, ServerTicker::onServerTick);

        if (FMLEnvironment.getDist().isClient()) {
            // 仅在客户端触碰客户端类，避免服务端 ClassNotFound
            ClientHooks.init();
        }

        LOGGER.info("优化内核已并入 Xiaolizi's Companion，初始化完成（MC 26.3 / NeoForge）");
    }
}
