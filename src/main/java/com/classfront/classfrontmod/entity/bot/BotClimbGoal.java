package com.classfront.classfrontmod.entity.bot;

import com.classfront.classfrontmod.entity.RecruitEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;

/**
 * 让 Bot 会爬梯子 / 藤蔓 / 脚手架（BlockFront 没有，原版寻路也不支持）。
 *
 * <p><b>为什么原版爬不上去</b>：{@code WalkNodeEvaluator} 里<b>完全没有</b>梯子这个概念 ——
 * 梯子方块会被判成 {@code PathType.OPEN}（碰撞箱不是整块），寻路时走
 * {@code tryFindFirstGroundNodeBelow}，<b>直接掉回梯子底下的地板</b>。
 * 换句话说：路径图里<b>不存在「沿梯子往上」这条边</b>，AI 永远不可能自己爬楼。</p>
 *
 * <p><b>原版「爬」这件事本身是怎么发生的</b>（{@code LivingEntity#handleRelativeFrictionAndCalculateMovement}）：</p>
 *
 * <pre>
 * if ((horizontalCollision || jumping) &amp;&amp; onClimbable()) {
 *     delta = new Vec3(delta.x, 0.2, delta.z);   // 每 tick 抬 0.2 格
 * }</pre>
 *
 * <p>也就是说：<b>只要站在可攀爬方块里，并且「在跳」或「横向撞到东西」，就会往上爬</b>。
 * 我们只要在 {@link RecruitEntity#travel} 里爬的时候把 {@code jumping} 置 true，
 * 抬升就由原版自己完成，不用手写速度 —— {@code jumping} 必须在 {@code travel} 之前置位，
 * 因为 Goal 的 tick 跑在 {@code travel} 之后，而 {@code JumpControl#tick} 又会把它清掉。</p>
 *
 * <p>于是本 Goal 只负责<b>三段式流程</b>：</p>
 * <ol>
 *   <li><b>approach</b>：寻路到梯子最底下那一格（站在那一格 = {@code onClimbable()}）。</li>
 *   <li><b>climb</b>：接管移动，停在梯子中轴线上并置 {@code climbing}，一路爬到顶。</li>
 *   <li><b>exit</b>：在梯子顶端找一块能站的地板（同层或下一层），走过去站好再交还控制权。</li>
 * </ol>
 *
 * <p>触发条件是「目标在楼上 <b>且</b> 走路走不通」（{@link RecruitEntity#isObjectiveBlocked()}，
 * 由 {@link BotObjectiveGoal} 判定），所以有楼梯 / 坡道的时候 Bot 仍然走楼梯，不会瞎爬。</p>
 */
public class BotClimbGoal extends BotGoalBase {

    /** 阶段：走向梯子。 */
    private static final int PHASE_APPROACH = 0;
    /** 阶段：正在爬。 */
    private static final int PHASE_CLIMB = 1;
    /** 阶段：爬到顶了，找地方站住。 */
    private static final int PHASE_EXIT = 2;

    /** 重新扫描梯子的间隔（tick）。 */
    private static final int SCAN_INTERVAL = 8;
    /** 找梯子的水平半径（格）。 */
    private static final int SEARCH_RADIUS = 6;
    /** 找梯子时向下 / 向上看几格。 */
    private static final int SEARCH_DOWN = 2;
    private static final int SEARCH_UP = 4;
    /** 目标比自己高多少格才值得爬。 */
    private static final double MIN_ASCENT = 1.2D;
    /** 目标水平距离超过这个就不考虑爬（太远说明根本不是「就在楼上」的情况）。 */
    private static final double MAX_HORIZ = 14.0D;
    /** 走到梯子底下的超时（tick）。 */
    private static final int APPROACH_TIMEOUT = 120;
    /** 爬的超时（tick）：0.2 格/tick，240 tick 能爬 48 格，足够。 */
    private static final int CLIMB_TIMEOUT = 240;
    /** 上不了岸的超时（tick）。 */
    private static final int EXIT_TIMEOUT = 100;
    /** 爬了多少 tick 没长高就算失败。 */
    private static final int NO_PROGRESS = 40;
    /** 掉出梯子多少 tick 算失败。 */
    private static final int OFF_LADDER = 20;
    /** 失败 / 完成后隔多久再考虑爬梯子。 */
    private static final int COOLDOWN = 60;
    /** 失败后把这根梯子拉黑多久。 */
    private static final int FORGET_TICKS = 400;
    /** 走向梯子的速度倍率。 */
    private static final double WALK_SPEED = 0.9D;
    /** 爬的时候贴住梯子用的速度倍率（不指望它真走出多远）。 */
    private static final double CLIMB_SPEED = 0.35D;

