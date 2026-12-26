package com.classfront.classfrontmod.gun.network;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端 → 服务端：请求换弹（R 键）。无负载。
 *
 * 服务端收到后校验状态（持枪 / 未满弹 / 未在换弹）再由 {@code GunItem#startReload} 执行，
 * 客户端不得自行修改弹药状态。
 */
public record ServerboundReloadPacket() implements CustomPacketPayload {

    public static final Type<ServerboundReloadPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "reload"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundReloadPacket> STREAM_CODEC =
            StreamCodec.unit(new ServerboundReloadPacket());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
