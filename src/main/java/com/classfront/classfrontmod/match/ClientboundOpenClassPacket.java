package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 服务端 → 客户端：弹出兵种选择屏。
 *
 * <p>服务端在「开局 / 每次重生 / 换队成功」时发这个包 —— 兵种选择的时机由服务端裁决，
 * 客户端不做猜测。</p>
 *
 * @param team       0 = TeamA，1 = TeamB，{@code -1} = 不在任何队伍
 * @param current    当前已选兵种 id（{@code -1} = 还没选）
 * @param counts     本队每个兵种已选人数，下标 = {@code SoldierClass#id()}
 */
public record ClientboundOpenClassPacket(int team, int current, int[] counts) implements CustomPacketPayload {

    public static final Type<ClientboundOpenClassPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "open_class"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundOpenClassPacket> STREAM_CODEC =
            StreamCodec.of(ClientboundOpenClassPacket::encode, ClientboundOpenClassPacket::decode);

    private static ClientboundOpenClassPacket decode(FriendlyByteBuf buf) {
        int team = buf.readByte();
        int current = buf.readVarInt();
        int n = buf.readVarInt();
        int[] counts = new int[n];
        for (int i = 0; i < n; i++) {
            counts[i] = buf.readVarInt();
        }
        return new ClientboundOpenClassPacket(team, current, counts);
    }

    private static void encode(FriendlyByteBuf buf, ClientboundOpenClassPacket p) {
        buf.writeByte(p.team());
        buf.writeVarInt(p.current());
        buf.writeVarInt(p.counts().length);
        for (int c : p.counts()) {
            buf.writeVarInt(c);
        }
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
