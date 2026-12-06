package com.optimizecore.client;

import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * 客户端事件注册。只能由 OptimizeCore 在 dist == CLIENT 分支里调用，
 * 否则专用服务器上会因加载客户端类而崩溃。
 */
public final class ClientHooks {

    private ClientHooks() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, ClientHooks::onClientTick);
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        ParticleBudget.resetForTick();
    }
}
