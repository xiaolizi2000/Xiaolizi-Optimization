package com.optimizecore.mixin;

import com.optimizecore.OptimizeConfig;
import com.optimizecore.client.DistanceLimitedIterable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 实体渲染剔除（客户端）。
 *
 * <p>26.3 把"从世界收集待渲染实体"这一步搬进了
 * {@code LevelExtractor#extractVisibleEntities}，它唯一的数据来源就是
 * {@code ClientLevel#entitiesForRendering()}。这里把距离过远的实体过滤掉，
 * 后面的抽取渲染状态、提交绘制命令整条链路都省了——26.3 上性价比最高的客户端剔除点。</p>
 *
 * <p>{@code require = 0}：以后版本若挪动这处调用，注入会被跳过（等于关闭该功能），不会让游戏崩溃。</p>
 */
@Mixin(LevelExtractor.class)
public abstract class LevelRendererEntityCullMixin {

    @Redirect(
            method = "extractVisibleEntities",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/multiplayer/ClientLevel;entitiesForRendering()Ljava/lang/Iterable;"
            ),
            require = 0
    )
    private Iterable<Entity> optimizecore$cullDistantEntities(ClientLevel level) {
        Iterable<Entity> all = level.entitiesForRendering();

        // 装了 Sodium 就让它管：两边同时剔同一批实体会互相打脸
        if (com.optimizecore.Compat.sodium()) {
            return all;
        }

        OptimizeConfig.Values cfg = OptimizeConfig.get();
        if (!cfg.entityCull || cfg.entityCullDistance <= 0.0D) {
            return all;
        }

        Minecraft minecraft = Minecraft.getInstance();
        Player player = minecraft.player;
        if (player == null) {
            return all;
        }

        return new DistanceLimitedIterable(all, player, cfg.entityCullDistance * cfg.entityCullDistance);
    }
}