    private int scanTimer;
    private int cooldownUntil;

    private int phase = PHASE_APPROACH;
    private int timer;
    @Nullable
    private BlockPos ladder;
    private int ladderTop;
    @Nullable
    private BlockPos landing;
    private double lastY;
    private int noProgress;
    @Nullable
    private BlockPos forgotten;
    private int forgottenUntil;

    public BotClimbGoal(@NotNull RecruitEntity bot) {
        super(bot);
        this.setFlags(EnumSet.of(Goal.Flag.MOVE));
    }

    // ---------------------------------------------------------------- 判定

    @Override
    public boolean canUse() {
        if (--scanTimer > 0) {
            return false;
        }
        scanTimer = SCAN_INTERVAL;
        if (!bot.isAlive() || bot.isAvoiding() || bot.tickCount < cooldownUntil) {
            return false;
        }
        BlockPos goal = bot.objectiveTarget();
        if (goal == null) {
            return false;
        }
        // ★ 只有「就在楼上、而且走路走不通」才爬（有楼梯就让人家走楼梯）
        if (goal.getY() - bot.getY() <= MIN_ASCENT || !bot.isObjectiveBlocked()) {
            return false;
        }
        double horiz = Math.hypot(goal.getX() + 0.5D - bot.getX(), goal.getZ() + 0.5D - bot.getZ());
        if (horiz > MAX_HORIZ) {
            return false;
        }
        Ladder found = findLadder(goal);
        if (found == null) {
            return false;
        }
        this.ladder = found.base();
        this.ladderTop = found.top();
        this.landing = null;
        this.phase = onLadder() ? PHASE_CLIMB : PHASE_APPROACH;
        this.timer = 0;
        this.noProgress = 0;
        this.lastY = bot.getY();
        return true;
    }

    @Override
    public void start() {
        if (phase == PHASE_APPROACH && ladder != null) {
            bot.getNavigation().moveTo(ladder.getX() + 0.5D, ladder.getY(), ladder.getZ() + 0.5D, WALK_SPEED);
        }
    }

    @Override
    public boolean canContinueToUse() {
        if (!bot.isAlive() || bot.isAvoiding() || ladder == null) {
            return false;
        }
        if (phase == PHASE_EXIT) {
            return landing != null && timer <= EXIT_TIMEOUT;
        }
        return bot.getY() < ladderTop + 0.95D;
    }

    @Override
    public void tick() {
        switch (phase) {
            case PHASE_APPROACH -> tickApproach();
            case PHASE_CLIMB -> tickClimb();
            case PHASE_EXIT -> tickExit();
            default -> { }
        }
    }

    @Override
    public void stop() {
        bot.setClimbing(false);
        ladder = null;
        landing = null;
        phase = PHASE_APPROACH;
        timer = 0;
    }

    // ---------------------------------------------------------------- 三段

