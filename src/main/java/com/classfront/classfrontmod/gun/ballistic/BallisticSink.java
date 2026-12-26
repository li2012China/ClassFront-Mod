package com.classfront.classfrontmod.gun.ballistic;

import net.minecraft.world.phys.Vec3;

/**
 * 弹道模拟的副作用注入点。客户端实现粒子/特效；服务端实现伤害/贴花。
 * 两端运行同一个 {@link BallisticPath}，只通过不同 sink 产生不同副作用。
 */
public interface BallisticSink {
    default void onSegment(Vec3 from, Vec3 to) {
    }

    default void onEntityHit(EntityHit hit) {
    }

    default void onBlockImpact(BlockImpact impact) {
    }
}
