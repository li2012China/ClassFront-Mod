package com.classfront.classfrontmod.gun.network;

import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

/**
 * 把 AI 的开火广播给附近玩家，让客户端手里的枪播 fire 动画。
 * （枪声本身由 {@code GunFire#broadcastShot} 在服务端直接播放，不需要这个包。）
 */
public final class MobShotSync {
    private static final double RADIUS = 72.0D;

    private MobShotSync() {
    }

    public static void send(LivingEntity shooter) {
        if (!(shooter.level() instanceof ServerLevel sl)) {
            return;
        }
        ClientboundMobShotPacket packet = new ClientboundMobShotPacket(shooter.getId());
        for (ServerPlayer player : sl.players()) {
            if (player.distanceTo(shooter) <= RADIUS) {
                player.connection.send(new ClientboundCustomPayloadPacket(packet));
            }
        }
    }
}