    /** 走向梯子：走到「站在可攀爬方块里」为止。 */
    private void tickApproach() {
        if (ladder == null) {
            return;
        }
        timer++;
        if (onLadder()) {
            bot.getNavigation().stop();
            phase = PHASE_CLIMB;
            lastY = bot.getY();
            noProgress = 0;
            timer = 0;
            return;
        }
        if (bot.getNavigation().isDone()) {
            double dx = ladder.getX() + 0.5D - bot.getX();
            double dz = ladder.getZ() + 0.5D - bot.getZ();
            if (Math.hypot(dx, dz) > 1.6D) {
                fail(ladder);       // 压根没路 / 走偏了：拉黑它，别在这儿磨
                return;
            }
            // 已经到梯子旁边了却没站进去（寻路终点差半格）：自己挤进去
            bot.getMoveControl().setWantedPosition(
                    ladder.getX() + 0.5D, bot.getY(), ladder.getZ() + 0.5D, WALK_SPEED);
        }
        if (timer > APPROACH_TIMEOUT) {
            fail(ladder);
        }
    }

    /** 爬：站住（沿中轴线）+ 置 climbing，抬升交给原版。 */
    private void tickClimb() {
        if (ladder == null) {
            return;
        }
        timer++;
        bot.getNavigation().stop();
        if (bot.getY() >= ladderTop + 0.95D) {
            beginExit();
            return;
        }
        if (!bot.onClimbable()) {
            if (++noProgress > OFF_LADDER || timer > CLIMB_TIMEOUT) {
                fail(ladder);       // 掉出梯子了
            }
            return;
        }
        bot.setClimbing(true);
        BlockState state = bot.level().getBlockState(bot.blockPosition());
        Direction facing = state.hasProperty(LadderBlock.FACING)
                ? state.getValue(LadderBlock.FACING) : Direction.NORTH;
        // 稍稍往梯子板靠：既保证留在梯子那一格里，也顺便满足原版的 horizontalCollision 条件
        bot.getMoveControl().setWantedPosition(
                ladder.getX() + 0.5D - facing.getStepX() * 0.3D,
                bot.getY(),
                ladder.getZ() + 0.5D - facing.getStepZ() * 0.3D,
                CLIMB_SPEED);
        if (bot.getY() > lastY + 0.05D) {
            lastY = bot.getY();
            noProgress = 0;
        } else if (++noProgress > NO_PROGRESS || timer > CLIMB_TIMEOUT) {
            fail(ladder);
        }
    }

    /** 上岸：找一块能站的地板走过去。 */
    private void tickExit() {
        if (landing == null) {
            return;
        }
        timer++;
        bot.setClimbing(false);
        bot.getNavigation().stop();
        bot.getMoveControl().setWantedPosition(
                landing.getX() + 0.5D, bot.getY(), landing.getZ() + 0.5D, WALK_SPEED);
        double dx = landing.getX() + 0.5D - bot.getX();
        double dz = landing.getZ() + 0.5D - bot.getZ();
        boolean there = bot.onGround() && Math.hypot(dx, dz) < 0.9D;
        if (there || timer > EXIT_TIMEOUT) {
            cooldownUntil = bot.tickCount + COOLDOWN;
            stop();
        }
    }

    private void beginExit() {
        bot.setClimbing(false);
        landing = findLanding();
        if (landing == null) {
            fail(ladder);
            return;
        }
        phase = PHASE_EXIT;
        timer = 0;
    }

    /** 放弃：把这根梯子拉黑一会儿，并进入冷却。 */
    private void fail(@Nullable BlockPos column) {
        if (column != null) {
            forgotten = new BlockPos(column.getX(), 0, column.getZ());
            forgottenUntil = bot.tickCount + FORGET_TICKS;
        }
        cooldownUntil = bot.tickCount + COOLDOWN;
        stop();
    }

    // ---------------------------------------------------------------- 搜索

    /** 我现在是不是站在可攀爬方块里（在梯子上）。 */
    private boolean onLadder() {
        return bot.onClimbable();
    }

    private boolean isClimbable(@NotNull Level level, @NotNull BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockState(pos).is(BlockTags.CLIMBABLE);
    }

