package com.classfront.classfrontmod.client.corpse.physics;

import com.boehmod.blockfront.client.corpse.physics.RustCorpsePhysics;
import java.util.function.Function;
import javax.annotation.Nullable;
import net.minecraft.Util;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.NotNull;
import org.joml.Vector3d;

/**
 * {@code BlockState → 合成碰撞体} 的缓存烘焙器。
 *
 * <p>世界里方块的种类远少于方块实例，所以用 {@link Util#memoize} 按 BlockState 缓存，
 * 每个态只向 Rust 上传一次。空气和没有碰撞形状的方块返回 null（区块数组里写 0）。</p>
 *
 * <p>每个世界一份（进世界时 {@code new}，退世界时丢弃），因为它持有 {@code Level}
 * 用来取碰撞形状，而 {@code VoxelShape} 可能依赖上下文。</p>
 */
public class BlockPhysicsDataBakery {
    @NotNull
    private static final Logger LOGGER = LogManager.getLogger("BlockPhysicsDataBakery");
    @NotNull
    private final ClientLevel level;
    @Nullable
    private final Function<BlockState, BlockCollider> cache = Util.memoize(this::bake);

    public BlockPhysicsDataBakery(@NotNull ClientLevel level) {
        this.level = level;
    }

    @NotNull
    public Level level() {
        return this.level;
    }

    @Nullable
    private BlockCollider bake(@NotNull BlockState state) {
        VoxelShape shape = state.getCollisionShape(this.level, BlockPos.ZERO);
        if (shape.isEmpty()) {
            return null;
        }
        BlockCollider collider = RustCorpsePhysics.uploadBlockCollider();
        shape.forAllBoxes((minX, minY, minZ, maxX, maxY, maxZ) ->
                collider.addBox(new Vector3d(minX, minY, minZ), new Vector3d(maxX, maxY, maxZ)));
        return collider;
    }

    /** 查表；返回 null 表示该方块对物理不可见。异常一律吞掉，绝不能因为一个方块炸掉整个系统。 */
    @Nullable
    public BlockCollider get(@Nullable BlockState state) {
        if (state != null && this.cache != null) {
            try {
                return this.cache.apply(state);
            } catch (Exception e) {
                LOGGER.error("[ClassFront] Exception building physics data for block", e);
                return null;
            }
        }
        return null;
    }
}
