package com.classfront.classfrontmod.gun.network;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.resources.ResourceLocation;

/**
 * 服务端 → 客户端：AI 士兵（新兵）开了一枪。
 *
 * <p>AI 的枪不在玩家背包里，客户端既没有本地预测也无法感知弹药变化，
 * 所以枪声由服务端统一广播（{@code GunFire#broadcastShot}），
 * 这个包只负责让客户端手里的那把枪播一次 fire 动画。
 *
 * @param entityId 开火的实体
 */
public record ClientboundMobShotPacket(int entityId) implements CustomPacketPayload {
    public static final Type<ClientboundMobShotPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "mob_shot"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundMobShotPacket> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> buf.writeInt(p.entityId()),
                    buf -> new ClientboundMobShotPacket(buf.readInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public void write(FriendlyByteBuf buf) {
        STREAM_CODEC.encode(buf, this);
    }
}
