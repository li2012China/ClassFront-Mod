package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/** 服务端 → 客户端：打开阵营名称/颜色设置界面（只由 OP ≥ 3 的指令触发）。 */
public record ClientboundOpenTeamScreenPacket() implements CustomPacketPayload {

    public static final ClientboundOpenTeamScreenPacket INSTANCE = new ClientboundOpenTeamScreenPacket();

    public static final Type<ClientboundOpenTeamScreenPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "open_team_screen"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundOpenTeamScreenPacket> STREAM_CODEC =
            StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void open(ServerPlayer player) {
        TeamSettingsManager.get().syncTo(player);
        MatchNetwork.sendTo(player, INSTANCE);
    }
}
