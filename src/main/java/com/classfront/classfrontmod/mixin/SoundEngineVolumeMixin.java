package com.classfront.classfrontmod.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 原版 {@code SoundEngine#calculateVolume} 会把最终音量钳在 1.0；本模组的
 * 「语音音量 / 动员音量」滑条允许 0% ~ 150%，因此这里仅当传入的单实例音量 &gt; 1.0 时
 * 把上限放宽到 1.5（原版声音实例音量从不超过 1.0，不受影响）。
 */
@Mixin(SoundEngine.class)
public abstract class SoundEngineVolumeMixin {

    @Inject(method = "calculateVolume(FLnet/minecraft/sounds/SoundSource;)F",
            at = @At("HEAD"), cancellable = true)
    private void classfront$allowBoostedVolume(float volume, SoundSource source, CallbackInfoReturnable<Float> cir) {
        if (volume > 1.0F) {
            float category = (source != null && source != SoundSource.MASTER)
                    ? Minecraft.getInstance().options.getSoundSourceVolume(source) : 1.0F;
            cir.setReturnValue(Mth.clamp(volume * category, 0.0F, 1.5F));
        }
    }
}
