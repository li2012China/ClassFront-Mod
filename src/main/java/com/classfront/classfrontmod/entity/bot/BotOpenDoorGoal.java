package com.classfront.classfrontmod.entity.bot;

import com.classfront.classfrontmod.entity.RecruitEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;

/**
 * 士兵自己开门（替换原版 {@code OpenDoorGoal}）。
 *
 * <p>为什么不用原版的：{@code DoorInteractGoal#canUse} 有两条硬门槛 ——</p>
 * <ol>
 *   <li>{@code mob.horizontalCollision} 必须为 true：<b>得先撞上门</b>才可能开门；</li>
 *   <li>它只在当前路径的<b>后几个节点</b>上找门 —— 而原版 {@code GroundPathNavigation}
 *       压根不把关着的门算进路径（见 {@link BotPathNavigation}），于是路径上根本没有门节点。</li>
 * </ol>
 *
 * <p>这个 Goal 主动往前看：路径接下来的几个节点 + 脚下一圈，只要发现<b>关着的门</b>就开。
 * 开门时<b>上下两半一起开</b>（{@code DoorBlock#setOpen} 只改传入的那一半，只开一半下半仍挡路）。</p>
 */
public class BotOpenDoorGoal extends BotGoalBase {

    /** 扫描间隔（tick）：开门不是每 tick 都要做的事。 */
    private static final int SCAN_INTERVAL = 4;
    /** 认门的水平距离上限。 */
    private static final double REACH = 3.0D;
    /** 走多远算「过去了」→ 关门。 */
    private static final double LEFT_BEHIND = 3.5D;
    /** 关门前要确认没人卡在门洞里。 */
    private static final double OCCUPIED = 1.6D;

    private int scanTimer;
    @Nullable
    private BlockPos door;
    private int holdTicks;

    public BotOpenDoorGoal(@NotNull RecruitEntity bot) {
        super(bot);
        // 不占 MOVE：走路和开门可以同时进行，否则 Bot 会「停下来 → 开门 → 再起步」
        this.setFlags(EnumSet.noneOf(Goal.Flag.class));
    }

    // ---------------------------------------------------------------- 扫描

    @Override
    public boolean canUse() {
        if (--scanTimer > 0) {
            return false;
        }
        scanTimer = SCAN_INTERVAL;
        if (!bot.isAlive() || bot.isAvoiding()) {
            return false;
        }
        this.door = findDoor();
        return door != null;
    }

    @Override
    public void start() {
        holdTicks = 0;
        if (door != null) {
            setDoorOpen(door, true);
        }
    }

    @Override
    public boolean canContinueToUse() {
        if (door == null || !bot.isAlive()) {
            return false;
        }
        BlockState state = bot.level().getBlockState(door);
        if (!(state.getBlock() instanceof DoorBlock)) {
            return false;   // 门被拆了
        }
        double d = Math.sqrt(bot.distanceToSqr(door.getX() + 0.5, bot.getY(), door.getZ() + 0.5));
        if (d > LEFT_BEHIND) {
            // 已经走过去了：门洞里没人就顺手带上
            if (!occupied()) {
                setDoorOpen(door, false);
                return false;
            }
            // 后面还有人：再撑一会儿，超时就交给下一轮扫描重新接管
            if (++holdTicks > 60) {
                return false;
            }
        } else if (!state.getValue(DoorBlock.OPEN)) {
            // 被红石/别人关上了，再开一次
            setDoorOpen(door, true);
        }
        return true;
    }

    @Override
    public void stop() {
        door = null;
        holdTicks = 0;
    }

    /** 门洞里是不是还站着人（含自己）。 */
    private boolean occupied() {
        Level level = bot.level();
        if (door == null) {
            return false;
        }
        AABB box = new AABB(door.getX(), door.getY(), door.getZ(),
                door.getX() + 1.0D, door.getY() + 1.0D, door.getZ() + 1.0D)
                .inflate(OCCUPIED, 1.0D, OCCUPIED);
        return !level.getEntitiesOfClass(LivingEntity.class, box, LivingEntity::isAlive).isEmpty();
    }

    /**
     * 找一扇「挡路的、关着的门」：优先看路径接下来的几个节点，再看脚下一圈。
     *
     * @return 门的<b>任意一半</b>的坐标；没有就 null
     */
    @Nullable
    private BlockPos findDoor() {
        BlockPos fromPath = scanPath();
        return fromPath != null ? fromPath : scanAround();
    }

    @Nullable
    private BlockPos scanPath() {
        PathNavigation navigation = bot.getNavigation();
        if (!(navigation instanceof GroundPathNavigation)) {
            return null;
        }
        Path path = navigation.getPath();
        if (path == null || path.isDone()) {
            return null;
        }
        int end = Math.min(path.getNextNodeIndex() + 3, path.getNodeCount());
        for (int i = path.getNextNodeIndex(); i < end; i++) {
            Node node = path.getNode(i);
            BlockPos at = new BlockPos(node.x, node.y, node.z);
            BlockPos hit = checkColumn(at);
            if (hit != null) {
                return hit;
            }
        }
        return null;
    }

    /** 兜底：脚下这一层与上一层，周围一圈（含斜角）。 */
    @Nullable
    private BlockPos scanAround() {
        BlockPos base = bot.blockPosition();
        for (int dy = 0; dy <= 1; dy++) {
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                BlockPos at = base.relative(dir).above(dy);
                BlockPos hit = checkColumn(at);
                if (hit != null) {
                    return hit;
                }
            }
        }
        // 自己脚下这一格（站在门洞里的情况）
        return checkColumn(base);
    }

    /** 检查这一格（及它上面一格）是不是「关着的、能开的门」。 */
    @Nullable
    private BlockPos checkColumn(@NotNull BlockPos at) {
        BlockPos lower = isClosedDoor(at) ? at
                : (isClosedDoor(at.above()) ? at.above() : null);
        if (lower == null) {
            return null;
        }
        // 太远的门不关我们的事（比如隔着一堵墙的另一扇）
        if (bot.distanceToSqr(lower.getX() + 0.5, bot.getY(), lower.getZ() + 0.5) > REACH * REACH) {
            return null;
        }
        return lower;
    }

    private boolean isClosedDoor(@NotNull BlockPos pos) {
        Level level = bot.level();
        if (!level.isLoaded(pos)) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof DoorBlock door)) {
            return false;
        }
        if (state.getValue(DoorBlock.OPEN)) {
            return false;    // 已经开着
        }
        // 铁门（canOpenByHand=false）不开 —— 关卡里常用来表达「过不去」
        return door.type().canOpenByHand();
    }

    /**
     * 开关门：{@link DoorBlock#setOpen} 只改传入的那一半，所以上下两半要分别调用，
     * 否则只开一半、下半的碰撞箱还在，Bot 照样过不去。
     */
    private void setDoorOpen(@NotNull BlockPos pos, boolean open) {
        Level level = bot.level();
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof DoorBlock door)) {
            return;
        }
        door.setOpen(bot, level, state, pos, open);
        BlockPos other = state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER ? pos.above() : pos.below();
        BlockState otherState = level.getBlockState(other);
        if (otherState.getBlock() instanceof DoorBlock otherDoor && otherDoor.type() == door.type()) {
            otherDoor.setOpen(bot, level, otherState, other, open);
        }
    }
}
