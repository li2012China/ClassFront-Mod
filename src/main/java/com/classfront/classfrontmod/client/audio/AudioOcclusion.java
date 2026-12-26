package com.classfront.classfrontmod.client.audio;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;

/**
 * 声学遮挡采样：从听者耳朵到音源扫一条射线，数一路上穿过了多厚的实心方块。
 *
 * <p>刻意不用 {@code Level#clip}：原版射线只返回第一个命中点，而声学需要的是
 * **累积厚度**（一面墙和两面墙听起来必须不一样）。这里按固定步长走过去逐点采样
 * {@code BlockState#canOcclude()}，把"透过的固体厚度"累加起来。</p>
 *
 * <p>开销控制：步长 0.4 格、最多 120 步（48 格），一次性 music / 一下音效 ~48 次
 * blockState 查询，且每个音源每 4 tick 才重算一次。</p>
 */
public final class AudioOcclusion {
    /** 采样步长（格）。越小越准越贵。 */
    private static final double STEP = 0.4D;
    /** 最多采样多少步 = 最多关心多远的音。 */
    private static final int MAX_STEPS = 120;
    /** 累计穿过这么多格实心方块就算"全遮挡"。 */
    private static final double FULL_BLOCKS = 4.0D;
    /** 算封闭程度时射线能看多远（格）。 */
    private static final double OPENNESS_REACH = 12.0D;

    private AudioOcclusion() {
    }

    /**
     * 计算遮挡度。
     *
     * @param getter   一般就是 {@code ClientLevel}
     * @param listener 听者（相机）位置
     * @param source   音源位置
     * @return 0（完全通视）～ 1（完全遮挡）
     */
    public static float occlusion(net.minecraft.world.level.BlockGetter getter, Vec3 listener, Vec3 source) {
        double dx = source.x - listener.x;
        double dy = source.y - listener.y;
        double dz = source.z - listener.z;
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (distance < 0.5D) {
            return 0.0F;
        }
        int steps = (int) Math.min(Math.ceil((distance - 0.25D) / STEP), MAX_STEPS);
        if (steps <= 0) {
            return 0.0F;
        }
        double thickness = 0.0D;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 1; i <= steps; i++) {
            double travelled = i * STEP;
            if (travelled >= distance - 0.25D) {
                break;
            }
            double s = travelled / distance;
            pos.set(
                listener.x + dx * s,
                listener.y + dy * s,
                listener.z + dz * s
            );
            BlockState state = getter.getBlockState(pos);
            if (state.isAir()) {
                continue;
            }
            if (state.canOcclude()) {
                thickness += STEP;
            } else {
                // 玻璃、栅栏、烟囱这类不严实的方块只算一半 —— 它们挡得住光但挡不完全声
                thickness += STEP * 0.45D;
            }
        }
        return (float) Math.min(1.0D, thickness / FULL_BLOCKS);
    }

    /**
     * 听者所在位置的"封闭程度"，用来选混响预设。
     *
     * <p>向 8 个水平/垂直方向打短射线，取"到第一个遮挡物的平均距离"：野外一路打穿 → 开阔；
     * 小房间几步就撞墙 → 封闭。</p>
     *
     * @return 0（空旷）～ 1（封闭）
     */
    public static float enclosure(net.minecraft.world.level.BlockGetter getter, Vec3 listener) {
        double total = 0.0D;
        int samples = 0;
        for (int i = 0; i < OPENNESS_RAYS.length; i++) {
            Ray ray = OPENNESS_RAYS[i];
            double reach = reach(getter, listener, ray);
            total += reach;
            samples++;
        }
        double average = samples == 0 ? OPENNESS_REACH : total / samples;
        float openness = (float) (average / OPENNESS_REACH);
        return Math.min(1.0F, Math.max(0.0F, 1.0F - openness));
    }

    /** 单个方向能看多远（撞到遮挡物为止）。 */
    private static double reach(net.minecraft.world.level.BlockGetter getter, Vec3 origin, Ray ray) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int steps = (int) Math.ceil(OPENNESS_REACH / STEP);
        for (int i = 1; i <= steps; i++) {
            double travelled = i * STEP;
            pos.set(
                origin.x + ray.x * travelled,
                origin.y + ray.y * travelled,
                origin.z + ray.z * travelled
            );
            BlockState state = getter.getBlockState(pos);
            if (!state.isAir() && state.canOcclude()) {
                return travelled;
            }
        }
        return OPENNESS_REACH;
    }

    /** 听者是否泡在水里 —— 水下声音要整体压混。 */
    public static boolean submerged(net.minecraft.world.level.BlockGetter getter, Vec3 listener) {
        FluidState fluid = getter.getFluidState(BlockPos.containing(listener));
        return !fluid.isEmpty();
    }

    private record Ray(double x, double y, double z) {
    }

    /** 八个采样方向（单位向量）。 */
    private static final Ray[] OPENNESS_RAYS = {
        new Ray(1.0D, 0.0D, 0.0D),
        new Ray(-1.0D, 0.0D, 0.0D),
        new Ray(0.0D, 0.0D, 1.0D),
        new Ray(0.0D, 0.0D, -1.0D),
        new Ray(0.0D, 1.0D, 0.0D),
        new Ray(0.0D, -1.0D, 0.0D),
        new Ray(0.7D, 0.3D, 0.7D),
        new Ray(-0.7D, -0.3D, -0.7D)
    };
}
