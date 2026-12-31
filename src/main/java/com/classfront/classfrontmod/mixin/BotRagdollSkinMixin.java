package com.classfront.classfrontmod.mixin;

import com.classfront.classfrontmod.server.corpse.BotCorpseProfiles;
import com.mojang.authlib.GameProfile;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.client.resources.SkinManager;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 让 Sable: Ragdolls 的 AI 士兵尸体使用 Mod 自带的士兵皮肤，而不是默认 Steve/Alex。
 *
 * <p>Sable 的玩家布娃娃渲染器每一帧用档案调 {@code SkinManager.getInsecureSkin(profile)}
 * 取皮肤；AI 士兵用的是 {@link BotCorpseProfiles} 生成的合成档案（没有 textures 属性），
 * 原版会回退成默认皮肤。这里在入口处直接返回本地 {@code recruit.png} 皮肤。</p>
 */
@Mixin(SkinManager.class)
public class BotRagdollSkinMixin {

    private static final ResourceLocation BOT_SKIN_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("classfrontmod", "textures/entity/recruit.png");

    private static final PlayerSkin BOT_SKIN = new PlayerSkin(
            BOT_SKIN_TEXTURE, null, null, null, PlayerSkin.Model.WIDE, false);

    @Inject(method = "getInsecureSkin(Lcom/mojang/authlib/GameProfile;)Lnet/minecraft/client/resources/PlayerSkin;",
            at = @At("HEAD"), cancellable = true)
    private void classfront$botCorpseSkin(GameProfile profile, CallbackInfoReturnable<PlayerSkin> cir) {
        if (BotCorpseProfiles.isBot(profile)) {
            cir.setReturnValue(BOT_SKIN);
        }
    }
}
