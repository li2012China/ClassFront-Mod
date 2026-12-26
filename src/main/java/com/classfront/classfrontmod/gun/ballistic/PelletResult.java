package com.classfront.classfrontmod.gun.ballistic;

import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * 单颗弹丸一次完整模拟的结果（客户端本地表现 / 服务端重放校验共用）。
 *
 * <p>{@code path} 是弹道折线（世界坐标顶点，按飞行顺序），用于客户端画曳光。
 * 由于本模组的弹道无重力、方向恒定，折线实际上是一条直线（origin → 终点），
 * 但保留为折线以支持未来加入弹道下坠 / 跳弹等情况。
 */
public record PelletResult(List<EntityHit> entityHits, List<BlockImpact> blockImpacts,
                           Vec3 finalDirection, double traveled, List<Vec3> path) {
    /** 退化构造：不携带折线（仅用于不需要画曳光的场景）。 */
    public static PelletResult withoutPath(List<EntityHit> entityHits, List<BlockImpact> blockImpacts,
                                           Vec3 finalDirection, double traveled) {
        return new PelletResult(entityHits, blockImpacts, finalDirection, traveled, List.of());
    }
}
