package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 服务端 → 客户端 的「每局总结」包（结算阶段 {@code PostGameStage} 进入时每人一份）。
 *
 * <p>携带：最佳枪 gunId（本局击杀最多的那把）、击杀、助攻、死亡、队伍分数、子弹数。
 * 客户端据此打开 {@code MatchSummaryScreen}：左侧渲染持该枪走路的玩家，右侧 3×2 展示统计。</p>
 */
public record ClientboundMatchSummaryPacket(@org.jetbrains.annotations.NotNull String gunId,
                                           int kills, int assists, int deaths, int score, int bullets)
        implements CustomPacketPayload {

    public static final Type<ClientboundMatchSummaryPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "match_summary"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundMatchSummaryPacket> STREAM_CODEC =
            StreamCodec.of(ClientboundMatchSummaryPacket::encode, ClientboundMatchSummaryPacket::decode);

    private static void encode(FriendlyByteBuf buf, ClientboundMatchSummaryPacket p) {
        buf.writeUtf(p.gunId());
        buf.writeVarInt(p.kills());
        buf.writeVarInt(p.assists());
        buf.writeVarInt(p.deaths());
        buf.writeVarInt(p.score());
        buf.writeVarInt(p.bullets());
    }

    private static ClientboundMatchSummaryPacket decode(FriendlyByteBuf buf) {
        return new ClientboundMatchSummaryPacket(
                buf.readUtf(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
