package com.classfront.classfrontmod.gun.network;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 服务端 → 客户端：把一次射击的弹道折线（起点 + 终点 + 颜色）广播给附近玩家，
 * 客户端据此画曳光（{@code BulletTracerManager}）。
 *
 * <p>一发霰弹有多颗弹丸，所以一个包可携带多条曳光，避免每颗弹丸一个网络包。</p>
 */
public record ClientboundTracerPacket(UUID shooter, List<TracerData> tracers) implements CustomPacketPayload {

    public static final Type<ClientboundTracerPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "tracer"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundTracerPacket> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        buf.writeUUID(p.shooter);
                        buf.writeVarInt(p.tracers.size());
                        for (TracerData t : p.tracers) {
                            buf.writeVec3(t.origin());
                            buf.writeVec3(t.end());
                            buf.writeInt(t.color());
                        }
                    },
                    buf -> {
                        UUID shooter = buf.readUUID();
                        int n = buf.readVarInt();
                        List<TracerData> list = new ArrayList<>(n);
                        for (int i = 0; i < n; i++) {
                            list.add(new TracerData(buf.readVec3(), buf.readVec3(), buf.readInt()));
                        }
                        return new ClientboundTracerPacket(shooter, list);
                    });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public void write(FriendlyByteBuf buf) {
        STREAM_CODEC.encode(buf, this);
    }

    /** 单条曳光：从 origin 飞向 end，color 为 RGB（不含 alpha）。 */
    public record TracerData(Vec3 origin, Vec3 end, int color) {
    }
}
