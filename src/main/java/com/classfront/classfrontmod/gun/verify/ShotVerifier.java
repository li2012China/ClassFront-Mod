package com.classfront.classfrontmod.gun.verify;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.gun.GunBallistics;
import com.classfront.classfrontmod.gun.GunFire;
import com.classfront.classfrontmod.gun.ShotSeeds;
import com.classfront.classfrontmod.gun.ballistic.BallisticPath;
import com.classfront.classfrontmod.gun.ballistic.EntityHit;
import com.classfront.classfrontmod.gun.ballistic.PelletResult;
import com.classfront.classfrontmod.gun.config.GunConfigs;
import com.classfront.classfrontmod.gun.config.SpreadConfig;
import com.classfront.classfrontmod.gun.item.GunItem;
import com.classfront.classfrontmod.gun.network.GunAmmoSync;
import com.classfront.classfrontmod.gun.network.ServerboundShotPacket;
import com.classfront.classfrontmod.gun.network.TracerSync;
import com.classfront.classfrontmod.gun.sound.GunSounds;
import com.classfront.classfrontmod.match.MatchManager;
import com.classfront.classfrontmod.match.MatchStats;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * 服务端射击校验管线（反作弊执行点）。
 *
 * <p>流程：状态（换弹/弹量）→ tick 合法性 → 射速（tick 轴 + 真实时间轴）→
 * 位置 → 散布 → 弹丸数 → <b>延迟补偿重放</b> → 客户端上报命中补判 → 施加伤害。
 *
 * <h2>为什么不再"逐弹丸强制比对"</h2>
 * 客户端与服务端的实体位置天然不同步：客户端看到的是 {@code 一个 RTT 之前} 的服务端世界。
 * 早期版本要求「客户端上报的命中必须是服务端重放结果的子集」，结果联机客户端
 * <b>每一枪</b>都以 INVALID_TRAJECTORY 被拒（表现为非房主完全打不出子弹、也不掉弹）。
 *
 * <p>现在改成两级裁决：
 * <ol>
 *   <li><b>服务端权威重放</b>：把目标命中盒按 {@link LagCompensation} 回退到客户端开枪那一刻，
 *       再跑同一套确定性弹道。补偿后两端算出的命中基本一致，这一级就是联机的主要命中来源。</li>
 *   <li><b>客户端上报补判</b>：重放没打到、但客户端打到了的（补偿误差 / 变向走位），
 *       走 {@link #claimReachable} 的宽松校验 —— 距离不超过服务端弹丸行程（挡墙仍然生效）、
 *       且弹道确实穿过回退后的命中盒。校验不过就丢掉这条上报，不影响这一枪本身。</li>
 * </ol>
 * 两级都不会让"凭空捏造的命中"生效，但也不会因为网络抖动把正常的一枪整个否掉。
 */
public final class ShotVerifier {
    private static final Map<UUID, Long> LAST_SHOT = new ConcurrentHashMap<>();
    /** 真实时间射速闸（毫秒）：防止通过"倒填 tick"绕过 tick 轴射速检查。 */
    private static final Map<UUID, Long> LAST_SHOT_REAL = new ConcurrentHashMap<>();

    /** 眼睛位置基础容差（格）。 */
    private static final double POS_TOLERANCE_BASE = 3.0;
    /** 每落后 1 tick 额外放宽的容差（格）。 */
    private static final double POS_TOLERANCE_PER_TICK = 0.8;
    private static final long FUTURE_LIMIT = 40;    // 未来 tick 预测上限
    private static final long STALE_LIMIT = 120;    // 过旧阈值（只挡"重放远古 tick"，不再误伤高延迟）
    /** 真实时间射速允许的比例（0.5 = 只允许理论最快射速的一半，极其宽松，只防批量伪造）。 */
    private static final double REAL_RATE_SLACK = 0.5;
    /** 客户端上报命中点允许超出服务端弹丸行程的余量（格）。 */
    private static final double TRAVEL_SLACK = 1.5;
    /** 补判客户端上报时命中盒的膨胀（格）。 */
    private static final double CLAIM_INFLATE = 0.45;
    /** 命中不一致日志的节流间隔（毫秒）。 */
    private static final long MISMATCH_LOG_COOLDOWN = 5000L;
    private static final Map<UUID, Long> LAST_MISMATCH_LOG = new ConcurrentHashMap<>();

    private ShotVerifier() {
    }

    /** 玩家下线时清空其射速 / 日志节流记录，避免换人后继承上一次的状态。 */
    public static void reset(UUID playerId) {
        LAST_SHOT.remove(playerId);
        LAST_SHOT_REAL.remove(playerId);
        LAST_MISMATCH_LOG.remove(playerId);
    }

    public static void handle(Player player, ServerLevel level,
                              ServerboundShotPacket packet) {
        // 倒地 / 彻底死亡：不能开火（客户端已屏蔽输入，这里是服务端兜底）
        if (com.classfront.classfrontmod.match.DownedManager.get().isDowned(player)
                || player.isDeadOrDying()) {
            return;
        }
        ItemStack stack = player.getMainHandItem();
        GunItem gun = null;
        if (stack.getItem() instanceof GunItem g) {
            gun = g;
        } else {
            ItemStack off = player.getOffhandItem();
            if (off.getItem() instanceof GunItem g2) {
                gun = g2;
                stack = off;
            }
        }
        if (gun == null) {
            reject(player, null, null, SuspiciousShotReason.CANNOT_SHOOT, "no gun in hand");
            return;
        }
        if (gun.getReloadFinish(stack) > 0) {
            reject(player, gun, stack, SuspiciousShotReason.CANNOT_SHOOT, "reloading");
            return;
        }
        if (gun.getAmmo(stack) <= 0) {
            reject(player, gun, stack, SuspiciousShotReason.CANNOT_SHOOT, "no ammo");
            return;
        }

        long serverTick = level.getGameTime();
        long clientTick = packet.clientTick();
        if (clientTick > serverTick + FUTURE_LIMIT) {
            reject(player, gun, stack, SuspiciousShotReason.PREDICTION_TOO_FAR,
                    "future " + (clientTick - serverTick));
            return;
        }
        if (clientTick < serverTick - STALE_LIMIT) {
            reject(player, gun, stack, SuspiciousShotReason.PREDICTION_TOO_FAR,
                    "stale " + (serverTick - clientTick));
            return;
        }
        /** 这一枪落后服务端多少 tick（负值 = 客户端时间轴跑在前面，不补偿）。 */
        int age = (int) Math.max(0L, Math.min(serverTick - clientTick, 1000L));

        long last = LAST_SHOT.getOrDefault(player.getUUID(), Long.MIN_VALUE / 4);
        if (clientTick < last + gun.getFireIntervalTicks() - 1) {
            reject(player, gun, stack, SuspiciousShotReason.FIRE_RATE, "interval");
            return;
        }
        long nowMs = System.currentTimeMillis();
        long minRealGap = (long) (gun.getFireIntervalTicks() * 50L * REAL_RATE_SLACK);
        long lastReal = LAST_SHOT_REAL.getOrDefault(player.getUUID(), Long.MIN_VALUE / 4);
        if (nowMs - lastReal < minRealGap) {
            reject(player, gun, stack, SuspiciousShotReason.FIRE_RATE,
                    "real rate " + (nowMs - lastReal) + "ms < " + minRealGap + "ms");
            return;
        }

        double posTolerance = POS_TOLERANCE_BASE
                + POS_TOLERANCE_PER_TICK * Math.min(age, LagCompensation.MAX_REWIND_TICKS);
        if (packet.eyePosition().distanceTo(player.getEyePosition()) > posTolerance) {
            reject(player, gun, stack, SuspiciousShotReason.INVALID_POSITION,
                    "eye pos " + packet.eyePosition().distanceTo(player.getEyePosition()));
            return;
        }
        // spreadScale 合法区间 = [基础散布 × 最小姿态倍率, 基础散布 × 最大姿态倍率]（含容差）。
        // 客户端散布随姿态（跳跃/移动/机瞄）实时变化，跳跃倍率可达 8×，不能用固定 maxSpreadDeg+0.5。
        SpreadConfig scfg = GunConfigs.SPREAD.get(gun.getSpreadId());
        double minMult = scfg != null ? scfg.minMultiplier() : 0.05;
        double maxMult = scfg != null ? scfg.maxMultiplier() : 8.0;
        float scale = packet.spreadScale();
        if (scale > gun.getMaxSpreadDeg() * maxMult + 0.5f
                || scale < gun.getMaxSpreadDeg() * minMult - 0.1f) {
            reject(player, gun, stack, SuspiciousShotReason.INVALID_SPREAD, "spread " + scale);
            return;
        }
        if (packet.pellets().size() != gun.getPelletCount()) {
            reject(player, gun, stack, SuspiciousShotReason.INVALID_PELLET_SET,
                    "pellets " + packet.pellets().size());
            return;
        }

        // 同种子重放（延迟补偿：把命中盒退回到客户端开枪那一刻）
        long seed = ShotSeeds.of(player.getUUID(), clientTick);
        var dirs = GunBallistics.pelletDirections(packet.viewXRot(), packet.viewYRot(), gun, seed, packet.spreadScale());
        Function<Entity, AABB> rewind = LagCompensation.rewinder(age, 0.10);

        Vec3 eye = packet.eyePosition();
        List<Vec3> origins = new ArrayList<>();
        List<Vec3> ends = new ArrayList<>();
        for (int i = 0; i < gun.getPelletCount(); i++) {
            BallisticPath sim = new BallisticPath(level, player, null, rewind);
            PelletResult res = sim.simulatePellet(eye, dirs.get(i),
                    gun.getMaxDistance(), gun.getPenetrationLimit());
            if (!res.path().isEmpty()) {
                origins.add(res.path().get(0));
                ends.add(res.path().get(res.path().size() - 1));
            }

            Set<Integer> applied = new HashSet<>();
            for (EntityHit h : res.entityHits()) {
                if (applied.add(h.entityId())) {
                    GunFire.applyHit(player, level, gun, h, res.traveled());
                }
            }
            List<EntityHit> claims = packet.pellets().get(i).entityHits();
            for (EntityHit claim : claims) {
                if (applied.contains(claim.entityId())) {
                    continue;
                }
                if (!claimReachable(level, player, gun, eye, dirs.get(i), res, claim, age)) {
                    logMismatch(player, claim, age);
                    continue;
                }
                applied.add(claim.entityId());
                // 行程用「射眼 → 客户端上报命中点」，与玩家屏幕上看到的弹着点一致
                GunFire.applyHit(player, level, gun, claim, eye.distanceTo(claim.hitPos()));
            }
        }

        LAST_SHOT.put(player.getUUID(), clientTick);
        LAST_SHOT_REAL.put(player.getUUID(), nowMs);
        gun.setAmmo(stack, gun.getAmmo(stack) - 1);
        // 统计：与 GunFire.fire 中 AI 的口径对齐，真人在进行中的对局里开一枪也记一发。
        // 玩家校验通过后走的是本方法而非 GunFire.fire，漏掉这两行会让结算屏「子弹」恒为 0。
        MatchManager mm = MatchManager.get();
        if (mm.isRunning()) {
            mm.mode().players().addPlayerStat(player.getUUID(), MatchStats.BULLETS, 1);
            mm.mode().players().addPlayerStat(player.getUUID(),
                    MatchStats.GUN_USE_PREFIX + gun.getGunId(), 1);
        }
        broadcastShotSound(player, level, gun);
        TracerSync.send(player, origins, ends, GunFire.TRACER_COLOR);
        GunAmmoSync.send(player, gun, stack);
    }

    /**
     * 校验一条客户端上报的命中是否"物理上可能发生"（服务端重放没打到时的补判）。
     *
     * <p>两道闸：
     * <ul>
     *   <li><b>行程闸</b>：命中点到射眼的距离不得超过服务端重放出的弹丸行程 ——
     *       服务端弹丸被墙挡住就走不了那么远，穿墙上限因此依然生效。</li>
     *   <li><b>命中盒闸</b>：弹道必须真的穿过目标（回退 + 膨胀后）的命中盒，
     *       挡掉"没瞄准却上报命中"的自瞄类伪造。</li>
     * </ul>
     */
    private static boolean claimReachable(ServerLevel level, Player shooter,
                                          GunItem gun, Vec3 eye, Vec3 dir, PelletResult serverResult,
                                          EntityHit claim, int age) {
        Entity e = level.getEntity(claim.entityId());
        if (!(e instanceof LivingEntity) || e == shooter || !e.isAlive()) {
            return false;
        }
        double distance = eye.distanceTo(claim.hitPos());
        if (distance > gun.getMaxDistance() + 1.0D) {
            return false;
        }
        if (distance > serverResult.traveled() + TRAVEL_SLACK) {
            return false; // 服务端这一枪被挡住了，不可能打到那么远
        }
        Function<Entity, AABB> rewinder = LagCompensation.rewinder(age, CLAIM_INFLATE);
        AABB box = rewinder == null ? e.getBoundingBox().inflate(CLAIM_INFLATE) : rewinder.apply(e);
        if (box.contains(eye)) {
            return true; // 贴脸重叠，射线求交无意义
        }
        Vec3 to = eye.add(dir.scale(distance + 1.0D));
        return box.clip(eye, to).isPresent();
    }

    /** 重放与上报都没对上时记一条（节流），便于事后定位联机手感问题。 */
    private static void logMismatch(Player player, EntityHit claim, int age) {
        UUID id = player.getUUID();
        long now = System.currentTimeMillis();
        Long lastLog = LAST_MISMATCH_LOG.get(id);
        if (lastLog != null && now - lastLog < MISMATCH_LOG_COOLDOWN) {
            return;
        }
        LAST_MISMATCH_LOG.put(id, now);
        ClassFrontMod.LOGGER.warn("[ClassFront] Shot mismatch (age={}t) from {}: entity {}",
                age, player.getName().getString(), claim.entityId());
        SuspiciousShot.report(player, SuspiciousShotReason.INVALID_TRAJECTORY, "entity " + claim.entityId());
    }

    /**
     * 把枪声广播给附近的其他玩家。
     *
     * <p>开火者本人不广播：客户端已经在本地零延迟播过（{@code GunClientEffects}），
     * 再发一次会变成双重枪声。{@code playSeededSound} 的第一个参数就是"排除谁"。
     */
    private static void broadcastShotSound(Player player, ServerLevel level,
                                           GunItem gun) {
        String gunId = gun.getGunId();
        long seed = level.getRandom().nextLong();
        Vec3 at = player.getEyePosition();
        level.playSeededSound(player, at.x, at.y, at.z,
                Holder.direct(GunSounds.fire(gunId)), SoundSource.PLAYERS, 1.0f, 1.0f, seed);
        SoundEvent pre = GunSounds.pre(gunId);
        if (pre != null) {
            level.playSeededSound(player, at.x, at.y, at.z,
                    Holder.direct(pre), SoundSource.PLAYERS, 0.7f, 1.0f, level.getRandom().nextLong());
        }
    }

    /**
     * 记录可疑射击；若已知枪械则顺带把权威弹匣状态推回客户端，
     * 纠正客户端本地预测（被拒绝的那一枪不该扣子弹）。
     */
    private static void reject(Player player, GunItem gun, ItemStack stack,
                               SuspiciousShotReason reason, String detail) {
        SuspiciousShot.report(player, reason, detail);
        if (gun != null && stack != null) {
            GunAmmoSync.send(player, gun, stack);
        }
    }
}
