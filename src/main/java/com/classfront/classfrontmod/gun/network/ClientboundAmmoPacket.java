package com.classfront.classfrontmod.gun.network;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.resources.ResourceLocation;

/**
 * 服务端 → 客户端 弹匣状态同步。
 *
 * <p>HUD 显示的是「本次装弹后弹匣里还剩几发 / 弹匣容量」，因此必须以服务端为准：
 * 客户端本地预测的开火可能被服务端拒绝（反作弊 / 哑火 / 换弹中），只靠客户端自减会漂移。
 *
 * @param ammo            当前弹匣剩余（换弹完成时回到弹匣容量）
 * @param reserve         备弹池剩余（BlockFront 两段式弹药的第二个数）
 * @param reloadRemaining 换弹剩余 tick（0 表示未在换弹）
 */
public record ClientboundAmmoPacket(int ammo, int reserve, int reloadRemaining) implements CustomPacketPayload {
    public static final Type<ClientboundAmmoPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "ammo"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundAmmoPacket> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        buf.writeInt(p.ammo());
                        buf.writeInt(p.reserve());
                        buf.writeInt(p.reloadRemaining());
                    },
                    buf -> new ClientboundAmmoPacket(buf.readInt(), buf.readInt(), buf.readInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public void write(FriendlyByteBuf buf) {
        STREAM_CODEC.encode(buf, this);
    }
}
