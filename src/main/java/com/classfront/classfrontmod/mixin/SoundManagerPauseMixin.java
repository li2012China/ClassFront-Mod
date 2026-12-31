package com.classfront.classfrontmod.mixin;

import com.classfront.classfrontmod.client.match.DeathCinematic;
import com.classfront.classfrontmod.client.match.DominationClientState;
import net.minecraft.client.sounds.SoundManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 对局进行中按 ESC 打开暂停菜单时，原版 {@code Minecraft#pauseGame} 会顺手
 * {@code soundManager.pause()} 冻结全部音源；但我们的对局并没有暂停，所以这里拦掉音源暂停。
 */
@Mixin(SoundManager.class)
public abstract class SoundManagerPauseMixin {

    @Inject(method = "pause", at = @At("HEAD"), cancellable = true)
    private void classfront$keepAudioRunning(CallbackInfo ci) {
        if (DominationClientState.active() || DeathCinematic.active()) {
            ci.cancel();
        }
    }
}
