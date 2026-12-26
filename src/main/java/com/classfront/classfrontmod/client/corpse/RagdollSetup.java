package com.classfront.classfrontmod.client.corpse;

import net.minecraft.network.FriendlyByteBuf;
import org.jetbrains.annotations.NotNull;
import org.joml.Vector3f;

/**
 * 服务端在实体死亡时下发给客户端的一小包参数 —— 尸体如何在客户端被「炸」出去。
 *
 * <p>布娃娃本身完全在客户端模拟，服务端<b>不</b>参与；它只负责回答三个问题：
 * 「死得血腥吗」「烧焦了吗」「是被炸死的吗」，以及一条<b>击杀冲量</b>
 * （击杀者 → 死者的方向叉动量），好让尸体顺着中弹方向飞出去。</p>
 */
public record RagdollSetup(
        /** 是否随着时间流逝在皮肤上渗出血迹。 */
        boolean blood,
        /** 皮肤是否改用烧焦变体。 */
        boolean burned,
        /** 是否被爆炸炸死 —— 躯干会被额外施加随机自旋。 */
        boolean explosive,
        @NotNull Vector3f deathImpulse) {

    public static final org.joml.Vector3f EMPTY = new org.joml.Vector3f();

    public static void write(@NotNull FriendlyByteBuf buf, @NotNull RagdollSetup setup) {
        buf.writeBoolean(setup.blood());
        buf.writeBoolean(setup.burned());
        buf.writeBoolean(setup.explosive());
        buf.writeFloat(setup.deathImpulse().x());
        buf.writeFloat(setup.deathImpulse().y());
        buf.writeFloat(setup.deathImpulse().z());
    }

    @NotNull
    public static RagdollSetup read(@NotNull FriendlyByteBuf buf) {
        return new RagdollSetup(buf.readBoolean(), buf.readBoolean(), buf.readBoolean(),
                new Vector3f(buf.readFloat(), buf.readFloat(), buf.readFloat()));
    }
}
