package com.classfront.classfrontmod.mixin;

import com.classfront.classfrontmod.client.match.DeathCinematic;
import com.classfront.classfrontmod.client.match.WarmupCinematic;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 镜头接管期间（死亡镜头 / 准备阶段过场运镜）取消受击 / 死亡带来的视角歪斜与行走晃动，
 * 让运镜保持平稳。
 */
@Mixin(GameRenderer.class)
public abstract class DeathCamGameRendererMixin {

    @Inject(method = "bobHurt", at = @At("HEAD"), cancellable = true)
    private void classfront$skipDeathTilt(PoseStack poseStack, float partialTick, CallbackInfo ci) {
        if (DeathCinematic.active() || WarmupCinematic.active()) {
            ci.cancel();
        }
    }

    @Inject(method = "bobView", at = @At("HEAD"), cancellable = true)
    private void classfront$skipViewBob(PoseStack poseStack, float partialTick, CallbackInfo ci) {
        if (DeathCinematic.active() || WarmupCinematic.active()) {
            ci.cancel();
        }
    }
}
