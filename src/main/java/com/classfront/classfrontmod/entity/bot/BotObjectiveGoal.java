package com.classfront.classfrontmod.entity.bot;

import com.classfront.classfrontmod.entity.RecruitEntity;
import com.classfront.classfrontmod.match.MatchStage;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.List;

/**
 * 推进 Goal（BlockFront 的 {@code nU}）：没有交火时，朝模式给的「目标点」走。
 *
 * <p>这是 Bot 表现得像真人<b>轮转推进</b>的全部原因 —— 不需要任何模式专属的战斗逻辑，
 * 只要给一个点，{@link BotShootGoal} 会在遭遇敌人时因为优先级更高自动接管。</p>
 *
 * <p><b>★ 目标点就是据点那个点本身</b>：中途不再取「朝那个方向的随机落点」。
 * 之前用 {@code LandRandomPos.getPosTowards} 取散兵落点，结果是 Bot 经常被随机点带偏，
 * 表现为「找不到据点」；现在<b>寻路目标恒等于据点坐标</b>，先保证一定能走到。</p>
 *
 * <p><b>★ 到点以后再随便走</b>：站进点里就切成「游走模式」—— 在点周围
 * {@link #WANDER_RADIUS} 格内随机挑个落脚点走过去，走完原地待一会儿再挑下一个。
 * 于是占领时一队 Bot 是散在点里的，而不是全员叠在圆心那一格。</p>
 *
 * <p><b>★ 防抱团（行进中）</b>：{@link #separation()} 在重算路径时算一个「离队友远一点」的
 * 小偏移（最多 {@link #SEPARATION_PUSH} 格）。只在真的贴到一起时才生效，
 * 幅度远小于占领半径，不会影响「找到据点」。</p>
 *
 * <p><b>★ 爬梯子</b>：这里只负责<b>判定「走路走不通」</b>（路径为空 / 路径终点明显到不了据点），
 * 写进 {@link RecruitEntity#setObjectiveBlocked}；真正的攀爬交给 {@link BotClimbGoal}。</p>
 */
public class BotObjectiveGoal extends BotGoalBase {

    /** 重算间隔的上限（tick）。 */
    private static final int MAX_RECALC = 100;
    /** 重算间隔的下限（tick）。 */
    private static final int MIN_RECALC = 5;
    /**
     * 认为「已经到了」的水平距离。
     *
     * <p>与占领半径（{@code CapturePointBase.DEFAULT_RADIUS = 3}）对齐：
     * 站进来就算到了，之后交给游走模式。</p>
     */
    private static final double ARRIVE = 3.0D;
    /**
     * 认为「已经到了」的垂直距离。
     *
     * <p>★ 只容忍 1.5 格：MC 一层楼也就 3~4 格高，以前放 3 格的结果是
     * 站在楼下的 Bot 也算「到了」，开启游走模式在楼下墙后面转圈，
     * 永远触发不了爬梯。收到 1.5 格后，隔一层楼就老老实实找梯子/楼梯。</p>
     */
    private static final double ARRIVE_Y = 1.5D;
    /** 到点后游走的范围（格）：必须小于占领半径，否则会走出点。 */
    private static final double WANDER_RADIUS = 2.6D;
    /** 到点后原地待多久再换下一个落脚点（tick，随机区间）。 */
    private static final int WANDER_WAIT_MIN = 40;
    private static final int WANDER_WAIT_MAX = 140;
    /** 判定「和队友贴太近」的距离（格）。 */
    private static final double SEPARATION = 2.2D;
    /** 贴太近时目标点最多错开多少格。 */
    private static final double SEPARATION_PUSH = 1.4D;
    /** 行进时横向散开的最大幅度（格）。 */
    private static final double SPREAD_MAX = 2.5D;
    /** 横向散开幅度 = 水平距离 × 这个系数（越靠近据点越收拢）。 */
    private static final double SPREAD_FACTOR = 0.12D;
    /** 水平距离小于这个值就不散开了（老老实实走到点上）。 */
    private static final double SPREAD_MIN_DIST = 10.0D;
    /** 连续多少 tick 没靠近目标就算「卡住」。 */
    private static final int STUCK_TICKS = 40;
    /** 靠近多少格才算「有进展」（小于它就不算进展）。 */
    private static final double PROGRESS = 0.5D;
    /** 反复卡死时把这个点拉黑多久（tick）。 */
    private static final int BLOCK_TICKS = 200;
    /** 路径「明显走不到」持续多少 tick 才上报（避免刚发请求的那一两 tick 误判）。 */
    private static final int BAD_PATH_TICKS = 8;
    /** 路径终点离据点多远就算「没走到」（格）。 */
    private static final double BAD_PATH_DIST = 4.0D;
    /**
     * 基础移动速度（会再乘 0.85~1.15 的随机抖动）。
     *
     * <p>0.85 × 属性 0.35 → 相对玩家约 0.9 倍：推进时比玩家走路略慢，
     * 玩家能跟上队伍，而 Bot 也不会慢到掉队。交火中的加压速度在
     * {@code BotShootGoal} 里单独给高一点。</p>
     */
    private static final double BASE_SPEED = 0.85D;

