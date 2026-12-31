package com.classfront.classfrontmod.mixin;

import com.classfront.classfrontmod.friends.presence.E4mcDomainTracker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 从聊天消息里抓 e4mc 分配的公网域名。
 *
 * <p>e4mc 把域名只作为一条聊天消息发出（{@code Mirror.addMessage}
 * → {@code Minecraft.getInstance().gui.getChat().addMessage(...)}），绕过了 NeoForge 的聊天事件总线，
 * 而且它的 {@code QuiclimeSession} 没有暴露 domain 的公共字段，所以只能在这一层接。</p>
 *
 * <p>这里只是读，不做任何修改（{@link E4mcDomainTracker} 内部做一次正则）。</p>
 */
@Mixin(ChatComponent.class)
public class ChatComponentMixin {
    @Inject(method = "addMessage(Lnet/minecraft/network/chat/Component;)V", at = @At("HEAD"))
    public void classfront$onAddMessage(Component message, CallbackInfo ci) {
        if (message != null) {
            E4mcDomainTracker.note(message.getString());
        }
    }

    /** 准备阶段过场运镜期间隐藏聊天栏（消息照常记录，只是不画出来）。 */
    @Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphics;IIIZ)V", at = @At("HEAD"), cancellable = true)
    private void classfront$hideDuringCinematic(GuiGraphics gfx, int mouseX, int mouseY, int tickCount,
                                               boolean focused, CallbackInfo ci) {
        if (com.classfront.classfrontmod.client.match.WarmupCinematic.overlayActive()) {
            ci.cancel();
        }
    }
}
