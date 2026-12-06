package com.optimizecore.server;

import com.optimizecore.OptimizeConfig;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * 服务端 tick 分发器：统一按固定间隔调度各优化任务，避免每 tick 都做重活。
 */
public final class ServerTicker {

    private static long serverTick;

    private ServerTicker() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        serverTick++;
        OptimizeConfig.Values cfg = OptimizeConfig.get();

        if (cfg.itemMerge) {
            int interval = Math.max(1, cfg.itemMergeIntervalTicks);
            if (serverTick % interval == 0L) {
                ItemMergeTask.run(event.getServer());
            }
        }
    }
}
