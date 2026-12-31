package com.classfront.classfrontmod.mixin;

import com.classfront.classfrontmod.client.match.DeathCinematic;
import com.classfront.classfrontmod.client.match.WarmupCinematic;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 镜头接管：相机实体始终保持为本地玩家（不切到标记实体，避免转场时实体渲染异常），
 * 在 {@code Camera#setup} 末尾把相机位置 / 朝向覆写为：
 * <ul>
 *   <li>准备阶段过场运镜（{@code WarmupCinematic}）的两路径点插值结果；</li>
 *   <li>彻底死亡镜头（{@code DeathCinematic}）的抛光线插值结果。</li>
 * </ul>
 */
@Mixin(Camera.class)
public abstract class DeathCinematicCameraMixin {

    @Shadow
    protected abstract void setRotation(float yaw, float pitch, float roll);

    @Shadow
    protected abstract void setPosition(double x, double y, double z);

    @Inject(method = "setup", at = @At("TAIL"))
    private void classfront$deathCinematicCamera(BlockGetter level, Entity entity, boolean detached,
                                                 boolean mirrored, float partialTick, CallbackInfo ci) {
        if (WarmupCinematic.active()) {
            double[] pos = WarmupCinematic.cameraPosition(partialTick);
            this.setPosition(pos[0], pos[1], pos[2]);
            this.setRotation(WarmupCinematic.cameraYaw(partialTick), WarmupCinematic.cameraPitch(partialTick), 0.0F);
            return;
        }
        if (!DeathCinematic.active()) {
            return;
        }
        double[] pos = DeathCinematic.cameraPosition(partialTick);
        this.setPosition(pos[0], pos[1], pos[2]);
        this.setRotation(DeathCinematic.cameraYaw(partialTick), DeathCinematic.cameraPitch(partialTick), 0.0F);
    }
}
