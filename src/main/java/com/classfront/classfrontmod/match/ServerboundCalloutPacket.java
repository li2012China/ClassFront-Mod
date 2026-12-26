package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端 → 服务端：玩家从径向轮选了一个喊话（照 BF 的 {@code PacketCallout}）。
 *
 * <p>只带一个喊话 id；服务端做队伍聊天广播，FORWARD 额外触发战吼。
 * 对局没在跑 / 玩家没分队时服务端静默忽略。</p>
 */
public record ServerboundCalloutPacket(String calloutId) implements CustomPacketPayload {

    public static final Type<ServerboundCalloutPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "callout"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundCalloutPacket> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> buf.writeUtf(p.calloutId(), 32),
                    buf -> new ServerboundCalloutPacket(buf.readUtf(32)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
