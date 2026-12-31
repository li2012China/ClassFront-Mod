package com.classfront.classfrontmod.mixin;

import com.classfront.classfrontmod.client.match.DeathCinematic;
import com.classfront.classfrontmod.client.match.DominationClientState;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 对局进行中打开任何界面（包括 ESC 暂停菜单、语音 / 阵营设置界面）都不暂停游戏
 * （单人存档里原版会因 {@code screen.isPauseScreen()} 冻结客户端与集成服务端）。
 */
@Mixin(Screen.class)
public abstract class ScreenMatchPauseMixin {

    @Inject(method = "isPauseScreen", at = @At("HEAD"), cancellable = true)
    private void classfront$noPauseDuringMatch(CallbackInfoReturnable<Boolean> cir) {
        if (DominationClientState.active() || DeathCinematic.active()) {
            cir.setReturnValue(false);
        }
    }
}
