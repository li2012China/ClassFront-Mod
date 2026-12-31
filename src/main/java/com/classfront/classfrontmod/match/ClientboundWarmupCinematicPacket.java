package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * 服务端 → 客户端：准备阶段（等待玩家）播放的过场运镜。
 *
 * <p>路径点按顺序两两配对成一段运镜；{@code waypoints} 为空表示服务端要求立刻收场
 * （热身结束 / 中止）。</p>
 *
 * @param mapName   过场主标题（地图名）
 * @param waypoints 相机路径点（偶数个；每两个组成一段运镜）
 */
public record ClientboundWarmupCinematicPacket(String mapName, List<CinematicWaypoint> waypoints)
        implements CustomPacketPayload {

    public static final Type<ClientboundWarmupCinematicPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "warmup_cinematic"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundWarmupCinematicPacket> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        buf.writeUtf(p.mapName == null ? "" : p.mapName, 64);
                        buf.writeVarInt(p.waypoints.size());
                        for (CinematicWaypoint w : p.waypoints) {
                            buf.writeDouble(w.x());
                            buf.writeDouble(w.y());
                            buf.writeDouble(w.z());
                            buf.writeFloat(w.yaw());
                            buf.writeFloat(w.pitch());
                        }
                    },
                    buf -> {
                        String name = buf.readUtf(64);
                        int n = Math.min(buf.readVarInt(), 512);
                        List<CinematicWaypoint> list = new ArrayList<>(n);
                        for (int i = 0; i < n; i++) {
                            list.add(new CinematicWaypoint(
                                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                                    buf.readFloat(), buf.readFloat()));
                        }
                        return new ClientboundWarmupCinematicPacket(name, List.copyOf(list));
                    });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
