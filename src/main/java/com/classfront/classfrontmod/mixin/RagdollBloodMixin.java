package com.classfront.classfrontmod.mixin;

import com.classfront.classfrontmod.client.blood.BloodRenderLayer;
import com.classfront.classfrontmod.client.blood.ClientBlood;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.leo.sableplayerragdoll.block.entity.RagdollPartBlockEntity;
import dev.leo.sableplayerragdoll.neoforge.client.RagdollPartBlockEntityRenderer;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sable: Ragdolls 的尸体保留生前血渍：在部件基础模型（皮肤）画完后，用同一模型可见部件
 * 叠画一层血迹贴图（alpha = 血渍量）。部件可见性已由 Sable 的 {@code showOnly(bodyPart)} 限制在当前部位，
 * 因此这里直接再调一次 {@code model.renderToBuffer} 即可。
 *
 * <p>未安装 Sable: Ragdolls 时目标类不存在，Mixin 只会告警跳过，不影响运行。</p>
 */
@Mixin(targets = "dev.leo.sableplayerragdoll.neoforge.client.RagdollPartBlockEntityRenderer")
public abstract class RagdollBloodMixin {

    @Inject(method = "renderLayers",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/model/PlayerModel;renderToBuffer(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;II)V",
                    shift = At.Shift.AFTER))
    private void classfront$bloodOverlay(RagdollPartBlockEntity blockEntity,
                                         RagdollPartBlockEntity.BodyPart bodyPart,
                                         LivingEntity entity, PoseStack poseStack, MultiBufferSource buffer,
                                         int packedLight, float partialTick, CallbackInfo ci) {
        float blood = ClientBlood.bloodOfProfile(blockEntity.skinProfile());
        if (blood <= 0.02F) {
            return;
        }
        PlayerModel<?> model = ((RagdollPartBlockEntityRenderer) (Object) this).getModel();
        int alpha = Math.min(255, Math.max(0, Math.round(blood * 255.0F)));
        VertexConsumer vc = buffer.getBuffer(RenderType.entityTranslucent(BloodRenderLayer.BLOOD_TEXTURE));
        model.renderToBuffer(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY,
                (alpha << 24) | 0x00FFFFFF);
    }
}
