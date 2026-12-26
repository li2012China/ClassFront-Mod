package com.classfront.classfrontmod.gun.network;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.resources.ResourceLocation;

/** 服务端 → 客户端 击中反馈（被击中实体 id + 是否爆头）。 */
public record ClientboundHitmarkerPacket(int entityId, boolean headshot) implements CustomPacketPayload {
    public static final Type<ClientboundHitmarkerPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "hitmarker"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundHitmarkerPacket> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        buf.writeInt(p.entityId());
                        buf.writeBoolean(p.headshot());
                    },
                    buf -> new ClientboundHitmarkerPacket(buf.readInt(), buf.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public void write(FriendlyByteBuf buf) {
        STREAM_CODEC.encode(buf, this);
    }
}
