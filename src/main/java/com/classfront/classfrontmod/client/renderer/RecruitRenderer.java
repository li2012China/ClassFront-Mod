package com.classfront.classfrontmod.client.renderer;

import com.classfront.classfrontmod.entity.RecruitEntity;
import com.classfront.classfrontmod.gun.item.GunItem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

/**
 * Reuses the vanilla player skeleton, so the recruit inherits every humanoid animation and
 * can wear armour on top of the uniform. The skin is a standard 64x64 player sheet
 * (source project: {@code blockbench-projects/recruit_skin.bbmodel}).
 *
 * <p>持枪时：{@link ItemInHandLayer} 把手里的枪按第三人称姿态渲染出来，
 * 同时 {@link RecruitModel} 把双臂改成端枪姿势（原版是空手的摆动动画）。
 */
public class RecruitRenderer extends HumanoidMobRenderer<RecruitEntity, RecruitRenderer.RecruitModel>
        implements com.classfront.classfrontmod.client.corpse.SetupRotationsInvoker,
        com.classfront.classfrontmod.client.corpse.RagdollableEntityRenderer<RecruitEntity> {

    private static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath("classfrontmod", "textures/entity/recruit.png");

    public RecruitRenderer(EntityRendererProvider.Context context) {
        super(context, new RecruitModel(context.bakeLayer(ModelLayers.PLAYER)), 0.5F);
        this.addLayer(new HumanoidArmorLayer<>(this,
                new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)),
                context.getModelManager()));
        // 手持物品层：枪（GeckoLib 模型）会走 BlockEntityWithoutLevelRenderer 画出来
        this.addLayer(new ItemInHandLayer<>(this, context.getItemInHandRenderer()));
        // 说话气泡（头顶，纯几何，无贴图依赖）
        this.addLayer(new SpeechBubbleLayer(this));
        // 中枪血渍（与玩家皮肤同 UV 的叠层贴图，alpha 由服务端同步的血渍量控制）
        this.addLayer(new com.classfront.classfrontmod.client.blood.BloodRenderLayer<>(this));
    }

    @Override
    public ResourceLocation getTextureLocation(RecruitEntity entity) {
        return TEXTURE;
    }

    @Override
    protected void setupRotations(RecruitEntity entity, PoseStack poseStack, float ageInTicks, float rotationYaw,
                                  float partialTick, float scale) {
        if (entity.isBotDowned()) {
            // 倒地（DBNO）：把整个人绕横轴放平、微微侧倾并贴近地面，像躺在地上等待救援
            poseStack.translate(0.0F, 0.16F, 0.0F);
            poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - rotationYaw));
            poseStack.mulPose(Axis.XP.rotationDegrees(-86.0F));
            poseStack.mulPose(Axis.ZP.rotationDegrees(7.0F));
            return;
        }
        super.setupRotations(entity, poseStack, ageInTicks, rotationYaw, partialTick, scale);
    }

    // ------------------------------------------------------------ 布娃娃接口

    @Override
    public void classfront$setupRotations(net.minecraft.world.entity.LivingEntity entity,
                                          com.mojang.blaze3d.vertex.PoseStack poseStack, float ticks, float yaw,
                                          float partialTick, float scale) {
        this.setupRotations((RecruitEntity) entity, poseStack, ticks, yaw, partialTick, scale);
    }

    @Override
    public java.util.Collection<com.classfront.classfrontmod.client.corpse.CorpsePart> collectRagdollParts(
            com.classfront.classfrontmod.client.corpse.CorpseFactory factory,
            com.classfront.classfrontmod.client.corpse.RagdollSetup setup, RecruitEntity entity) {
        // 士兵用 ModelLayers.PLAYER 骨架，直接复用同一套人形拆解
        return com.classfront.classfrontmod.client.corpse.HumanoidRagdollBuilder.build(
                factory, this.getModel(), this.getTextureLocation(entity));
    }

    /** 原版人形模型 + 持枪时改写双臂姿势。 */
    public static final class RecruitModel extends HumanoidModel<RecruitEntity> {
        public RecruitModel(net.minecraft.client.model.geom.ModelPart root) {
            super(root);
        }

        @Override
        public void setupAnim(RecruitEntity entity, float limbSwing, float limbSwingAmount,
                              float ageInTicks, float netHeadYaw, float headPitch) {
            super.setupAnim(entity, limbSwing, limbSwingAmount, ageInTicks, netHeadYaw, headPitch);
            if (entity.isBotDowned()) {
                // 倒在地上：双臂无力摊开、双腿微曲
                this.rightArm.xRot = 0.12F;
                this.rightArm.zRot = -0.55F;
                this.leftArm.xRot = 0.10F;
                this.leftArm.zRot = 0.5F;
                this.rightLeg.xRot = 0.08F;
                this.leftLeg.xRot = -0.06F;
                return;
            }
            ItemStack held = entity.getItemInHand(InteractionHand.MAIN_HAND);
            if (!(held.getItem() instanceof GunItem)) {
                return;
            }
            // 端枪：右臂前伸托枪、左臂内合握护木；随呼吸轻微起伏
            float breathe = Mth.cos(ageInTicks * 0.09F) * 0.03F;
            this.rightArm.xRot = -1.45F + breathe;
            this.rightArm.yRot = -0.28F;
            this.rightArm.zRot = 0.12F;
            this.leftArm.xRot = -1.32F - breathe;
            this.leftArm.yRot = 0.38F;
            this.leftArm.zRot = -0.12F;
        }
    }
}
