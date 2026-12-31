package com.classfront.classfrontmod.gun.network;

import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * 把一次射击的曳光广播给附近的玩家（含射手本人 —— 自己打的子弹也要看到曳光）。
 * 广播半径与枪声一致（72 格），远处的人看不见也听不见。
 */
public final class TracerSync {
    private static final double RADIUS = 72.0D;

    private TracerSync() {
    }

    public static void send(LivingEntity shooter, List<Vec3> origins, List<Vec3> ends, int color) {
        if (!(shooter.level() instanceof ServerLevel sl)) {
            return;
        }
        int n = Math.min(origins.size(), ends.size());
        if (n == 0) {
            return;
        }
        List<ClientboundTracerPacket.TracerData> tracers = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            tracers.add(new ClientboundTracerPacket.TracerData(origins.get(i), ends.get(i), color));
        }
        ClientboundTracerPacket packet = new ClientboundTracerPacket(shooter.getUUID(), tracers);
        for (ServerPlayer player : sl.players()) {
            if (player.distanceTo(shooter) <= RADIUS) {
                player.connection.send(new ClientboundCustomPayloadPacket(packet));
            }
        }
    }
}
