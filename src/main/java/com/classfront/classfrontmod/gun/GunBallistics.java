package com.classfront.classfrontmod.gun;

import com.classfront.classfrontmod.gun.ballistic.PelletResult;
import com.classfront.classfrontmod.gun.config.GunConfigs;
import com.classfront.classfrontmod.gun.config.PelletPattern;
import com.classfront.classfrontmod.gun.item.GunItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * 弹道几何工具：视线向量、散布旋转、逐弹丸方向采样。
 * 客户端与服务端复用同一组函数，保证两端弹丸方向逐段一致。
 */
public final class GunBallistics {
    private GunBallistics() {
    }

    /** 由视角角（xRot 俯仰, yRot 偏航）构造单位视线向量。两端使用同一公式。 */
    public static Vec3 viewVector(float xRot, float yRot) {
        double yr = Math.toRadians(yRot);
        double xr = Math.toRadians(xRot);
        double x = -Math.sin(yr) * Math.cos(xr);
        double y = -Math.sin(xr);
        double z = Math.cos(yr) * Math.cos(xr);
        return new Vec3(x, y, z).normalize();
    }

    /** 围绕视线施加 (yawDeg, pitchDeg) 微小偏移（绕右轴 / 上轴）。 */
    public static Vec3 applySpread(Vec3 dir, double yawDeg, double pitchDeg) {
        Vec3 up = new Vec3(0, 1, 0);
        Vec3 right = dir.cross(up);
        if (right.lengthSqr() < 1e-8) {
            right = new Vec3(1, 0, 0);
        } else {
            right = right.normalize();
        }
        Vec3 realUp = right.cross(dir).normalize();
        double y = Math.tan(Math.toRadians(yawDeg));
        double p = Math.tan(Math.toRadians(pitchDeg));
        return dir.add(right.scale(y)).add(realUp.scale(p)).normalize();
    }

    /**
     * 计算一次射击的所有弹丸方向。spreadScale 已经包含了姿态倍率 × 武器基础散布（角度）。
     * @param xRot 玩家俯仰角（来自包或服务端实体）
     * @param yRot 玩家偏航角
     * @param gun  枪械（提供弹丸数 / 点阵 id）
     * @param seed 该 tick 的基础种子（ShotSeeds.of(uuid, tick)）
     * @param spreadScale 客户端使用的散布尺度（角度，已含姿态倍率）
     */
    public static List<Vec3> pelletDirections(float xRot, float yRot, GunItem gun, long seed, float spreadScale) {
        List<Vec3> out = new ArrayList<>();
        Vec3 base = viewVector(xRot, yRot);
        if (gun.getPelletCount() <= 1) {
            // 单弹丸：均匀散布（确定性，由种子驱动）
            RandomSource r = RandomSource.create(seed);
            double yaw = (r.nextDouble() * 2 - 1) * spreadScale;
            double pitch = (r.nextDouble() * 2 - 1) * spreadScale;
            out.add(applySpread(base, yaw, pitch));
            return out;
        }
        PelletPattern pattern = GunConfigs.PATTERN.get(gun.getPatternId());
        if (pattern == null) {
            out.add(base);
            return out;
        }
        for (int i = 0; i < gun.getPelletCount(); i++) {
            double[] pt = pattern.sample(i, seed + i);
            out.add(applySpread(base, pt[0] * spreadScale, pt[1] * spreadScale));
        }
        return out;
    }

    /** 实体部件盒（头盒 + 躯干盒）的射线求交，返回最近命中距离（无命中返回 NaN）。 */
    public static double rayHitDistance(AABB box, Vec3 from, Vec3 to) {
        if (box.contains(from)) {
            return 0.0;
        }
        return box.clip(from, to).map(hit -> from.distanceTo(hit)).orElse(Double.NaN);
    }

    public static Direction faceOf(AABB box, Vec3 from, Vec3 to) {
        return box.clip(from, to).map(hit -> directionOf(box, hit)).orElse(Direction.UP);
    }

    /** 由进入盒子的交点判定命中面（盒子边界上离交点最近的轴 = 入射面）。 */
    private static Direction directionOf(AABB box, Vec3 hit) {
        double eps = 1e-4;
        if (Math.abs(hit.x - box.minX) < eps) return Direction.WEST;
        if (Math.abs(hit.x - box.maxX) < eps) return Direction.EAST;
        if (Math.abs(hit.y - box.minY) < eps) return Direction.DOWN;
        if (Math.abs(hit.y - box.maxY) < eps) return Direction.UP;
        if (Math.abs(hit.z - box.minZ) < eps) return Direction.NORTH;
        if (Math.abs(hit.z - box.maxZ) < eps) return Direction.SOUTH;
        return Direction.UP;
    }

    /** 调试：把一段弹丸的命中结果打印出来（创造模式可视化用）。 */
    public static String describe(PelletResult r) {
        return "traveled=" + String.format("%.2f", r.traveled())
                + " entityHits=" + r.entityHits().size()
                + " blockImpacts=" + r.blockImpacts().size();
    }
}
