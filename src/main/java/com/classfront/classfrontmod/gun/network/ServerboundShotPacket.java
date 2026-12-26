package com.classfront.classfrontmod.gun.network;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.gun.ballistic.BlockImpact;
import com.classfront.classfrontmod.gun.ballistic.EntityHit;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * 客户端 → 服务端 射击包。
 *
 * 携带眼睛位置、视角角、散布尺度、辅助浮点、客户端 tick，以及每颗弹丸的命中上报
 * （实体命中 + 弹孔），供服务端同种子重放并逐段比对。
 */
public record ServerboundShotPacket(Vec3 eyePosition, float viewXRot, float viewYRot,
                                    float spreadScale, float recoilOrAux, long clientTick,
                                    List<PelletReport> pellets) implements CustomPacketPayload {

    public static final Type<ServerboundShotPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "shot"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundShotPacket> STREAM_CODEC =
            StreamCodec.of(ServerboundShotPacket::encode, ServerboundShotPacket::decode);

    private static ServerboundShotPacket decode(FriendlyByteBuf buf) {
        Vec3 eye = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
        float xr = buf.readFloat();
        float yr = buf.readFloat();
        float spread = buf.readFloat();
        float aux = buf.readFloat();
        long tick = buf.readLong();
        List<PelletReport> pellets = buf.readList(ServerboundShotPacket::decodePellet);
        return new ServerboundShotPacket(eye, xr, yr, spread, aux, tick, pellets);
    }

    private static void encode(FriendlyByteBuf buf, ServerboundShotPacket p) {
        buf.writeDouble(p.eyePosition.x);
        buf.writeDouble(p.eyePosition.y);
        buf.writeDouble(p.eyePosition.z);
        buf.writeFloat(p.viewXRot);
        buf.writeFloat(p.viewYRot);
        buf.writeFloat(p.spreadScale);
        buf.writeFloat(p.recoilOrAux);
        buf.writeLong(p.clientTick);
        buf.writeCollection(p.pellets, ServerboundShotPacket::encodePellet);
    }

    private static PelletReport decodePellet(FriendlyByteBuf buf) {
        int index = buf.readInt();
        List<EntityHit> hits = buf.readList(b -> EntityHit.STREAM_CODEC.decode(b));
        List<BlockImpact> impacts = buf.readList(b -> BlockImpact.STREAM_CODEC.decode(b));
        return new PelletReport(index, hits, impacts);
    }

    private static void encodePellet(FriendlyByteBuf buf, PelletReport p) {
        buf.writeInt(p.index());
        buf.writeCollection(p.entityHits(), (b, h) -> EntityHit.STREAM_CODEC.encode(b, h));
        buf.writeCollection(p.blockImpacts(), (b, i) -> BlockImpact.STREAM_CODEC.encode(b, i));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public void write(FriendlyByteBuf buf) {
        STREAM_CODEC.encode(buf, this);
    }

    /** 一颗弹丸的上报（与服务端重放结果比对）。 */
    public record PelletReport(int index, List<EntityHit> entityHits, List<BlockImpact> blockImpacts) {
    }
}
