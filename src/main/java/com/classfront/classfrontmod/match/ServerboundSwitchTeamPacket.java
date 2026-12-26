package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端 → 服务端：请求切换队伍，对应 BlockFront 的 {@code wQ}。无载荷。
 *
 * <p>服务端裁决顺序：模式是否 {@link TeamSwitchable} → 冷却 → 模式条件（终局/失衡）→ 执行。
 * 每一步失败都给玩家一句明确的错误提示。</p>
 */
public record ServerboundSwitchTeamPacket() implements CustomPacketPayload {

    public static final Type<ServerboundSwitchTeamPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "switch_team"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundSwitchTeamPacket> STREAM_CODEC =
            StreamCodec.unit(new ServerboundSwitchTeamPacket());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
