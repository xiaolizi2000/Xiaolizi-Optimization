package com.optimizecore.mixin;

import com.optimizecore.OptimizeConfig;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 远处生物 AI 降频。
 *
 * 原版每个生物每 tick 都要跑一次完整 AI（寻路、目标选择、传感器）。
 * 当生物离所有玩家都很远时，玩家看不到也感知不到，把 AI 降到每 N tick 一次
 * 能显著降低实体 tick 开销，且不会影响玩家身边的战斗手感。
 *
 * require = 0：如果目标方法名在未来版本变化，注入会被静默跳过（等价于关闭该功能），
 * 不会让游戏崩溃。
 */
@Mixin(Mob.class)
public abstract class MobAiThrottleMixin {

    @Inject(method = "serverAiStep", at = @At("HEAD"), cancellable = true, require = 0)
    private void optimizecore$throttleAi(CallbackInfo ci) {
        OptimizeConfig.Values cfg = OptimizeConfig.get();
        if (!cfg.aiThrottle) {
            return;
        }
        int skip = Math.max(1, cfg.aiThrottleSkipRate);
        if (skip <= 1) {
            return;
        }

        Mob self = (Mob) (Object) this;
        Level level = self.level();
        if (level == null) {
            return;
        }
        double maxDistanceSq = cfg.aiThrottleDistance * cfg.aiThrottleDistance;

        // 只要附近有玩家就正常跑 AI
        for (Player player : level.players()) {
            if (player.distanceToSqr(self) <= maxDistanceSq) {
                return;
            }
        }

        // 用实体 id 做相位偏移，避免同一时刻所有生物一起跑 AI 造成尖峰
        if ((self.tickCount + self.getId()) % skip != 0) {
            ci.cancel();
        }
    }
}
