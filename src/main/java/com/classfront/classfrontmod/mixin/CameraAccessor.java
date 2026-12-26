package com.classfront.classfrontmod.mixin;

import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 暴露 {@link Camera} 的私有 {@code eyeHeight} / {@code eyeHeightOld}。
 *
 * <p>自己死亡时把相机原点强行拉到尸体头部刚体上：把这两个值钉成 0，
 * 相机就不再有「抬到眼睛高度」的偏移，等于纯刚体位置。</p>
 */
@Mixin(Camera.class)
public interface CameraAccessor {
    @Accessor("eyeHeight")
    void classfront$setEyeHeight(float height);

    @Accessor("eyeHeightOld")
    void classfront$setEyeHeightOld(float height);
}
