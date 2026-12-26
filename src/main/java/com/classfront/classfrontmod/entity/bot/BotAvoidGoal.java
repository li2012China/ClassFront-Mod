package com.classfront.classfrontmod.entity.bot;

import com.classfront.classfrontmod.entity.RecruitEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;

/**
 * 躲避基类（BlockFront 的 {@code nN}）：在半径内找到危险物，朝<b>远离它</b>的方向跑。
 *
 * <p>躲避期间会把 Bot 标记为 {@code avoiding}（BF 的 {@code G(true)} / {@code bD()}）——
 * 射击 Goal 与推进 Goal 都会因为这个标记让位，于是「躲」能真正打断「冲」。</p>
 *
 * @param <T> 要躲的实体类型
 */
public abstract class BotAvoidGoal<T extends Entity> extends BotGoalBase {

    /** 重新选逃跑落点的间隔（tick）。 */
    private static final int REPATH_INTERVAL = 20;
    /** 逃跑移动速度：0.95 × 属性 0.35 ≈ 1.1 倍玩家（躲手雷可以比推进快一点）。 */
    private static final float FLEE_SPEED = 0.95F;

    protected final float radius;
    @NotNull
    protected final PathNavigation navigation;

    @Nullable
    protected T danger;
    @Nullable
    protected Path path;
    private int repathTimer;

    protected BotAvoidGoal(@NotNull RecruitEntity bot, float radius) {
        super(bot);
        this.radius = radius;
        this.navigation = bot.getNavigation();
        this.setFlags(EnumSet.of(Goal.Flag.MOVE));
    }

    /** 要躲的实体类型。 */
    @NotNull
    protected abstract Class<T> dangerClass();

    /** 这个实体现在危险吗（比如手雷要落地满 10 tick 才算、友善的不算）。 */
    protected abstract boolean isDanger(@NotNull T entity);

    @Override
    public boolean canUse() {
        this.danger = null;
        double nearest = Double.MAX_VALUE;
        AABB box = AABB.unitCubeFromLowerCorner(bot.position()).inflate(radius, radius, radius);
        for (Entity candidate : bot.level().getEntitiesOfClass(dangerClass(), box)) {
            if (!candidate.isAlive() || !isDanger(dangerClass().cast(candidate))) {
                continue;
            }
            double d = candidate.distanceTo(bot);
            if (d < nearest) {
                nearest = d;
                this.danger = dangerClass().cast(candidate);
            }
        }
        if (danger == null) {
            return false;
        }
        Vec3 at = danger.position();
        Vec3 away = DefaultRandomPos.getPosAway(bot, 16, 7, at);
        // 落点必须比现在更远，否则等于往危险里钻
        if (away == null || away.distanceTo(at) < danger.distanceTo(bot)) {
            return false;
        }
        this.path = navigation.createPath(away.x, away.y, away.z, 0);
        return path != null;
    }

    @Override
    public boolean canContinueToUse() {
        if (danger == null || danger.isRemoved() || bot.distanceTo(danger) > radius) {
            return false;
        }
        if (--repathTimer <= 0) {
            repathTimer = REPATH_INTERVAL;
            Vec3 away = DefaultRandomPos.getPosAway(bot, 16, 7, danger.position());
            if (away != null) {
                this.path = navigation.createPath(away.x, away.y, away.z, 0);
                if (path != null) {
                    navigation.moveTo(path, FLEE_SPEED);
                }
            }
        }
        return !navigation.isDone();
    }

    @Override
    public void start() {
        bot.setAvoiding(true);
        if (path != null) {
            navigation.moveTo(path, FLEE_SPEED);
        }
    }

    @Override
    public void stop() {
        danger = null;
        path = null;
        bot.setAvoiding(false);
    }
}
