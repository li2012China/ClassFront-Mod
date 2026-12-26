package com.classfront.classfrontmod.entity.bot;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

/**
 * Bot 专用地面导航：与原版 {@link GroundPathNavigation} 唯一的区别是<b>把门算进寻路</b>。
 *
 * <p>原版有个坑：{@code GroundPathNavigation#createPathFinder} 只写了
 * {@code nodeEvaluator.setCanPassDoors(true)}，<b>没有</b> {@code setCanOpenDoors(true)}；
 * 而 {@code NodeEvaluator#canOpenDoors} 字段默认 false。于是
 * {@code WalkNodeEvaluator} 里那段</p>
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
 */
public class BotPathNavigation extends GroundPathNavigation {

    public BotPathNavigation(Mob mob, Level level) {
        super(mob, level);
    }

    @Override
    protected PathFinder createPathFinder(int maxVisitedNodes) {
        this.nodeEvaluator = new WalkNodeEvaluator();
        this.nodeEvaluator.setCanPassDoors(true);
        // ★ 就是这一行：让「关着的门」在寻路里变成 WALKABLE_DOOR（malus 0，可通行）。
        this.nodeEvaluator.setCanOpenDoors(true);
        return new PathFinder(this.nodeEvaluator, maxVisitedNodes);
    }
}
