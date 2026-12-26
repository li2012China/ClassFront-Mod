package com.classfront.classfrontmod.mixin;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 暴露 {@link HumanoidModel} 的 {@code rightArm}/{@code leftArm} 字段。
 *
 * <p>这两个字段声明在 {@code HumanoidModel}（{@code PlayerModel} 的父类）里，
 * 若在 {@code PlayerModelGunPoseMixin} 里直接用 {@code @Shadow} 会因为 mixin 无 refMap、
 * 不搜父类字段而 {@code InvalidMixinException} 崩溃。故在此用 {@code @Accessor}
 * 暴露（字段声明在目标类本身，与 {@link ModelPartAccessor} 同一套路），
 * 再由玩家 mixin 经转型调用。</p>
 */
@Mixin(HumanoidModel.class)
public interface HumanoidModelArmsAccessor {
    @Accessor("rightArm")
    ModelPart classfront$getRightArm();

    @Accessor("leftArm")
    ModelPart classfront$getLeftArm();
}