    /** 脚下是不是有能站的实心地板。 */
    private boolean hasFloor(@NotNull Level level, @NotNull BlockPos feet) {
        BlockPos below = feet.below();
        if (!level.isLoaded(below)) {
            return false;
        }
        BlockState floor = level.getBlockState(below);
        return !floor.isAir() && !floor.getCollisionShape(level, below).isEmpty();
    }

    /** 这一格能不能站人（下面有地板、自身与头顶是空的）。 */
    private boolean standable(@NotNull Level level, @NotNull BlockPos feet) {
        if (!level.isLoaded(feet) || !level.isLoaded(feet.above())) {
            return false;
        }
        return free(level, feet) && free(level, feet.above()) && hasFloor(level, feet);
    }

    private boolean free(@NotNull Level level, @NotNull BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.isAir() || state.getCollisionShape(level, pos).isEmpty();
    }

    /**
     * 找一根「能把我往上送」的梯子。
     *
     * <p>评分：梯顶离目标越近越好，再稍微偏好离自己近的，避免绕远路去爬一根反方向的梯子。</p>
     */
    @Nullable
    private Ladder findLadder(@NotNull BlockPos goal) {
        Level level = bot.level();
        BlockPos origin = bot.blockPosition();
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        Ladder best = null;
        double bestScore = Double.MAX_VALUE;
        int minY = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight();

        for (int dx = -SEARCH_RADIUS; dx <= SEARCH_RADIUS; dx++) {
            for (int dz = -SEARCH_RADIUS; dz <= SEARCH_RADIUS; dz++) {
                int x = origin.getX() + dx;
                int z = origin.getZ() + dz;
                if (forgotten != null && forgotten.getX() == x && forgotten.getZ() == z
                        && bot.tickCount < forgottenUntil) {
                    continue;
                }
                int base = -1;
                for (int dy = -SEARCH_DOWN; dy <= SEARCH_UP && base < 0; dy++) {
                    if (isClimbable(level, mp.set(x, origin.getY() + dy, z))) {
                        base = origin.getY() + dy;
                    }
                }
                if (base < 0) {
                    continue;
                }
                int low = base;
                while (low - 1 > minY && isClimbable(level, mp.set(x, low - 1, z))) {
                    low--;
                }
                int top = base;
                while (top + 1 < maxY && isClimbable(level, mp.set(x, top + 1, z))) {
                    top++;
                }
                if (top - low < 1) {
                    continue;                          // 至少要两格才叫梯子
                }
                if (top < origin.getY()) {
                    continue;                          // 整根都在脚下：爬了没用
                }
                if (!hasFloor(level, new BlockPos(x, low, z))) {
                    continue;                          // 底下没地板：站不上去
                }
                double score = Math.hypot(x + 0.5D - (goal.getX() + 0.5D), z + 0.5D - (goal.getZ() + 0.5D))
                        + Math.abs((top + 1.0D) - goal.getY()) * 1.5D
                        + Math.hypot(dx, dz) * 0.35D;
                if (score < bestScore) {
                    bestScore = score;
                    best = new Ladder(new BlockPos(x, low, z), top);
                }
            }
        }
        return best;
    }

    /** 梯子顶端旁边能站的位置：优先同层，其次下一层。 */
    @Nullable
    private BlockPos findLanding() {
        Level level = bot.level();
        BlockPos here = bot.blockPosition();
        int feet = Mth.floor(bot.getY());
        for (int y = feet; y >= feet - 2 && y > level.getMinBuildHeight(); y--) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) {
                        continue;
                    }
                    BlockPos at = new BlockPos(here.getX() + dx, y, here.getZ() + dz);
                    if (standable(level, at)) {
                        return at;
                    }
                }
            }
        }
        return null;
    }

    /** 一根梯子：最底下那一格 + 最顶那一格的 y。 */
    private record Ladder(@NotNull BlockPos base, int top) {
    }
}
