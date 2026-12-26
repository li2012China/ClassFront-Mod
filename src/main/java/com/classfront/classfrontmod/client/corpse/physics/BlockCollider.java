package com.classfront.classfrontmod.client.corpse.physics;

import com.boehmod.blockfront.client.corpse.physics.RustCorpsePhysics;
import org.joml.Vector3d;

/**
 * 一个方块形状对应的、已上传到 Rust 侧的合成碰撞体。
 *
 * <p>一个 {@code BlockState} 可能有多个 {@code VoxelShape} 盒子（楼梯、栅栏……），
 * 这些都挂到同一个 native id 下面，形成一个 compound collider。</p>
 */
public class BlockCollider {
    private final int id;

    public BlockCollider(int id) {
        this.id = id;
    }

    /** 往这个碰撞体里加一个 AABB（方块局部坐标，0..1）。 */
    public void addBox(Vector3d min, Vector3d max) {
        RustCorpsePhysics.addBox(this.id, new double[]{min.x, min.y, min.z, max.x, max.y, max.z});
    }

    /** native 侧 id；写入区块数组时要用 {@code id + 1}（0 表示空气）。 */
    public int id() {
        return this.id;
    }
}
