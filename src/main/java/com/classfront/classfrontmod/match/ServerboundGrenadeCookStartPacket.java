package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端 → 服务端：<b>开始拉栓烹饪</b>，对应 BlockFront 的 {@code xQ}
 * （通道名 {@code packet_grenade_cook_start}）。
 *
 * @param underhand {@code true} = 下手轻抛（潜行 + 右键），{@code false} = 上手重抛
 */
public record ServerboundGrenadeCookStartPacket(boolean underhand) implements CustomPacketPayload {

    public static final Type<ServerboundGrenadeCookStartPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "grenade_cook_start"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundGrenadeCookStartPacket> STREAM_CODEC =
            StreamCodec.of(
                    (buf, packet) -> buf.writeBoolean(packet.underhand()),
                    buf -> new ServerboundGrenadeCookStartPacket(buf.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
