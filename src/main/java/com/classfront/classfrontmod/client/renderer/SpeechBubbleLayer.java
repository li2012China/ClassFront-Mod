package com.classfront.classfrontmod.client.renderer;

import com.classfront.classfrontmod.entity.RecruitEntity;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import org.joml.Matrix4f;

/**
 * 说话气泡（BlockFront 的「张嘴」在纯音频模组里没有嘴模型，用头顶气泡代替）。
 *
 * <p>当 {@link RecruitEntity#getSpeakingTicks()} &gt; 0 时在头顶画一个永远朝向相机的椭圆气泡
 * （椭圆旋转对称，无需精确 billboard 也能正对镜头）。纯几何绘制，不依赖任何贴图资源。</p>
 */
public class SpeechBubbleLayer extends RenderLayer<RecruitEntity, RecruitRenderer.RecruitModel> {

    private static final RenderType BUBBLE = RenderType.create(
            "cf_speech_bubble",
            DefaultVertexFormat.POSITION_COLOR,
            VertexFormat.Mode.TRIANGLES,
            256,
            false,
            true,
            RenderType.CompositeState.builder()
                    .setShaderState(RenderType.POSITION_COLOR_SHADER)
                    .setTransparencyState(RenderType.TRANSLUCENT_TRANSPARENCY)
                    .setCullState(RenderType.NO_CULL)
                    .createCompositeState(false));

    public SpeechBubbleLayer(RenderLayerParent<RecruitEntity, RecruitRenderer.RecruitModel> parent) {
        super(parent);
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffer, int packedLight,
                       RecruitEntity entity, float limbSwing, float limbSwingAmount,
                       float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
        if (entity.getSpeakingTicks() <= 0) {
            return;
        }
        poseStack.pushPose();
        // 头顶上方
        poseStack.translate(0.0F, entity.getBbHeight() + 0.35F, 0.0F);
        float scale = 0.26F;
        poseStack.scale(scale, scale, scale);
        Matrix4f mat = poseStack.last().pose();
        VertexConsumer vc = buffer.getBuffer(BUBBLE);

        // 深灰描边：先画一圈略大的暗椭圆
        drawFilledEllipse(vc, mat, 0.0F, 0.0F, 1.14F, 0.94F, 48, 48, 52, 255);
        // 白底
        drawFilledEllipse(vc, mat, 0.0F, 0.0F, 1.0F, 0.8F, 255, 255, 255, 220);
        // 小尾巴（朝下的三角）
        drawTail(vc, mat);

        poseStack.popPose();
    }

    private static void drawFilledEllipse(VertexConsumer vc, Matrix4f mat,
                                          float cx, float cy, float rx, float ry,
                                          int r, int g, int b, int a) {
        final int seg = 16;
        float[] xs = new float[seg];
        float[] ys = new float[seg];
        for (int i = 0; i < seg; i++) {
            double ang = Math.PI * 2.0 * i / seg;
            xs[i] = cx + (float) Math.cos(ang) * rx;
            ys[i] = cy + (float) Math.sin(ang) * ry;
        }
        for (int i = 0; i < seg; i++) {
            int j = (i + 1) % seg;
            vertex(vc, mat, cx, cy, r, g, b, a);
            vertex(vc, mat, xs[i], ys[i], r, g, b, a);
            vertex(vc, mat, xs[j], ys[j], r, g, b, a);
        }
    }

    private static void drawTail(VertexConsumer vc, Matrix4f mat) {
        int r = 48, g = 48, b = 52, a = 255;
        vertex(vc, mat, -0.22F, -0.72F, r, g, b, a);
        vertex(vc, mat, 0.22F, -0.72F, r, g, b, a);
        vertex(vc, mat, 0.0F, -1.35F, r, g, b, a);
    }

    private static void vertex(VertexConsumer vc, Matrix4f mat, float x, float y,
                               int r, int g, int b, int a) {
        vc.addVertex(mat, x, y, 0.0F).setColor(r, g, b, a);
    }
}
