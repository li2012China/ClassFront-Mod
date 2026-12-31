package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/**
 * 客户端 → 服务端：对某个倒地队友「按住救援 / 按住拖动」的按下与松开。
 *
 * <p>客户端每 5 tick 重发一次 HOLD 作为心跳；服务端发现心跳超时、离开范围或状态失效就中断。</p>
 *
 * @param action  {@link #ACTION_REVIVE} 或 {@link #ACTION_DRAG}
 * @param active  true = 按下/保持，false = 松开
 * @param target  目标倒地玩家的 UUID
 */
public record ServerboundDownedActionPacket(int action, boolean active, UUID target)
        implements CustomPacketPayload {

    public static final int ACTION_REVIVE = 0;
    public static final int ACTION_DRAG = 1;
    /** 倒地者按住空格挣扎（加速时间流逝），target 填自己 UUID。 */
    public static final int ACTION_STRUGGLE = 2;
    /** 倒地者单击左键呼救，target 填自己 UUID。 */
    public static final int ACTION_CALL = 3;

    public static final Type<ServerboundDownedActionPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "downed_action"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundDownedActionPacket> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        buf.writeByte(p.action());
                        buf.writeBoolean(p.active());
                        buf.writeUUID(p.target());
                    },
                    buf -> new ServerboundDownedActionPacket(buf.readByte(), buf.readBoolean(), buf.readUUID()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
