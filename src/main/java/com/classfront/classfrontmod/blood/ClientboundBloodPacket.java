package com.classfront.classfrontmod.blood;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/**
 * 服务端 → 客户端：同步某个单位当前的血渍量（0..1）。
 *
 * <p>{@code entityId} 用于活体渲染（玩家 / AI 士兵模型上的血渍叠层），
 * {@code profileId} 用于 Sable 布娃娃部件（部件方块实体里存的就是 {@code skinProfile().getId()}），
 * 这样死亡后布娃娃也能按同一个键查到生前血渍并保留下来。</p>
 */
public record ClientboundBloodPacket(int entityId, UUID profileId, float blood) implements CustomPacketPayload {

    public static final Type<ClientboundBloodPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "blood"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundBloodPacket> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        buf.writeVarInt(p.entityId);
                        buf.writeUUID(p.profileId);
                        buf.writeFloat(p.blood);
                    },
                    buf -> new ClientboundBloodPacket(buf.readVarInt(), buf.readUUID(), buf.readFloat()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
