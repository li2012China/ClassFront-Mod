package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.entity.RecruitEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * 对局进行时的世界管制：<b>禁止怪物生成</b> + <b>禁止怪物仇恨</b>。
 *
 * <p>战场里刷出一只僵尸或者被路过的苦力怕盯上都会毁掉整局节奏，所以对局一开始
 * 就把全世界（指 {@link MatchManager#level()} 绑定的那个维度）的敌对生物按掉：</p>
 *
 * <ul>
 *   <li><b>生成</b>：{@code SpawnPlacementCheck} / {@code SpawnClusterSizeEvent} /
 *       {@code FinalizeSpawnEvent} / {@code EntityJoinLevelEvent} 四道闸门一起拦
 *       （前三道覆盖自然生成、刷怪笼、袭击、试炼刷怪器，最后一道兜底）。</li>
 *   <li><b>仇恨</b>：{@code LivingChangeTargetEvent} 拦掉一切「锁定新目标」，
 *       我方 {@link RecruitEntity} 不受影响（它靠 {@code BotAwarenessTarget} 打对局）。</li>
 * </ul>
 *
 * <p>注意「拦生成」不等于「拦目标」——开局之前就已经存在的怪物仍留在世界里，
 * 它们的既有目标要靠 {@link #sweep} 定期清。事件只能拦住<b>新的</b>锁定。</p>
 */
public final class MatchMobControl {

    /** 清仇恨的间隔（tick）。怪物不会凭空复燃，2 秒一次足够。 */
    private static final int SWEEP_INTERVAL = 40;
    /** 只清「玩家附近 + 占领点附近」这个半径内的生物 —— 远处的怪物与对局无关，不浪费性能。 */
    private static final double SWEEP_RADIUS = 48.0;
    /** 单次查询的实体上限，防止在怪物农场里一次性捞出上千只。 */
    private static final int SWEEP_LIMIT = 256;

    private static int sweepTimer;

    private MatchMobControl() {
    }

    /** 是不是「怪物」（敌对生物分类）。我方士兵是 MISC，不会被误伤。 */
    public static boolean isMonster(EntityType<?> type) {
        return type.getCategory() == MobCategory.MONSTER;
    }

    /**
     * 这只生物是否受对局管制：非我方 AI 士兵、在对局绑定的世界里、且对局正在跑。
     */
    public static boolean controlled(Mob mob) {
        if (mob instanceof RecruitEntity) {
            return false;
        }
        MatchManager manager = MatchManager.get();
        if (!manager.isRunning()) {
            return false;
        }
        ServerLevel level = manager.level();
        return level != null && mob.level() == level;
    }

    /**
     * 每<b>服务端 tick</b> 由 {@link MatchManager#tick()} 调用（{@link #SWEEP_INTERVAL}
     * 也是服务端 tick —— 世界管制与阶段节流无关，不需要换算成 ST）。
     */
    public static void tick(ServerLevel level) {
        if (!MatchManager.get().isRunning()) {
            sweepTimer = 0;
            return;
        }
        if (++sweepTimer < SWEEP_INTERVAL) {
            return;
        }
        sweepTimer = 0;
        sweep(level);
    }

    /** 开局立刻清一遍，把「进对局前就盯上玩家的怪物」的既有目标抹掉。 */
    public static void sweepNow(ServerLevel level) {
        sweepTimer = 0;
        sweep(level);
    }

    /**
     * 清空玩家与占领点周围所有生物的仇恨。
     *
     * <p>只清 {@link Mob#setTarget} 还不够 —— 狼、僵尸猪灵这类中立生物的怒气是
     * 独立存储的（{@link NeutralMob}），不一起清掉它们照样会咬人。</p>
     */
    private static void sweep(ServerLevel level) {
        List<Vec3> centers = new ArrayList<>();
        for (ServerPlayer player : level.players()) {
            centers.add(player.position());
        }
        for (CapturePoint point : MatchManager.get().mode().getCapturePoints()) {
            centers.add(point.getCenter());
        }
        if (centers.isEmpty()) {
            return;
        }

        List<Mob> mobs = new ArrayList<>();
        int cleared = 0;
        for (Vec3 center : centers) {
            mobs.clear();
            AABB box = new AABB(
                    center.x - SWEEP_RADIUS, center.y - SWEEP_RADIUS, center.z - SWEEP_RADIUS,
                    center.x + SWEEP_RADIUS, center.y + SWEEP_RADIUS, center.z + SWEEP_RADIUS);
            level.getEntities(EntityTypeTest.forClass(Mob.class), box, mob -> true, mobs, SWEEP_LIMIT);
            for (Mob mob : mobs) {
                if (!controlled(mob)) {
                    continue;
                }
                if (mob.getTarget() != null) {
                    mob.setTarget(null);
                    cleared++;
                }
                if (mob instanceof NeutralMob neutral) {
                    neutral.stopBeingAngry();
                }
            }
        }
        if (cleared > 0) {
            ClassFrontMod.LOGGER.debug("[match] 清掉了 {} 只生物的仇恨", cleared);
        }
    }
}
