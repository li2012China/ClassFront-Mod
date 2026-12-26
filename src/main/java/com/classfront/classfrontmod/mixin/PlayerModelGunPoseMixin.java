package com.classfront.classfrontmod.mixin;

import com.classfront.classfrontmod.gun.item.GunItem;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 玩家在第三人称（F5 / 别人视角）持枪时，让角色自己的手臂摆出端枪姿势，
 * 这样在隐藏掉枪模型自带的 first-person 手臂（见 {@code GunItemRenderer}）之后，
 * 枪仍然是被手「握住」的，而不是悬空。第一人称不渲染玩家自身模型，所以不干扰第一人称 viewmodel。
 *
 * <p>姿势数值与 {@code RecruitModel} 的端枪姿势对齐，保证玩家与 AI 第三人称观感一致。</p>
 */
@Mixin(net.minecraft.client.model.PlayerModel.class)
public abstract class PlayerModelGunPoseMixin {

    @Inject(method = "setupAnim", at = @At("TAIL"))
    private void classfront$poseGunArms(LivingEntity entity, float limbSwing, float limbSwingAmount,
                                         float ageInTicks, float netHeadYaw, float headPitch, CallbackInfo ci) {
        if (!(entity instanceof Player player)) {
            return;
        }
        ItemStack held = player.getMainHandItem();
        if (!(held.getItem() instanceof GunItem)) {
            return;
        }
        // 右臂前伸托枪、左臂内合握护木，随呼吸轻微起伏（与 RecruitModel 对齐）。
        // 手臂 ModelPart 声明在 HumanoidModel（PlayerModel 父类），用 HumanoidModelArmsAccessor 暴露，
        // 避免 @Shadow 继承字段在无 refMap 时解析失败。
        HumanoidModelArmsAccessor acc = (HumanoidModelArmsAccessor) (Object) this;
        ModelPart rightArm = acc.classfront$getRightArm();
        ModelPart leftArm = acc.classfront$getLeftArm();
        // 袖子（外层）声明在 PlayerModel 自身：setupAnim 里袖子 copyFrom(arm) 发生在 TAIL 之前，
        // 只摆手臂会让袖子留在原版姿势 → 双层手臂错位。摆姿势必须连袖子一起。
        PlayerModelSleevesAccessor sleeves = (PlayerModelSleevesAccessor) (Object) this;
        ModelPart rightSleeve = sleeves.classfront$getRightSleeve();
        ModelPart leftSleeve = sleeves.classfront$getLeftSleeve();
        float breathe = (float) (Math.sin(ageInTicks * 0.15F) * 0.02F);
        float rx = -1.45F + breathe, ry = -0.28F, rz = 0.12F;
        float lx = -1.32F - breathe, ly = 0.38F, lz = -0.12F;
        rightArm.xRot = rx; rightArm.yRot = ry; rightArm.zRot = rz;
        rightSleeve.xRot = rx; rightSleeve.yRot = ry; rightSleeve.zRot = rz;
        leftArm.xRot = lx; leftArm.yRot = ly; leftArm.zRot = lz;
        leftSleeve.xRot = lx; leftSleeve.yRot = ly; leftSleeve.zRot = lz;
    }
}
