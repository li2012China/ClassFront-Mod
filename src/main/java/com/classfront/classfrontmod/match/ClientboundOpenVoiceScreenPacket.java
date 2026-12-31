package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/**
 * 服务端 → 客户端：打开「每存档语音设置」界面（只能由 OP 指令 {@code /classfront voice} 触发）。
 */
public record ClientboundOpenVoiceScreenPacket() implements CustomPacketPayload {

    public static final Type<ClientboundOpenVoiceScreenPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "open_voice_screen"));

    public static final ClientboundOpenVoiceScreenPacket INSTANCE = new ClientboundOpenVoiceScreenPacket();

    public static final StreamCodec<FriendlyByteBuf, ClientboundOpenVoiceScreenPacket> STREAM_CODEC =
            StreamCodec.unit(INSTANCE);

    public static void open(ServerPlayer player) {
        MatchNetwork.sendTo(player, INSTANCE);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
