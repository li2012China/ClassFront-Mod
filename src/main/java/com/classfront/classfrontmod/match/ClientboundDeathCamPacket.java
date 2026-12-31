package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

/**
 * 服务端 → 客户端：玩家彻底死亡时下发「死亡镜头」参数与<b>淘汰者</b>卡片数据。
 *
 * <p>客户端先原地停留 1 秒（不立即转场），随后从屏幕底部滑出<b>淘汰者卡片</b>（淘汰你的那个人：
 * 头像 / 名字 / 本场击杀 / 死亡 / K/D），同时沿平滑的抛物线弧飞到出生点的新玩家视角；
 * 镜头抵达后再发 PERFORM_RESPAWN 重生。出生点由服务端提前锁定（{@code peekRespawn}），
 * 保证镜头落点与真正重生点一致。</p>
 *
 * <p>没有淘汰者（环境伤害 / 自伤）时退回阵亡玩家自己的数据。</p>
 *
 * @param corpseX/corpseY/corpseZ 尸体（布娃娃躯干）世界坐标
 * @param spawnX/spawnY/spawnZ   本次重生点（脚底）世界坐标
 * @param spawnYaw               重生后的朝向
 * @param durationTicks          镜头总时长（tick，不含开场等待的 1 秒）
 * @param killerName             淘汰者名字（玩家名或 AI 名）
 * @param killerUuid             淘汰者 UUID 字符串（客户端用来取头像皮肤；AI 无在线皮肤时退回默认皮肤）
 * @param kills                  淘汰者本场击杀数（含本次淘汰）
 * @param deaths                 淘汰者本场死亡数
 */
public record ClientboundDeathCamPacket(
        double corpseX, double corpseY, double corpseZ,
        double spawnX, double spawnY, double spawnZ,
        float spawnYaw, int durationTicks,
        String killerName, String killerUuid, int kills, int deaths) implements CustomPacketPayload {

    public static final Type<ClientboundDeathCamPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "death_cam"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundDeathCamPacket> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        buf.writeDouble(p.corpseX);
                        buf.writeDouble(p.corpseY);
                        buf.writeDouble(p.corpseZ);
                        buf.writeDouble(p.spawnX);
                        buf.writeDouble(p.spawnY);
                        buf.writeDouble(p.spawnZ);
                        buf.writeFloat(p.spawnYaw);
                        buf.writeVarInt(p.durationTicks);
                        buf.writeUtf(p.killerName == null ? "" : p.killerName, 64);
                        buf.writeUtf(p.killerUuid == null ? "" : p.killerUuid, 64);
                        buf.writeVarInt(Math.max(0, p.kills));
                        buf.writeVarInt(Math.max(0, p.deaths));
                    },
                    buf -> new ClientboundDeathCamPacket(
                            buf.readDouble(), buf.readDouble(), buf.readDouble(),
                            buf.readDouble(), buf.readDouble(), buf.readDouble(),
                            buf.readFloat(), buf.readVarInt(),
                            buf.readUtf(64), buf.readUtf(64), buf.readVarInt(), buf.readVarInt()));

    public Vec3 corpse() {
        return new Vec3(corpseX, corpseY, corpseZ);
    }

    public Vec3 spawn() {
        return new Vec3(spawnX, spawnY, spawnZ);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
