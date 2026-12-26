package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.gun.item.GunItem;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 弹药补给点，对应 BlockFront 的 {@code qe}。
 *
 * <p>每 <b>5 服务端 tick</b> 扫一次<b>半径 6 格</b>，把范围内玩家的弹匣与备弹补满。
 * 与 BF 一致走高频检测（不是 ST 节流）—— 补给点就是要「站上去立刻有反应」。</p>
 *
 * <p>★ 「无法补给」的红色提示用 {@link #alreadyWarned} <b>按玩家去重</b>：
 * 站着不动每 5 tick 扫一次，不去重就是一秒四条红字刷屏。</p>
 */
public final class AmmoPoint {

    /** 检测周期（服务端 tick）。 */
    private static final int CHECK_INTERVAL = 5;
    /** 补给半径（格）。 */
    private static final double RADIUS = 6.0;

    private Vec3 center;
    private int counter;
    /** 已经提示过「无法补给」的玩家（离开范围后会移除，下次进来重新提示）。 */
    private final Set<UUID> alreadyWarned = new HashSet<>();
    /** 上次提示「补给完成」的 tick（站着边打边补会 5 tick 触发一次，必须限流）。 */
    private final Map<UUID, Long> lastNotified = new HashMap<>();
    /** 补给提示的最小间隔（服务端 tick）。 */
    private static final long NOTIFY_COOLDOWN = 20L;

    public AmmoPoint(Vec3 center) {
        this.center = center;
    }

    public Vec3 getCenter() {
        return center;
    }

    public void setCenter(Vec3 center) {
        this.center = center;
    }

    public void tick(ServerLevel level) {
        if (++counter < CHECK_INTERVAL) {
            return;
        }
        counter = 0;
        AABB box = new AABB(center, center).inflate(RADIUS);
        List<ServerPlayer> players = level.getEntitiesOfClass(ServerPlayer.class, box,
                p -> p.isAlive() && !p.isSpectator());
        // 离开范围就清掉「已提示」标记，这样走开再回来会重新提示一次
        Set<UUID> nearby = new HashSet<>();
        for (ServerPlayer player : players) {
            nearby.add(player.getUUID());
        }
        alreadyWarned.retainAll(nearby);
        lastNotified.keySet().retainAll(nearby);
        long now = level.getGameTime();
        for (ServerPlayer player : players) {
            UUID id = player.getUUID();
            if (refill(player)) {
                playRefill(player);
                // 站在点上边打边补会每 5 tick 命中一次，不限流就是一秒四条白字
                if (now - lastNotified.getOrDefault(id, Long.MIN_VALUE / 4) >= NOTIFY_COOLDOWN) {
                    lastNotified.put(id, now);
                    player.sendSystemMessage(Component.translatable("classfrontmod.ammopoint.refill"));
                }
            } else if (needsAmmo(player) && alreadyWarned.add(id)) {
                player.sendSystemMessage(Component.translatable("classfrontmod.ammopoint.norefill"));
            }
        }
    }

    /** @return 是否真的补了弹药（决定要不要放音效 + 提示） */
    private boolean refill(ServerPlayer player) {
        boolean changed = false;
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = player.getItemInHand(hand);
            if (!(stack.getItem() instanceof GunItem gun)) {
                continue;
            }
            int mag = gun.getMagSize();
            int reserve = gun.getReserveSize();
            if (gun.getAmmo(stack) < mag || gun.getReserve(stack) < reserve) {
                gun.setAmmo(stack, mag);
                gun.setReserve(stack, reserve);
                gun.setReloadFinish(stack, 0L);
                changed = true;
            }
        }
        return changed;
    }

    /** 手里有枪但弹不满（补不了又确实缺弹 → 才值得提示）。 */
    private boolean needsAmmo(ServerPlayer player) {
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = player.getItemInHand(hand);
            if (stack.getItem() instanceof GunItem gun
                    && (gun.getAmmo(stack) < gun.getMagSize() || gun.getReserve(stack) < gun.getReserveSize())) {
                return true;
            }
        }
        return false;
    }

    private void playRefill(ServerPlayer player) {
        player.connection.send(new ClientboundSoundPacket(
                Holder.direct(MatchSounds.AMMO_REFILL.get()), SoundSource.PLAYERS,
                player.getX(), player.getY(), player.getZ(), 1.0F, 1.0F,
                player.level().getRandom().nextLong()));
    }
}
