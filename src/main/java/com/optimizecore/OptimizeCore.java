package com.optimizecore;

import com.optimizecore.client.ClientHooks;
import com.optimizecore.server.ServerTicker;
import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

/**
 * OptimizeCore 主入口。
 *
 * 构造函数参数 (IEventBus, ModContainer) 由 FML 注入，
 * 是 NeoForge 4.x（含 26.3）推荐的写法。
 */
@Mod(OptimizeCore.MOD_ID)
public final class OptimizeCore {

    public static final String MOD_ID = "optimizecore";
    public static final Logger LOGGER = LogUtils.getLogger();

    public OptimizeCore(IEventBus modEventBus, ModContainer modContainer) {
        OptimizeConfig.load();

        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, ServerTicker::onServerTick);

        if (FMLEnvironment.getDist().isClient()) {
            // 仅在客户端触碰客户端类，避免服务端 ClassNotFound
            ClientHooks.init();
        }

        LOGGER.info("OptimizeCore 初始化完成（MC 26.3 / NeoForge）");
    }
}
