package com.classfront.classfrontmod.client.blood;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;

/**
 * 中枪血渍：把一张 64×64 的血迹叠层贴图（与玩家皮肤完全同 UV）按当前模型姿势重画一遍，
 * 通过 color 的 alpha 控制血渍浓淡（0 = 不可见，1 = 满血渍）。
 *
 * <p>玩家（{@code PlayerRenderer}）与 AI 士兵（{@code RecruitRenderer}）共用。</p>
 */
public class BloodRenderLayer<T extends LivingEntity, M extends HumanoidModel<T>> extends RenderLayer<T, M> {

    public static final ResourceLocation BLOOD_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("classfrontmod", "textures/entity/blood_overlay.png");

    public BloodRenderLayer(RenderLayerParent<T, M> parent) {
        super(parent);
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffer, int packedLight, T entity,
                       float limbSwing, float limbSwingAmount, float partialTick, float ageInTicks,
                       float netHeadYaw, float headPitch) {
        float blood = ClientBlood.get(entity);
        if (blood <= 0.02F) {
            return;
        }
        int alpha = Math.min(255, Math.max(0, Math.round(blood * 255.0F)));
        VertexConsumer vc = buffer.getBuffer(RenderType.entityTranslucent(BLOOD_TEXTURE));
        getParentModel().renderToBuffer(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY,
                (alpha << 24) | 0x00FFFFFF);
    }
}
