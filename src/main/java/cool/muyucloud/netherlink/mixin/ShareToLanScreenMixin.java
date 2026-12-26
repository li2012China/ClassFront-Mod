package cool.muyucloud.netherlink.mixin;

import cool.muyucloud.netherlink.client.ClientLanSettings;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.ShareToLanScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ShareToLanScreen.class)
public abstract class ShareToLanScreenMixin extends Screen {
    protected ShareToLanScreenMixin(Component title) {
        super(title);
    }

    /**
     * ClassFront：好友加入恒为开 —— 原来这里有一个「向好友开放」的开关按钮，已经删掉；
     * 每次打开这个界面把状态钉成开，{@code IntegratedServer#publishServer} 返回后立即生效。
     */
    @Inject(method = "init", at = @At("TAIL"))
    private void onInit(CallbackInfo ci) {
        ClientLanSettings.setFriendsOpen(true);
    }
}
