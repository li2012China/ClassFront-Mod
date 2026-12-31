package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 服务端 → 客户端：所有倒地（DBNO）玩家的状态快照。
 *
 * <p>倒地对局里只有少数人，每 5 tick 全量广播一次即可；客户端据此画倒地 HUD
 * （挣扎倒计时、倒地血量、救援进度）以及附近的救援/拖动提示。</p>
 *
 * @param entries 当前倒地的所有玩家；空列表表示没有人倒地（客户端清空缓存）
 */
public record ClientboundDownedStatePacket(List<Entry> entries) implements CustomPacketPayload {

    public static final Type<ClientboundDownedStatePacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "downed_state"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundDownedStatePacket> STREAM_CODEC =
            StreamCodec.of(ClientboundDownedStatePacket::encode, ClientboundDownedStatePacket::decode);

    /**
     * @param id             倒地玩家 UUID
     * @param hp             倒地剩余生命（初始 5）
     * @param ticksLeft      剩余挣扎时间（tick）
     * @param totalTicks     挣扎时间上限（tick）
     * @param reviverName    正在救援者的名字（空串 = 无人救援）
     * @param reviveProgress 救援进度 0..1
     * @param draggerName    正在拖动者的名字（空串 = 无人拖动）
     * @param helpCalling    是否正在呼救（名签呼吸灯闪烁 + 提示附近 AI）
     */
    public record Entry(UUID id, float hp, int ticksLeft, int totalTicks,
                        String reviverName, float reviveProgress, String draggerName,
                        boolean helpCalling) {
    }

    private static void encode(FriendlyByteBuf buf, ClientboundDownedStatePacket p) {
        buf.writeVarInt(p.entries().size());
        for (Entry e : p.entries()) {
            buf.writeUUID(e.id());
            buf.writeFloat(e.hp());
            buf.writeVarInt(e.ticksLeft());
            buf.writeVarInt(e.totalTicks());
            buf.writeUtf(e.reviverName(), 64);
            buf.writeFloat(e.reviveProgress());
            buf.writeUtf(e.draggerName(), 64);
            buf.writeBoolean(e.helpCalling());
        }
    }

    private static ClientboundDownedStatePacket decode(FriendlyByteBuf buf) {
        int n = buf.readVarInt();
        List<Entry> list = new ArrayList<>(Math.min(n, 64));
        for (int i = 0; i < n; i++) {
            list.add(new Entry(
                    buf.readUUID(),
                    buf.readFloat(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readUtf(64),
                    buf.readFloat(),
                    buf.readUtf(64),
                    buf.readBoolean()));
        }
        return new ClientboundDownedStatePacket(list);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
