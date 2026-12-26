package com.classfront.classfrontmod.mixin;

import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 暴露 {@link PlayerModel} 自身声明的 {@code rightSleeve}/{@code leftSleeve}（手臂外层袖子）。
 *
 * <p>{@code PlayerModel.setupAnim} 里袖子是 {@code copyFrom(arm)} 复制手臂姿态的；
 * {@code PlayerModelGunPoseMixin} 在 TAIL 只改手臂会让袖子留在原版姿势，出现
 * 「手臂+袖子」两截错位的双层手臂。摆姿势时必须把袖子一并同步。</p>
 */
@Mixin(PlayerModel.class)
public interface PlayerModelSleevesAccessor {
    @Accessor("rightSleeve")
    ModelPart classfront$getRightSleeve();

    @Accessor("leftSleeve")
    ModelPart classfront$getLeftSleeve();
}
