package com.xiaolizi.companion;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.UvMapping;
import net.minecraft.resources.Identifier;

/**
 * 眨眼：在皮肤脸部坐标上放两条可自定义的眼睑。
 *
 * <p>位置、宽高、厚度、样式、颜色、频率都按皮肤存进 {@code config/xiaolizi-blink.json}，
 * 用 V 键打开编辑器直接拖。渲染时只叠一层模型，不改皮肤、不改动作。</p>
 */
public class BlinkLayer extends RenderLayer<AvatarRenderState, PlayerModel> {

    private static final Identifier WHITE =
            Identifier.fromNamespaceAndPath(XiaoliziCompanion.MODID, "textures/entity/eyelid_white.png");
    private static final float BASE_W = 2.2F;
    private static final float BASE_H = 0.55F;
    private static final UvMapping UV = new UvMapping() {
        @Override
        public float getU(float u) {
            return u;
        }

        @Override
        public float getV(float v) {
            return v;
        }
    };

    private final ModelPart leftLid;
    private final ModelPart rightLid;

    public BlinkLayer(RenderLayerParent<AvatarRenderState, PlayerModel> renderer) {
        super(renderer);
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();
        PartDefinition left = root.addOrReplaceChild("left", mainCube(), PartPose.ZERO);
        PartDefinition right = root.addOrReplaceChild("right", mainCube(), PartPose.ZERO);
        lash(left, "lashL", -0.92F, 0.26F);
        lash(left, "lashR", 0.85F, 0.22F);
        lash(right, "lashL", -0.92F, 0.26F);
        lash(right, "lashR", 0.85F, 0.22F);
        ModelPart base = root.bake(16, 16);
        this.leftLid = base.getChild("left");
        this.rightLid = base.getChild("right");
    }

    private static CubeListBuilder mainCube() {
        return CubeListBuilder.create().texOffs(0, 0)
                .addBox(-BASE_W / 2f, -BASE_H / 2f, -0.03F, BASE_W, BASE_H, 0.06F);
    }

    private static void lash(PartDefinition parent, String name, float x, float len) {
        parent.addOrReplaceChild(name,
                CubeListBuilder.create().texOffs(0, 0).addBox(-0.035F, 0.0F, -0.025F, 0.07F, len, 0.05F),
                PartPose.offset(x, BASE_H / 2f - 0.02F, 0.0F));
    }

    @Override
    public void submit(PoseStack poseStack, SubmitNodeCollector collector, int light,
                       AvatarRenderState state, float limbSwing, float partialTick) {
        if (state.isInvisible || state.isSpectator) return;
        if (!state.headEquipment.isEmpty()) return;
        if (!CompanionConfig.kidsBlink()) return;

        BlinkStyle.Entry style = BlinkStyle.get(state.skin);
        int period = Math.max(40, style.period);
        float phase = ((state.ageInTicks + partialTick + state.id * 13.0F) % period) / period;
        float window = 4.0F / period;
        if (phase > window) return;
        float blink = (float) Math.sin(phase / window * Math.PI);
        if (blink <= 0.05F) return;

        PlayerModel model = getParentModel();
        poseStack.pushPose();
        model.head.translateAndRotate(poseStack);
        drawLid(collector, poseStack, light, leftLid, style, true, blink);
        drawLid(collector, poseStack, light, rightLid, style, false, blink);
        poseStack.popPose();
    }

    private void drawLid(SubmitNodeCollector collector, PoseStack poseStack, int light,
                         ModelPart part, BlinkStyle.Entry style, boolean left, float blink) {
        int rgb = style.argb();
        int alpha = (rgb >>> 24) & 0xFF;
        if (style.style == BlinkStyle.STYLE_SOFT) alpha = Math.min(alpha, 130);
        int color = (alpha << 24) | (rgb & 0xFFFFFF);

        part.x = (left ? style.leftX : style.rightX) - 4.0F;
        part.y = (left ? style.leftY : style.rightY) - 4.0F;
        part.z = -4.0F - style.depth;
        part.xScale = Math.max(0.2F, style.width / BASE_W);
        part.yScale = Math.max(0.18F, style.height / BASE_H) * blink;
        part.visible = true;

        ModelPart lash = part.getChild("lashL");
        ModelPart lash2 = part.getChild("lashR");
        boolean showLash = style.style == BlinkStyle.STYLE_LASH;
        lash.visible = showLash;
        lash2.visible = showLash;

        collector.submitModelPart(part, poseStack, RenderTypes.entityTranslucent(WHITE),
                light, OverlayTexture.NO_OVERLAY, UV, color);
    }
}
