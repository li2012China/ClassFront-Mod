package com.classfront.classfrontmod.entity.bot;

import com.classfront.classfrontmod.entity.RecruitEntity;
import com.classfront.classfrontmod.match.DownedManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.List;

/**
 * AI 士兵救援 / 拖动倒地队友（玩家与 AI）。
 *
 * <p>行为：</p>
 * <ol>
 *   <li>找到附近同队、处于倒地状态的玩家；</li>
 *   <li>若附近有敌人（14 格内），先把伤者拖到远离敌人的安全处（约 6 格）再施救；</li>
 *   <li>没有威胁就直接走到伤者身边读条（医疗兵 3 秒、其他兵种 7 秒，由
 *       {@link DownedManager} 按施救者兵种裁决）；</li>
 *   <li>施救/拖动期间持续向 {@link DownedManager} 报心跳，GAOL 被打断后心跳超时自动中断。</li>
 * </ol>
 */
public class BotReviveGoal extends BotGoalBase {

    private static final double SEARCH_RADIUS = 22.0D;
    /** 走到这个距离就可以开始拖拉。 */
    private static final double DRAG_REACH = 1.7D;
    /** 走到这个距离就停下开始读条救援。 */
    private static final double REVIVE_DIST = 1.7D;
    /** 威胁检测半径（格）。 */
    private static final double THREAT_RANGE = 14.0D;
    /** 安全点距离（远离威胁的方向）。 */
    private static final double SAFE_DISTANCE = 6.0D;
    /** 拖动阶段最长持续（tick）：到点 / 无威胁 / 超时都会转入原地救援。 */
    private static final int DRAG_MAX_TICKS = 120;
    /** 结束后的冷却（tick）。 */
    private static final int COOLDOWN = 30;

    private enum Phase {
        NONE,
        DRAG,
        REVIVE
    }

    @Nullable
    private LivingEntity ally;
    private Phase phase = Phase.NONE;
    private int dragTicks;
    private int cooldown;
    @Nullable
    private Vec3 safePoint;

    public BotReviveGoal(RecruitEntity bot) {
        super(bot);
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (bot.getTarget() != null || bot.isAvoiding()) {
            return false;
        }
        if (cooldown > 0) {
            cooldown--;
            return false;
        }
        this.ally = findDownedAlly();
        if (ally == null) {
            return false;
        }
        this.phase = Phase.NONE;
        this.dragTicks = 0;
        this.safePoint = null;
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return bot.getTarget() == null && ally != null && ally.isAlive()
                && DownedManager.get().isDowned(ally)
                && bot.isAlly(ally)
                && bot.position().distanceTo(DownedManager.get().worldPos(ally)) <= SEARCH_RADIUS;
    }

    @Override
    public void stop() {
        DownedManager.get().aiStop(bot);
        ally = null;
        phase = Phase.NONE;
        dragTicks = 0;
        safePoint = null;
        cooldown = COOLDOWN;
    }

    @Override
    public void tick() {
        LivingEntity target = this.ally;
        if (target == null) {
            return;
        }
        // ★ 倒地玩家的实体坐标在 Sable 子世界 plot 里，必须用布娃娃的世界坐标算距离 / 走过去
        Vec3 targetPos = DownedManager.get().worldPos(target);
        double dist = bot.position().distanceTo(targetPos);
        bot.getLookControl().setLookAt(targetPos.x, targetPos.y, targetPos.z, 30.0F, 30.0F);
        LivingEntity enemy = nearestEnemy();

        if (phase == Phase.NONE) {
            if (enemy != null) {
                phase = Phase.DRAG;
                dragTicks = 0;
                safePoint = computeSafePoint(targetPos, enemy);
            } else {
                phase = Phase.REVIVE;
            }
        }

        if (phase == Phase.DRAG) {
            dragTicks++;
            Vec3 safe = safePoint != null ? safePoint : targetPos;
            if (dist <= DRAG_REACH) {
                // 已抓到人：报心跳让服务端把布娃娃往自己身后拖，同时带路走向安全点
                DownedManager.get().aiDragTick(bot, target);
                bot.getNavigation().moveTo(safe.x, safe.y, safe.z, 0.95D);
            } else {
                // 还没到伤者身边：先跑过去
                bot.getNavigation().moveTo(targetPos.x, targetPos.y, targetPos.z, 1.0D);
            }
            boolean arrived = bot.position().distanceTo(safe) <= 1.6D;
            boolean threatGone = enemy == null
                    || enemy.position().distanceTo(targetPos) > THREAT_RANGE - 1.0D;
            if (arrived || threatGone || dragTicks >= DRAG_MAX_TICKS) {
                phase = Phase.REVIVE;
                dragTicks = 0;
            }
            return;
        }

        // ---- 原地救援 ----
        if (dist > REVIVE_DIST) {
            bot.getNavigation().moveTo(targetPos.x, targetPos.y, targetPos.z, 0.95D);
            return;
        }
        bot.getNavigation().stop();
        DownedManager.get().aiReviveTick(bot, target);
    }

    /** 附近最近的敌对单位（与 AI 的目标判定一致：敌方玩家 / 敌方 AI；倒地的不算威胁）。 */
    @Nullable
    private LivingEntity nearestEnemy() {
        DownedManager dm = DownedManager.get();
        AABB box = bot.getBoundingBox().inflate(THREAT_RANGE);
        List<LivingEntity> list = bot.level().getEntitiesOfClass(LivingEntity.class, box,
                e -> e != bot && e.isAlive() && (e instanceof Player || e instanceof RecruitEntity)
                        && bot.canAttack(e) && !dm.isDowned(e));
        LivingEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (LivingEntity e : list) {
            double d = bot.distanceToSqr(dm.worldPos(e));
            if (d < bestDist) {
                bestDist = d;
                best = e;
            }
        }
        return best;
    }

    /** 安全点：以伤者为起点、沿远离敌人的水平方向走 6 格。 */
    private Vec3 computeSafePoint(Vec3 targetPos, LivingEntity enemy) {
        Vec3 away = targetPos.subtract(enemy.position());
        double len = Math.sqrt(away.x * away.x + away.z * away.z);
        if (len < 1.0E-3) {
            away = new Vec3(1.0, 0.0, 0.0);
            len = 1.0;
        }
        return targetPos.add(away.x / len * SAFE_DISTANCE, 0.0, away.z / len * SAFE_DISTANCE);
    }

    /**
     * 找最近的、倒地的同队单位（玩家和 AI 都算）；<b>正在呼救（5 秒窗口内）的优先</b>，
     * 即呼救者只要在搜索半径内，就一定排在其他倒地队友前面。
     */
    @Nullable
    private LivingEntity findDownedAlly() {
        if (!(bot.level() instanceof ServerLevel level)) {
            return null;
        }
        long now = level.getGameTime();
        DownedManager dm = DownedManager.get();
        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;
        AABB search = bot.getBoundingBox().inflate(SEARCH_RADIUS);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, search,
                ent -> ent != bot && ent.isAlive() && bot.isAlly(ent) && dm.isDowned(ent))) {
            if (!(e instanceof net.minecraft.world.entity.player.Player || e instanceof RecruitEntity)) {
                continue;
            }
            double d = bot.position().distanceTo(dm.worldPos(e));
            if (d > SEARCH_RADIUS) {
                continue;
            }
            boolean calling = dm.isCallingForHelp(e, now);
            double score = d + (calling ? 0.0D : SEARCH_RADIUS);
            if (score < bestScore) {
                bestScore = score;
                best = e;
            }
        }
        return best;
    }
}
