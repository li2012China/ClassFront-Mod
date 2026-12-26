package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端 → 服务端：<b>按 M 键请求打开兵种选择屏</b>。无载荷。
 *
 * <p>客户端不自己拼屏 —— 队伍归属、各兵种已占人数、当前兵种都只有服务端知道，
 * 所以这里只是「请开屏」，服务端回一个 {@link ClientboundOpenClassPacket} 把完整快照带回来。</p>
 *
 * <p>对局没在跑 / 玩家没分队时服务端静默忽略，客户端连屏都不会弹。</p>
 */
public record ServerboundRequestClassPacket() implements CustomPacketPayload {

    public static final Type<ServerboundRequestClassPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "request_class"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundRequestClassPacket> STREAM_CODEC =
            StreamCodec.unit(new ServerboundRequestClassPacket());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
