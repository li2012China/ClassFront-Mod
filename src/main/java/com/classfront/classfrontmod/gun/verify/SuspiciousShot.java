package com.classfront.classfrontmod.gun.verify;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 可疑射击记录与连续计数。无外置后端时：写日志 + 连续可疑计数达到阈值踢出。
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID)
public final class SuspiciousShot {
    private static final Map<UUID, Integer> COUNTS = new ConcurrentHashMap<>();
    private static final int KICK_THRESHOLD = 5;

    private SuspiciousShot() {
    }

    /** 玩家断线时清零计数，避免误判累积到下次登录（否则一次网络抖动的误判会跟到重进之后）。 */
    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        COUNTS.remove(event.getEntity().getUUID());
        // 射速 / 日志节流记录也跟着清，避免重进后被上一次会话的时间戳误判
        ShotVerifier.reset(event.getEntity().getUUID());
    }

    public static void report(Player player, SuspiciousShotReason reason, String detail) {
        ClassFrontMod.LOGGER.warn("[ClassFront] SuspiciousShot {} from {}: {}",
                reason, player.getName().getString(), detail);
        if (!reason.countsTowardsKick()) {
            return; // 预测/同步抖动类只记录，不累计踢人
        }
        int c = COUNTS.merge(player.getUUID(), 1, Integer::sum);
        if (c >= KICK_THRESHOLD && player instanceof ServerPlayer sp) {
            sp.connection.disconnect(Component.translatable("classfrontmod.kick.anticheat"));
        }
    }

    public static int count(Player player) {
        return COUNTS.getOrDefault(player.getUUID(), 0);
    }
}