    @NotNull
    private final PathNavigation navigation;
    private final double speed;

    @Nullable
    private BlockPos objective;
    @Nullable
    private Vec3 destination;
    private int recalcTimer;
    /** BF 的 {@code fJ}：一次推进只能发起一次寻路，避免反复重算。 */
    private boolean fresh = true;
    private int stuckTicks;
    private double lastDist = Double.MAX_VALUE;
    @Nullable
    private BlockPos blocked;
    private int blockedUntil;
    /** 到点后的游走模式。 */
    private boolean wandering;
    /** 游走之间原地待命的倒计时。 */
    private int wanderWait;
    /** 路径「明显走不到」的连续计数。 */
    private int badPathTicks;
    /**
     * 本 Bot 的「散兵偏好」（{@code -1 .. 1}）：由 UUID 决定，一局内不变。
     *
     * <p>同一队里每个 Bot 的值不同 → 行军时各自往自己那一侧偏，走成散兵线而不是一条纵队。</p>
     */
    private final double spreadBias;
    /** 上次寻路带没带横向偏移（用于「带偏移走不通就先不偏」）。 */
    private boolean usedSpread;
    /** 在多长时间内不再横向散开（tick）。 */
    private int noSpreadUntil;

    public BotObjectiveGoal(@NotNull RecruitEntity bot, double speed) {
        super(bot);
        this.navigation = bot.getNavigation();
        this.speed = speed;
        long bits = bot.getUUID().getLeastSignificantBits();
        this.spreadBias = ((bits % 2000L) / 1000.0D) - 1.0D;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE));
    }

    public BotObjectiveGoal(@NotNull RecruitEntity bot) {
        this(bot, BASE_SPEED);
    }

    // ---------------------------------------------------------------- 判定

    /** 到目标的水平距离。 */
    private double horizontalTo(@NotNull Vec3 at) {
        double dx = at.x - bot.getX();
        double dz = at.z - bot.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** 是否已经站进点里（水平 + 垂直都要算）。 */
    private boolean arrived(@NotNull Vec3 at) {
        return horizontalTo(at) <= ARRIVE && Math.abs(at.y - bot.getY()) <= ARRIVE_Y;
    }

    @Override
    public boolean canUse() {
        if (bot.isClimbing()) {
            return false;                 // 正在爬梯子，别抢移动
        }
        if (--recalcTimer > 0) {
            return false;
        }
        if (bot.getTarget() != null || bot.isAvoiding()) {
            return false;                 // 交火中 / 正在躲避，交给更高优先级的 Goal
        }
        if (!(bot.match() instanceof BotObjectives objectives)) {
            return false;                 // 没有对局就没有目标点（自由玩法靠闲逛 Goal）
        }
        BlockPos target = objectives.objectiveFor(bot);
        if (target == null) {
            return false;
        }
        // ★ 目标点发布给爬梯 Goal
        bot.setObjectiveTarget(target);
        // 反复卡死在这个点上：先放一放，别在这儿原地转圈
        if (target.equals(blocked) && bot.tickCount < blockedUntil) {
            return false;
        }
        if (!target.equals(blocked)) {
            blocked = null;
        }
        this.objective = target;
        Vec3 at = Vec3.atBottomCenterOf(target);

        if (arrived(at)) {
            // ★ 已经在点上了：到点以后再「随便走」，别全员叠在圆心
            bot.setObjectiveBlocked(false);
            if (--wanderWait > 0) {
                return false;             // 站一会儿再动
            }
            Vec3 spot = wanderSpot(at);
            if (spot == null) {
                wanderWait = WANDER_WAIT_MIN;
                return false;
            }
            this.destination = spot;
            this.wandering = true;
            this.wanderWait = WANDER_WAIT_MIN + bot.getRandom().nextInt(WANDER_WAIT_MAX - WANDER_WAIT_MIN);
            this.recalcTimer = MIN_RECALC;
            this.stuckTicks = 0;
            this.badPathTicks = 0;
            this.lastDist = Double.MAX_VALUE;
            return fresh;
        }

        double horiz = horizontalTo(at);
        double dy = at.y - bot.getY();
        double dist = Math.sqrt(horiz * horiz + dy * dy);
        recalcTimer = Math.max(MIN_RECALC, (int) (MAX_RECALC * Math.min(1.0D, dist / 100.0D)));
        this.wandering = false;
        this.stuckTicks = 0;
        this.lastDist = dist;
        // ★ 目标就是据点那个点。只有两种情况才允许偏一点：
        //   ① 和队友贴太近（避让）；② 远距离行军时按个体偏好横向散开（散兵线）。
        //   两种偏移都会随距离收敛，保证最后一定能走到点上。
        Vec3 dest = at;
        Vec3 away = separation();
        if (away != null) {
            dest = dest.add(away);
        }
        Vec3 spread = spread(horiz, at);
        if (spread != null) {
            dest = dest.add(spread);
        }
        this.usedSpread = spread != null;
        this.destination = dest;
        return fresh;
    }

    @Override
    public boolean canContinueToUse() {
        if (bot.isAvoiding() || bot.getTarget() != null || bot.isClimbing()) {
            navigation.stop();
            fresh = true;
            stuckTicks = 0;
            return false;
        }
        // 结算阶段就别再往点里冲了
        if (bot.match() != null && MatchStage.ID_POST.equals(bot.match().stageId())) {
            fresh = true;
            stuckTicks = 0;
            return false;
        }
        if (wandering && objective != null && !arrived(Vec3.atBottomCenterOf(objective))) {
            return false;                 // 走着走着出点了 → 重新走回来
        }
        if (navigation.isDone()) {
            // 路走完了（可能是半路失败）→ 立刻允许重算，别干等 recalcTimer
            fresh = true;
            recalcTimer = 0;
            return false;
        }
        return true;
    }

    @Override
    public void start() {
        if (bot.getTarget() == null && objective != null && destination != null && fresh) {
            double jitter = speed * (0.85D + bot.getRandom().nextDouble() * 0.3D);
            navigation.moveTo(destination.x, destination.y, destination.z, jitter);
            fresh = false;
            // 开始向目标点推进（出发）→ 喊一声（BF 0.9 定义了但没接线，这里补上）
            bot.onGoVoice();
            // ★ 刚发起的路径就走不通 → 立刻上报（本 Goal 下一 tick 就会因为 isDone 停掉，
            //   所以「走不通」这个结论必须在这里就得出来，不能等 tick 慢慢数）
            Path path = navigation.getPath();
            if (path == null || pathBad(path)) {
                bot.setObjectiveBlocked(true);
                if (usedSpread) {
                    // 带横向偏移走不通（多半是偏到墙里去了）：先老实走一段
                    noSpreadUntil = bot.tickCount + 100;
                }
            } else {
                badPathTicks = 0;
                bot.setObjectiveBlocked(false);
            }
        }
    }

    @Override
    public void tick() {
        if (objective == null) {
            return;
        }
        Vec3 at = Vec3.atBottomCenterOf(objective);
        if (arrived(at)) {
            stuckTicks = 0;
            badPathTicks = 0;
            bot.setObjectiveBlocked(false);
            return;
        }
        if (wandering) {
            return;
        }
        // ★ 上报「走路走不通」，让 BotClimbGoal 决定要不要爬梯子
        updateBlocked();
        double d = Math.sqrt(bot.distanceToSqr(at));
        if (d < lastDist - PROGRESS) {
            lastDist = d;
            stuckTicks = 0;
            return;
        }
        if (++stuckTicks >= STUCK_TICKS) {
            stuckTicks = 0;
            // 换一个点走走（可能是这个方向压根过不去）
            blocked = objective;
            blockedUntil = bot.tickCount + BLOCK_TICKS;
            navigation.stop();
            fresh = true;
            recalcTimer = MIN_RECALC;
        }
    }

    @Override
    public void stop() {
        objective = null;
        destination = null;
        fresh = true;
        wandering = false;
    }

    // ---------------------------------------------------------------- 辅助

    /**
     * 判定「这条路径明显到不了据点」并上报给实体。
     *
     * <p>两种情况算走不通：① 压根没算出路径；② 算出来了但终点明显比据点低一层、
     * 或者水平差了 {@link #BAD_PATH_DIST} 格以上（典型就是「据点在楼上，我只能走到楼下」）。</p>
     */
    private void updateBlocked() {
        if (objective == null) {
            return;
        }
        Path path = navigation.getPath();
        badPathTicks = (path == null || pathBad(path)) ? badPathTicks + 1 : 0;
        bot.setObjectiveBlocked(badPathTicks >= BAD_PATH_TICKS || stuckTicks > STUCK_TICKS / 2);
    }

    /** 这条路径是不是明显到不了据点（在楼下 / 差得远）。 */
    private boolean pathBad(@NotNull Path path) {
        if (objective == null) {
            return false;
        }
        net.minecraft.world.level.pathfinder.Node end = path.getEndNode();
        if (end == null) {
            return true;
        }
        double dx = end.x + 0.5D - (objective.getX() + 0.5D);
        double dz = end.z + 0.5D - (objective.getZ() + 0.5D);
        return end.y < objective.getY() - 1 || Math.hypot(dx, dz) > BAD_PATH_DIST;
    }

    /** 在点里随便挑个落脚点（一定落在占领半径内）。 */
    @Nullable
    private Vec3 wanderSpot(@NotNull Vec3 at) {
        for (int i = 0; i < 6; i++) {
            Vec3 spot = LandRandomPos.getPos(bot, 5, 2);
            if (spot == null) {
                continue;
            }
            double dx = spot.x - at.x;
            double dz = spot.z - at.z;
            double d = Math.hypot(dx, dz);
            if (d <= WANDER_RADIUS) {
                return spot;
            }
            if (d > 0.001D) {
                // 出圈了就把这个落点拉回圈内，仍然是随机方向
                return new Vec3(at.x + dx / d * WANDER_RADIUS, spot.y, at.z + dz / d * WANDER_RADIUS);
            }
        }
        return null;
    }

    /**
     * 远距离行军时的横向散开（散兵线）。
     *
     * <p>幅度 = {@code min(SPREAD_MAX, 水平距离 × SPREAD_FACTOR)}，方向是「朝目标」的左/右
     * 法向，正负由本 Bot 的 {@link #spreadBias} 决定 —— 于是同队不同的人往不同的侧偏。
     * 距离小于 {@link #SPREAD_MIN_DIST} 时返回 null，最后几格一定是精准走到点上。</p>
     */
    @Nullable
    private Vec3 spread(double horiz, @NotNull Vec3 at) {
        if (horiz < SPREAD_MIN_DIST || bot.tickCount < noSpreadUntil) {
            return null;
        }
        double dx = at.x - bot.getX();
        double dz = at.z - bot.getZ();
        double len = Math.hypot(dx, dz);
        if (len < 0.5D) {
            return null;
        }
        double amount = Math.min(SPREAD_MAX, horiz * SPREAD_FACTOR) * spreadBias;
        return new Vec3(-dz / len * amount, 0.0D, dx / len * amount);
    }

    /**
     * 和队友贴太近时的避让偏移（远离所有贴身的队友）。
     *
     * <p>只在真的挨在一起时才返回非 null，幅度最多 {@link #SEPARATION_PUSH} 格 ——
     * 远小于占领半径，不会把 Bot 推出据点。</p>
     */
    @Nullable
    private Vec3 separation() {
        AABB box = bot.getBoundingBox().inflate(SEPARATION, 1.0D, SEPARATION);
        List<RecruitEntity> mates = bot.level().getEntitiesOfClass(RecruitEntity.class, box,
                e -> e != bot && e.isAlive() && bot.isAlly(e));
        if (mates.isEmpty()) {
            return null;
        }
        double sx = 0.0D;
        double sz = 0.0D;
        for (RecruitEntity mate : mates) {
            double dx = bot.getX() - mate.getX();
            double dz = bot.getZ() - mate.getZ();
            double d = Math.hypot(dx, dz);
            if (d < 0.01D) {
                // 完全重叠：随便挑个方向
                double ang = bot.getRandom().nextDouble() * Math.PI * 2.0D;
                dx = Math.cos(ang);
                dz = Math.sin(ang);
                d = 1.0D;
            }
            sx += dx / d;
            sz += dz / d;
        }
        double len = Math.hypot(sx, sz);
        if (len < 0.01D) {
            return null;
        }
        return new Vec3(sx / len * SEPARATION_PUSH, 0.0D, sz / len * SEPARATION_PUSH);
    }
}
