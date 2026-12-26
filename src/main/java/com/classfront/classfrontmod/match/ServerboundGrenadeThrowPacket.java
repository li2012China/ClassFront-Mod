package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端 → 服务端：<b>把手雷扔出去</b>，对应 BlockFront 的 {@code xS}
 * （通道名 {@code packet_grenade_throw}）。
 *
 * <p>服务端会用自己的烹饪计时器重算 {@code cooked}（不信客户端报的数），
 * 再 clamp 力度到 {@code 2.0F}。</p>
 *
 * @param power 投掷力度（基础 1.4 上手 / 0.6 下手 + 前进输入 + 疾跑加成）
 */
public record ServerboundGrenadeThrowPacket(float power) implements CustomPacketPayload {

    public static final Type<ServerboundGrenadeThrowPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "grenade_throw"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundGrenadeThrowPacket> STREAM_CODEC =
            StreamCodec.of(
                    (buf, packet) -> buf.writeFloat(packet.power()),
                    buf -> new ServerboundGrenadeThrowPacket(buf.readFloat()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
