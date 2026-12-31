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
 * AI 处决倒地的敌方玩家。
 *
 * <p><b>只在「交战不激烈」时触发</b>：没有当前目标、没有目标记忆（没在追人/压制），
 * 且附近一定范围内没有站着的敌人；这时候 AI 才会走过去把倒地的敌人补掉，
 * 防止敌人被队友救起来。交战激烈时交给 {@link BotShootGoal}，处决让位。</p>
 *
 * <p>走到 2 格内后停顿 {@link #WINDUP_TICKS} tick 做「补刀」动作，再调用
 * {@link DownedManager#execute(RecruitEntity, ServerPlayer)} 走彻底死亡流程。</p>
 */
public class BotExecuteGoal extends BotGoalBase {

    /** 搜索倒地敌人的半径（格）。 */
    private static final double SEARCH_RADIUS = 20.0D;
    /** 走到这个距离就停下开始处决。 */
    private static final double EXECUTE_DIST = 2.0D;
    /** 附近存在站着的敌人的判定半径：有则不处决（交战激烈）。 */
    private static final double THREAT_RANGE = 12.0D;
    /** 处决动作前摇（tick）。 */
    private static final int WINDUP_TICKS = 12;
    /** 处决后的冷却（tick）。 */
    private static final int COOLDOWN = 30;

    @Nullable
    private LivingEntity victim;
    private int windup;
    private int cooldown;

    public BotExecuteGoal(RecruitEntity bot) {
        super(bot);
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (bot.isAvoiding() || cooldown > 0) {
            if (cooldown > 0) {
                cooldown--;
            }
            return false;
        }
        // 交战激烈：有当前目标 / 还记着敌人的位置 / 附近还有站着的敌人 → 不处决
        if (bot.getTarget() != null || bot.targetMemory().has() || hasStandingEnemyNearby()) {
            return false;
        }
        this.victim = findDownedEnemy();
        if (victim == null) {
            return false;
        }
        this.windup = 0;
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return victim != null && victim.isAlive() && bot.getTarget() == null && !bot.isAvoiding()
                && DownedManager.get().isDowned(victim) && !bot.isAlly(victim)
                && bot.position().distanceTo(DownedManager.get().worldPos(victim)) <= SEARCH_RADIUS + 4.0D;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void stop() {
        this.victim = null;
        this.windup = 0;
        this.cooldown = COOLDOWN;
    }

    @Override
    public void tick() {
        LivingEntity target = this.victim;
        if (target == null) {
            return;
        }
        Vec3 targetPos = DownedManager.get().worldPos(target);
        bot.getLookControl().setLookAt(targetPos.x, targetPos.y, targetPos.z, 30.0F, 30.0F);
        double dist = bot.position().distanceTo(targetPos);
        if (dist > EXECUTE_DIST) {
            bot.getNavigation().moveTo(targetPos.x, targetPos.y, targetPos.z, 1.0D);
            this.windup = 0;
            return;
        }
        bot.getNavigation().stop();
        if (++this.windup >= WINDUP_TICKS && DownedManager.get().execute(bot, target)) {
            this.victim = null;
        }
    }

    /** 附近是否还有站着的（未倒地的）敌对单位。 */
    private boolean hasStandingEnemyNearby() {
        AABB box = bot.getBoundingBox().inflate(THREAT_RANGE);
        List<LivingEntity> list = bot.level().getEntitiesOfClass(LivingEntity.class, box,
                e -> e != bot && e.isAlive() && (e instanceof Player || e instanceof RecruitEntity)
                        && bot.canAttack(e) && !DownedManager.get().isDowned(e));
        return !list.isEmpty();
    }

    /** 找最近的、倒地的敌方单位（玩家与 AI 都算）；优先处决正在呼救的（防止被救起）。 */
    @Nullable
    private LivingEntity findDownedEnemy() {
        if (!(bot.level() instanceof ServerLevel level)) {
            return null;
        }
        long now = level.getGameTime();
        DownedManager dm = DownedManager.get();
        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;
        AABB search = bot.getBoundingBox().inflate(SEARCH_RADIUS);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, search,
                ent -> ent != bot && ent.isAlive() && !bot.isAlly(ent) && bot.canAttack(ent) && dm.isDowned(ent))) {
            if (!(e instanceof net.minecraft.world.entity.player.Player || e instanceof RecruitEntity)) {
                continue;
            }
            double d = bot.position().distanceTo(dm.worldPos(e));
            if (d > SEARCH_RADIUS) {
                continue;
            }
            double score = d - (dm.isCallingForHelp(e, now) ? 8.0D : 0.0D);
            if (score < bestScore) {
                bestScore = score;
                best = e;
            }
        }
        return best;
    }
}
