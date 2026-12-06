package com.xiaolizi.companion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 基岩版那款"纸娃娃"：游戏里屏幕角落一个立着的自己，跟着走路摆手摆腿、蹲下、抬头低头。
 *
 * <p>朝向按原版背包预览的做法（{@code InventoryScreen.extractEntityInInventoryFollowsMouse}）：
 * 身体恒为 180° 正面朝屏幕，头不再跟着身体转，所以任何时候看到的都是脸，不会转成后脑勺或侧脸。</p>
 *
 * <p>只在"真正在游戏里"时绘制：打开任何界面（背包、设置、聊天、死亡）或按 F1 隐藏 HUD 时都不出现，
 * 也就不会盖在 GUI 上面。</p>
 */
public final class PaperDoll {

    /** 纸娃娃的"观感高度"占九格皮肤的 1.8 格，scale 换算见 {@link #render}。 */
    private static final float MODEL_HEIGHT = 1.8f;

    /** 左上角时给模组 HUD 面板让出的最小高度；实际按面板行数动态加高。 */
    private static final int HUD_CLEARANCE = 82;

    private PaperDoll() {
    }

    public static void render(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || !CompanionConfig.dollEnabled()) return;
        // 只在游戏内画：标题屏、任何界面打开时都不画（F1 隐藏 HUD 时本回调也不会触发）
        if (mc.gui == null || mc.gui.screen() != null || mc.gui.overlay() != null || mc.gameMode == null) return;
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || p.isSpectator()) return;

        try {
            // 原版背包预览用 1.0 的部分刻，避免第一人称下手部摆动被插值放大
            EntityRenderState raw = mc.getEntityRenderDispatcher().getRenderer(p).createRenderState(p, 1.0f);
            if (!(raw instanceof LivingEntityRenderState st)) return;

            // 原版预览的摆法：身体 180° = 正面朝向镜头；头相对身体 0° = 脸始终朝前
            st.bodyRot = 180f;
            st.yRot = 0f;
            // 头只跟着玩家俯仰小幅点头，左右不再扭（扭了就会看到侧脸/后脑勺）
            st.xRot = Mth.clamp(p.getXRot(), -35f, 35f);

            // 原版归一化：把碰撞箱除以缩放、缩放归 1，否则 GUI 里的高矮会跟实体本身打架
            if (st.scale > 0.0001f) {
                st.boundingBoxWidth /= st.scale;
                st.boundingBoxHeight /= st.scale;
                st.scale = 1f;
            }
            // 世界里的落地阴影/描边在 GUI 里会变成一大团脏影，原版背包也这么清掉
            st.shadowPieces.clear();
            st.outlineColor = 0;

            int h = CompanionConfig.dollHeight();
            float scale = h / MODEL_HEIGHT;
            // 裁剪框得留余量：模型居中在框里，框小了会把头顶/脚底直接切平
            int boxW = Math.round(h * 0.98f);
            int boxH = Math.round(h * 1.30f);

            boolean right = "right".equals(CompanionConfig.dollPos());
            boolean hudLeft = CompanionConfig.hudEnabled() && !"right".equals(CompanionConfig.hudPos());
            int clearance = Math.max(HUD_CLEARANCE, HudOverlay.lastPanelHeight() + 8);
            int top = right || !hudLeft ? 10 : 10 + clearance;
            int x0 = right ? g.guiWidth() - 10 - boxW : 10;
            int y0 = top;
            x0 = Math.max(0, Math.min(Math.max(0, g.guiWidth() - boxW), x0 + CompanionConfig.dollOffsetX()));
            y0 = Math.max(0, Math.min(Math.max(0, g.guiHeight() - boxH), y0 + CompanionConfig.dollOffsetY()));
            int x1 = x0 + boxW;
            int y1 = y0 + boxH;

            Quaternionf flip = new Quaternionf().rotateZ((float) Math.PI);
            g.entity(st, scale, new Vector3f(0f, st.boundingBoxHeight / 2f, 0f),
                    flip, new Quaternionf(), x0, y0, x1, y1);
        } catch (Throwable t) {
            // 渲染层永远不该把游戏带走
        }
    }
}
