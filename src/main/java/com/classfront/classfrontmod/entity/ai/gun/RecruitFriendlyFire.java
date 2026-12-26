package com.classfront.classfrontmod.entity.ai.gun;

import com.classfront.classfrontmod.entity.RecruitEntity;
import com.classfront.classfrontmod.gun.GunBallistics;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * 开火前的误伤检查（移植 Steve's Army 的 {@code FriendlyFireChecker} 思路）。
 *
 * <p>做法：取「枪口 → 目标」这条线段，把散布锥近似成一个随距离张开的膨胀盒，
 * 若任何友军（其它新兵）落在锥内且比目标更近，就判定这一枪会被挡住 → 不开火。
 * 比目标更远的友军直接跳过（子弹已经飞过目标了）。
 */
public final class RecruitFriendlyFire {
    private static final double SEARCH_RADIUS = 25.0D;
    private static final double EXTRA_CONE_DEG = 2.0D;
    /** 目标之外多远的友军也算挡枪（防止贴着目标站）。 */
    private static final double BEYOND_TARGET = 2.0D;

    private RecruitFriendlyFire() {
    }

    /**
     * @param shooter  开火者
     * @param target   瞄准的目标
     * @param spreadDeg 当前散布半角（度）
     * @return true 表示会打到友军，不该开火
     */
    public static boolean blocked(RecruitEntity shooter, LivingEntity target, double spreadDeg) {
        Vec3 eye = shooter.getEyePosition();
        // 瞄的是躯干（眼睛稍下），和开火方向一致
        double aimY = target.getY() + target.getEyeHeight() * 0.6D;
        Vec3 aim = new Vec3(target.getX() - eye.x, aimY - eye.y, target.getZ() - eye.z);
        if (aim.lengthSqr() < 1.0E-6D) {
            return false;
        }
        double distToTarget = aim.length();
        Vec3 end = eye.add(aim);

        double coneDeg = spreadDeg + EXTRA_CONE_DEG;
        double tan = Math.tan(Math.toRadians(coneDeg));

        List<Entity> nearby = shooter.level().getEntities(shooter,
                shooter.getBoundingBox().inflate(SEARCH_RADIUS, SEARCH_RADIUS / 2.0D, SEARCH_RADIUS),
                e -> e.isAlive() && e instanceof LivingEntity && e != target && isAlly(shooter, e));
        for (Entity ally : nearby) {
            double d = ally.position().distanceTo(eye);
            if (d > distToTarget + BEYOND_TARGET) {
                continue;
            }
            // 锥半径：越远越宽，加 0.35 的体格余量
            double r = 0.35D + d * tan;
            AABB box = ally.getBoundingBox().inflate(r);
            if (!Double.isNaN(GunBallistics.rayHitDistance(box, eye, end))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isAlly(RecruitEntity shooter, Entity e) {
        return e instanceof RecruitEntity;
    }

    /** 未使用：保留给将来「友军正在冲锋」的判定。 */
    static double coneRadiusAt(double distance, double spreadDeg) {
        return 0.35D + distance * Math.tan(Math.toRadians(spreadDeg + EXTRA_CONE_DEG));
    }
}
