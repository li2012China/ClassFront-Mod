package com.classfront.classfrontmod.gun.ballistic;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.phys.Vec3;

/**
 * 一颗弹丸对某个实体的命中记录。
 * 同时作为网络协议中上报的“段”（Segment）用于服务端比对。
 */
public record EntityHit(int entityId, float penetration, boolean headshot, boolean throughWall,
                        boolean penetrated, boolean hitBodyBox, Direction hitFace, Vec3 hitPos, Vec3 direction) {

    public static final StreamCodec<FriendlyByteBuf, EntityHit> STREAM_CODEC = StreamCodec.of(
            (buf, h) -> {
                buf.writeInt(h.entityId());
                buf.writeFloat(h.penetration());
                buf.writeBoolean(h.headshot());
                buf.writeBoolean(h.throughWall());
                buf.writeBoolean(h.penetrated());
                buf.writeBoolean(h.hitBodyBox());
                buf.writeEnum(h.hitFace());
                writeVec3(buf, h.hitPos());
                writeVec3(buf, h.direction());
            },
            buf -> new EntityHit(
                    buf.readInt(),
                    buf.readFloat(),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readEnum(Direction.class),
                    readVec3(buf),
                    readVec3(buf)));

    private static Vec3 readVec3(FriendlyByteBuf b) {
        return new Vec3(b.readDouble(), b.readDouble(), b.readDouble());
    }

    private static void writeVec3(FriendlyByteBuf b, Vec3 v) {
        b.writeDouble(v.x);
        b.writeDouble(v.y);
        b.writeDouble(v.z);
    }
}
