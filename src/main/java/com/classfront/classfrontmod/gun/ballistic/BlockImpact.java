package com.classfront.classfrontmod.gun.ballistic;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.phys.Vec3;

/** 弹孔贴花点：方块位置、命中面、精确交点。 */
public record BlockImpact(BlockPos pos, Direction face, Vec3 hitPos) {

    public static final StreamCodec<FriendlyByteBuf, BlockImpact> STREAM_CODEC = StreamCodec.of(
            (buf, i) -> {
                buf.writeBlockPos(i.pos());
                buf.writeEnum(i.face());
                writeVec3(buf, i.hitPos());
            },
            buf -> new BlockImpact(buf.readBlockPos(), buf.readEnum(Direction.class), readVec3(buf)));

    private static Vec3 readVec3(FriendlyByteBuf b) {
        return new Vec3(b.readDouble(), b.readDouble(), b.readDouble());
    }

    private static void writeVec3(FriendlyByteBuf b, Vec3 v) {
        b.writeDouble(v.x);
        b.writeDouble(v.y);
        b.writeDouble(v.z);
    }
}
