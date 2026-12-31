package com.classfront.classfrontmod.entity.bot;

import com.classfront.classfrontmod.entity.RecruitEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.List;

/**
 * 医疗兵治疗队友（BlockFront 的 {@code nS}）。
 *
 * <p>只有 {@link BotClass#MEDIC} 会挂这条 Goal，且优先级排在射击之后 ——
 * 也就是「<b>脱战才救人</b>」：还在交火（{@code getTarget() != null}）时不会去治，
 * 否则医疗兵会在枪林弹雨里送死。</p>
 *
 * <p>治疗对象同队即可，真人和 AI 一视同仁（BF 也是这么判的）。</p>
 */
public class BotHealAllyGoal extends BotGoalBase {

    /** 找伤员的半径（格）。 */
    private static final double SEARCH_RADIUS = 6.0D;
    /** 走到这个距离就停下开始治疗。 */
    private static final double STOP_DISTANCE = 1.5D;
    /** 能开始治疗的距离。 */
    private static final double HEAL_DISTANCE = 2.0D;
    /** 一次治疗量。 */
    private static final float HEAL_AMOUNT = 4.0F;
    /** 两次治疗的间隔（tick）。 */
    private static final int HEAL_INTERVAL = 40;
    /** 治疗结束后的冷却（tick），避免反复贴着同一个人刷。 */
    private static final int COOLDOWN = 60;

    @Nullable
    protected LivingEntity ally;
    private int healTimer = HEAL_INTERVAL;
    private int cooldown;

    public BotHealAllyGoal(@NotNull RecruitEntity bot) {
        super(bot);
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (bot.getTarget() != null || bot.isAvoiding() || !bot.botClass().medic()) {
            return false;
        }
        if (cooldown > 0) {
            cooldown--;
            return false;
        }
        this.ally = findWounded();
        return ally != null;
    }

    @Override
    public boolean canContinueToUse() {
        return bot.getTarget() == null && ally != null && ally.isAlive()
                && ally.getHealth() < ally.getMaxHealth() && bot.isAlly(ally);
    }

    @Override
    public void stop() {
        ally = null;
        cooldown = COOLDOWN;
        healTimer = HEAL_INTERVAL;
    }

    @Override
    public void tick() {
        LivingEntity target = this.ally;
        if (target == null) {
            return;
        }
        float dist = bot.distanceTo(target);
        bot.getLookControl().setLookAt(target, 30.0F, 30.0F);
        if (dist < STOP_DISTANCE) {
            bot.getNavigation().stop();
        } else {
            // 0.95 × 属性 0.35 ≈ 1.1 倍玩家：跑去救人该比推进快一点
            bot.getNavigation().moveTo(target, 0.95D);
        }
        if (dist <= HEAL_DISTANCE && --healTimer <= 0) {
            healTimer = HEAL_INTERVAL;
            heal(target);
        }
    }

    /** 找最近的、血量不满的同队成员。 */
    @Nullable
    private LivingEntity findWounded() {
        List<LivingEntity> nearby = bot.level().getEntitiesOfClass(LivingEntity.class,
                bot.getBoundingBox().inflate(SEARCH_RADIUS, SEARCH_RADIUS, SEARCH_RADIUS),
                e -> e != bot && e.isAlive() && e.getHealth() < e.getMaxHealth() && bot.isAlly(e)
                        && !(e instanceof net.minecraft.server.level.ServerPlayer sp
                            && com.classfront.classfrontmod.match.DownedManager.get().isDowned(sp)));
        LivingEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (LivingEntity candidate : nearby) {
            double d = bot.distanceToSqr(candidate);
            if (d < bestDist) {
                bestDist = d;
                best = candidate;
            }
        }
        return best;
    }

    private void heal(@NotNull LivingEntity target) {
        target.heal(HEAL_AMOUNT);
        bot.level().playSound(null, bot.getX(), bot.getY(), bot.getZ(),
                SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.6F, 1.0F);
        if (bot.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.HAPPY_VILLAGER,
                    target.getX(), target.getY() + 1.0D, target.getZ(),
                    5, 0.3D, 0.3D, 0.3D, 0.0D);
        }
        // 治满了就换下一个
        if (target.getHealth() >= target.getMaxHealth()) {
            ally = null;
            cooldown = COOLDOWN;
        }
    }
}
