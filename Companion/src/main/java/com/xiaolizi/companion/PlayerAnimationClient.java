package com.xiaolizi.companion;

import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.world.entity.player.PlayerModelType;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import java.lang.reflect.Method;

/** 把眨眼图层挂到正版/细手臂两种玩家渲染器上。 */
public final class PlayerAnimationClient {

    private PlayerAnimationClient() {
    }

    public static void addLayers(EntityRenderersEvent.AddLayers event) {
        for (PlayerModelType type : event.getSkins()) {
            AvatarRenderer<AbstractClientPlayer> renderer = event.getPlayerRenderer(type);
            if (renderer == null) continue;
            try {
                Method addLayer = LivingEntityRenderer.class.getDeclaredMethod("addLayer", RenderLayer.class);
                addLayer.setAccessible(true);
                addLayer.invoke(renderer, new BlinkLayer((net.minecraft.client.renderer.entity.RenderLayerParent<net.minecraft.client.renderer.entity.state.AvatarRenderState, net.minecraft.client.model.player.PlayerModel>) renderer));
            } catch (Throwable t) {
                System.out.println("[xl-kids] 眨眼图层挂载失败: " + t);
            }
        }
    }
}
