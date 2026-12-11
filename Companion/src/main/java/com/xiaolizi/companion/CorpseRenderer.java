package com.xiaolizi.companion;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.texture.OverlayTexture;import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import com.mojang.math.Axis;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * 尸体渲染器：自己画 PlayerModel，不经过 AvatarRenderer。
 * 姿态在 setupAnim 之后被强制写死，任何行走/挥手数据都不会进入画面。
 */
public class CorpseRenderer extends EntityRenderer<CorpseEntity, CorpseRenderer.CorpseRenderState> {

    private final PlayerModel wide;
    private final PlayerModel slim;
    private final AvatarRenderState pose = new AvatarRenderState();
    private final Map<String, Supplier<PlayerSkin>> skins = new ConcurrentHashMap<>();

    public CorpseRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.wide = new PlayerModel(context.bakeLayer(ModelLayers.PLAYER), false);
        this.slim = new PlayerModel(context.bakeLayer(ModelLayers.PLAYER_SLIM), true);
        this.shadowRadius = 0.5F;
        this.shadowStrength = 0.6F;
    }

    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(CorpseSystem.CORPSE, CorpseRenderer::new);
    }

    @Override
    public CorpseRenderState createRenderState() {
        return new CorpseRenderState();
    }

    @Override
    public void extractRenderState(CorpseEntity entity, CorpseRenderState state, float partialTick) {
        super.extractRenderState(entity, state, partialTick);
        state.yRot = entity.getYRot();
        state.ownerName = entity.displayOwner();
        state.ownerUuid = entity.displayUuid();
        String key = entity.displayUuid() + "|" + state.ownerName;
        state.skin = skins.computeIfAbsent(key, k -> {
            GameProfile profile = new GameProfile(entity.displayUuid(), state.ownerName);
            try {
                return Minecraft.getInstance().getSkinManager().createLookup(profile, false);
            } catch (Throwable t) {
                return () -> DefaultPlayerSkin.get(entity.displayUuid());
            }
        });
    }

    @Override
    public void submit(CorpseRenderState state, PoseStack poseStack, SubmitNodeCollector collector,
                       CameraRenderState camera) {
        PlayerSkin skin = state.skin == null ? DefaultPlayerSkin.get(state.ownerUuid) : state.skin.get();
        if (skin == null) skin = DefaultPlayerSkin.get(state.ownerUuid);
        PlayerModel model = skin.model() == PlayerModelType.SLIM ? this.slim : this.wide;

        // 固定姿态：站着建模，渲染时整体放倒；四肢在 setupAnim 之后被清零
        this.pose.ageInTicks = 0.0F;
        this.pose.walkAnimationPos = 0.0F;
        this.pose.walkAnimationSpeed = 0.0F;
        this.pose.isCrouching = false;
        this.pose.isFallFlying = false;
        this.pose.isVisuallySwimming = false;
        this.pose.isUsingItem = false;
        this.pose.swimAmount = 0.0F;
        this.pose.speedValue = 0.0F;
        model.setupAnim(this.pose);
        model.head.setRotation(0.0F, 0.0F, 0.0F);
        model.body.setRotation(0.0F, 0.0F, 0.0F);
        model.rightArm.setRotation(0.0F, 0.0F, 0.15F);
        model.leftArm.setRotation(0.0F, 0.0F, -0.15F);
        model.rightLeg.setRotation(0.0F, 0.0F, -0.03F);
        model.leftLeg.setRotation(0.0F, 0.0F, 0.03F);
        model.rightArm.xRot = 0.0F;
        model.leftArm.xRot = 0.0F;
        model.rightLeg.xRot = 0.0F;
        model.leftLeg.xRot = 0.0F;

        poseStack.pushPose();
        poseStack.rotateDegrees(Axis.YP, 180.0F - state.yRot);
        poseStack.rotateDegrees(Axis.XP, 90.0F);
        poseStack.translate(0.0F, -0.9F, -0.15F);
        collector.submitModel(model, this.pose, poseStack,
                RenderTypes.entityCutout(skin.body().texturePath()),
                state.lightCoords, OverlayTexture.NO_OVERLAY, state.outlineColor);
        poseStack.popPose();
    }

    public static class CorpseRenderState extends EntityRenderState {
        public float yRot;
        public String ownerName = "";
        public java.util.UUID ownerUuid = new java.util.UUID(0L, 0L);
        public Supplier<PlayerSkin> skin;
    }
}
