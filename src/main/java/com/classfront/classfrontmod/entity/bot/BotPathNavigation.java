package com.classfront.classfrontmod.entity.bot;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

/**
 * Bot 专用地面导航：在原版 {@link GroundPathNavigation} 上补两处坑。
 *
 * <p><b>坑 1：关着的门不进路径。</b>原版 {@code GroundPathNavigation#createPathFinder} 只写了
 * {@code nodeEvaluator.setCanPassDoors(true)}，<b>没有</b> {@code setCanOpenDoors(true)}；
 * 而 {@code NodeEvaluator#canOpenDoors} 字段默认 false。于是</p>
 *
 * <pre>
 * if (pathType == DOOR_WOOD_CLOSED &amp;&amp; this.canOpenDoors() &amp;&amp; canPassDoors()) {
 *     pathType = WALKABLE_DOOR;
 * }</pre>
 *
 * <p>永远不成立 —— {@code DOOR_WOOD_CLOSED} 的 malus 是 -1（不可通行），
 * 结果就是「关着的门不进路径」。AI 要么绕远路，要么直接放弃寻路，
 * 表现就是<b>站在门前不动、永远不会开门</b>（原木门也一样，因为这是寻路层的问题，跟门的种类无关）。</p>
 *
 * <p>另外 {@code nodeEvaluator} 是<b>每次重算路径时重新 new 的</b>（{@code createPathFinder}
 * 每次调用都重建），所以「构造完 nav 再 setCanOpenDoors(true)」会在第一次寻路时被覆盖掉，
 * 必须在 {@code createPathFinder} 里设。</p>
 *
 * <p><b>坑 2：站在布娃娃（Sable 子世界碰撞）上时起点落在空气里。</b>
 * 原版 {@code WalkNodeEvaluator#getStart} 只认主世界方块：AI 站在尸体碰撞上时，脚下的主世界
 * 方块是空气，算出的起点节点是 {@code OPEN}（或下方超过 {@code getMaxFallDistance()} 时是
 * {@code BLOCKED}），邻居扩展的「向下找地面」又被最大下落距离卡死 → 整条路径搜不出来，
 * AI 站在尸体上就彻底不会动了。这里在 {@code getStart} 里加回退：起点不是可站立节点时，
 * 沿主世界列向下（不设下落距离上限，最多 {@link #MAX_DROP_SCAN} 格）找第一个可站立节点当起点。</p>
 */
public class BotPathNavigation extends GroundPathNavigation {

    public BotPathNavigation(Mob mob, Level level) {
        super(mob, level);
    }

    @Override
    protected PathFinder createPathFinder(int maxVisitedNodes) {
        this.nodeEvaluator = new BotNodeEvaluator();
        this.nodeEvaluator.setCanPassDoors(true);
        // ★ 就是这一行：让「关着的门」在寻路里变成 WALKABLE_DOOR（malus 0，可通行）。
        this.nodeEvaluator.setCanOpenDoors(true);
        return new PathFinder(this.nodeEvaluator, maxVisitedNodes);
    }

    private static final class BotNodeEvaluator extends WalkNodeEvaluator {

        /** 站在非主世界方块上时，最多向下多少格找地面。 */
        private static final int MAX_DROP_SCAN = 16;

        @Override
        public Node getStart() {
            Node start = super.getStart();
            if (start != null && start.type != PathType.OPEN && start.type != PathType.BLOCKED) {
                return start;
            }
            // 回退：起点不可站立（站在尸体/子世界方块上）→ 沿主世界这一列向下找真正的地面
            BlockPos origin = this.mob.blockPosition();
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            int minY = Math.max(this.mob.level().getMinBuildHeight() + 1, origin.getY() - MAX_DROP_SCAN);
            for (int y = origin.getY(); y >= minY; y--) {
                pos.set(origin.getX(), y, origin.getZ());
                if (!this.canStartAt(pos)) {
                    continue;
                }
                Node node = this.getStartNode(new BlockPos(origin.getX(), y, origin.getZ()));
                if (node.type != PathType.OPEN && node.type != PathType.BLOCKED
                        && this.mob.getPathfindingMalus(node.type) >= 0.0F) {
                    return node;
                }
            }
            return start;
        }
    }
}
