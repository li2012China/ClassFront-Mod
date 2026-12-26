package cool.muyucloud.netherlink.mixin;

import cool.muyucloud.netherlink.client.ClientTermsController;
import cool.muyucloud.netherlink.client.NetherLinkFriendsScreen;
import cool.muyucloud.netherlink.client.NetherLinkIconButton;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PauseScreen.class)
public abstract class PauseScreenMixin extends Screen {
    protected PauseScreenMixin(Component title) {
        super(title);
    }

    /**
     * ClassFront：原来这里在 {@code width/2 + 130} 处还有一个「向好友开放」开/关按钮，
     * 已删除 —— 好友加入现在是强制开启的（见 {@code ShareToLanScreenMixin}），不再留开关。
     */
    @Inject(method = "createPauseMenu", at = @At("TAIL"))
    private void onCreatePauseMenu(CallbackInfo ci) {
        int rowY = this.height / 4 + 80;
        this.addRenderableWidget(
            new NetherLinkIconButton(this.width / 2 + 106, rowY, ignored1 -> ClientTermsController.runAfterAcceptance(
                    this.minecraft,
                    this,
                    () -> this.minecraft.setScreen(new NetherLinkFriendsScreen(this, false))
                )
            )
        );
    }
}
