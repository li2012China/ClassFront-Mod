package com.classfront.classfrontmod.mixin;

import com.classfront.classfrontmod.client.corpse.CorpseFactory;
import com.classfront.classfrontmod.client.corpse.CorpsePart;
import com.classfront.classfrontmod.client.corpse.HumanoidRagdollBuilder;
import com.classfront.classfrontmod.client.corpse.RagdollSetup;
import com.classfront.classfrontmod.client.corpse.RagdollableEntityRenderer;
import com.classfront.classfrontmod.client.corpse.SetupRotationsInvoker;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.Collection;
import java.util.List;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;

/**
 * 给原版 {@code PlayerRenderer} 接上布娃娃能力。
 *
 * <p>为什么它是一个 abstract 并继承 {@code LivingEntityRenderer}：
 * mixin 会在运行时被合并进目标类，但<b>编译期</b>它只是个普通类 ——
 * 想访问 {@code protected} 的 {@code setupRotations}（{@link SetupRotationsInvoker} 要转发它）
 * 和 {@code getModel()}，最快的办法就是让自己「看起来」是它的子类。
 * 这样既不碰 AccessTransformer，也不必用反射。</p>
 */
@Mixin(net.minecraft.client.renderer.entity.player.PlayerRenderer.class)
public abstract class PlayerRendererCorpseMixin
        extends LivingEntityRenderer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>>
        implements SetupRotationsInvoker, RagdollableEntityRenderer<AbstractClientPlayer> {

    private PlayerRendererCorpseMixin(EntityRendererProvider.Context context, PlayerModel<AbstractClientPlayer> model,
                                      float shadowRadius) {
        super(context, model, shadowRadius);
    }

    @Override
    public void classfront$setupRotations(LivingEntity entity, PoseStack poseStack, float ticks, float yaw,
                                          float partialTick, float scale) {
        // 死亡里这里只会收到 AbstractClientPlayer（本 mixin 挂在 PlayerRenderer 上）
        this.setupRotations((AbstractClientPlayer) entity, poseStack, ticks, yaw, partialTick, scale);
    }

    @Override
    public Collection<CorpsePart> collectRagdollParts(CorpseFactory factory, RagdollSetup setup,
                                                      AbstractClientPlayer player) {
        // 1.21.1 起皮肤挂在 PlayerSkin 记录里，不再有 getSkinTextureLocation()
        return HumanoidRagdollBuilder.build(factory, this.getModel(), player.getSkin().texture());
    }
}
