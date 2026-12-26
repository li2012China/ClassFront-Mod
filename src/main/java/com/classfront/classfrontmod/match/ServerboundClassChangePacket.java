package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端 → 服务端：选择兵种，对应 BlockFront 的 {@code xO}。
 *
 * <p>载荷 = {@code (兵种 id varInt, 等级 int)}。服务端收到后先过「模式实现
 * {@link ClassSystem} + 兵种被允许 + 未超限额」三道门，再由 {@link ClassSystem#changeClass}
 * 换装 —— 客户端说了不算。</p>
 */
public record ServerboundClassChangePacket(int classId, int level) implements CustomPacketPayload {

    public static final Type<ServerboundClassChangePacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "class_change"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundClassChangePacket> STREAM_CODEC =
            StreamCodec.of(ServerboundClassChangePacket::encode, ServerboundClassChangePacket::decode);

    private static ServerboundClassChangePacket decode(FriendlyByteBuf buf) {
        return new ServerboundClassChangePacket(buf.readVarInt(), buf.readInt());
    }

    private static void encode(FriendlyByteBuf buf, ServerboundClassChangePacket p) {
        buf.writeVarInt(p.classId());
        buf.writeInt(p.level());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
