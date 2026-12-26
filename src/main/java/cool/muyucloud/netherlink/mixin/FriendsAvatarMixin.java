package cool.muyucloud.netherlink.mixin;

import cool.muyucloud.netherlink.client.ClientFriendService;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Supplier;

/**
 * 好友列表头像修复。
 *
 * <p>NetherLink 用 {@code SkinManager.lookupInsecure(new GameProfile(profileId, name))} 取头像，
 * 再交给 {@link PlayerFaceRenderer} 画。这条链路本身没问题，但前提是对方的 profile 能解析出
 * 正版皮肤 —— 离线 / LAN / 好友只绑了 NetherLink 账号（没有可解析的正版 UUID）时，
 * {@code lookupInsecure} 只返回默认 Steve，表现出来就是「好友头像全是同一个、或者一片空白」。</p>
 *
 * <p>这里把 {@code FriendRow#renderDecoration} 换成我们自己的实现：能取到真实皮肤就照常画人脸；
 * 取不到（等于默认皮肤）就画一个带首字母的色块占位，保证好友列表始终有可视头像、不再依赖外网。</p>
 */
@Mixin(targets = "cool.muyucloud.netherlink.client.NetherLinkFriendsScreen$FriendRow")
public abstract class FriendsAvatarMixin {
    @Shadow @Final private ClientFriendService.Friend friend;
    @Shadow @Final private Supplier<PlayerSkin> skin;

    @Inject(method = "renderDecoration", at = @At("HEAD"), cancellable = true)
    private void drawAvatar(GuiGraphics gfx, int x, int y, int width, int height, CallbackInfo ci) {
        ci.cancel();
        int ax = x + 4;
        int ay = y + (height - 24) / 2;
        PlayerSkin ps = this.skin.get();
        ResourceLocation tex = ps.texture();
        if (tex != null && !tex.equals(DefaultPlayerSkin.getDefaultTexture())) {
            PlayerFaceRenderer.draw(gfx, ps, ax, ay, 24);
        } else {
            drawFallback(gfx, ax, ay);
        }
    }

    private void drawFallback(GuiGraphics gfx, int ax, int ay) {
        int size = 24;
        int color = fallbackColor(this.friend.name());
        gfx.fill(ax, ay, ax + size, ay + size, 0xFF000000 | color);
        gfx.fill(ax, ay, ax + size, ay + 1, 0x40FFFFFF);
        gfx.fill(ax, ay + size - 1, ax + size, ay + size, 0x40FFFFFF);
        String name = this.friend.name();
        char c = (name == null || name.isEmpty()) ? '?' : name.charAt(0);
        String s = String.valueOf(Character.toUpperCase(c));
        net.minecraft.client.gui.Font font = Minecraft.getInstance().font;
        int cx = ax + (size - font.width(s)) / 2;
        int cy = ay + (size - font.lineHeight) / 2;
        gfx.drawString(font, s, cx, cy, 0xFFFFFFFF, true);
    }

    private static int fallbackColor(String name) {
        int h = (name == null ? 0 : name.hashCode());
        int r = (h & 0xFF);
        int g = ((h >>> 8) & 0xFF);
        int b = ((h >>> 16) & 0xFF);
        // 拉高亮度，避免太暗看不清
        r = 90 + (r * 130) / 255;
        g = 90 + (g * 130) / 255;
        b = 90 + (b * 130) / 255;
        return (r << 16) | (g << 8) | b;
    }
}
