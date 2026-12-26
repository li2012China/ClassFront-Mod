package com.classfront.classfrontmod.gun.verify;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.function.Function;

/**
 * 服务端延迟补偿（lag compensation）：把目标的命中盒退回到"客户端开枪那一刻"。
 *
 * <p>客户端看到的实体位置比服务端晚一个 RTT。设
 * <ul>
 *   <li>{@code C} = 客户端开枪时的 gameTime（随射击包上报），</li>
 *   <li>{@code R} = 服务端处理该包时的 gameTime，</li>
 * </ul>
 * 则 {@code age = R - C} 正好是客户端当时"落后服务端"的 tick 数
 * （客户端 gameTime 由 {@code ClientboundSetTimePacket} 每 20 tick 校准一次，
 * 所以 C 就是客户端当时正在显示的那个服务端 tick）。把目标按自身速度往回推
 * {@code age} tick，就近似还原了客户端屏幕上看到的位置。
 *
 * <p>用 {@code getDeltaMovement()}（服务端权威速度，每一 tick 同步给客户端）
 * 做匀速外推，误差只来自加速度，对走位/平移的目标足够准。
 */
public final class LagCompensation {
    /** 最多回退多少 tick（再大就是明显异常的网络或伪造包，不再补偿）。 */
    public static final int MAX_REWIND_TICKS = 12;
    /** 单次回退的位移上限（格）：高速实体（被击飞、坠落）不能被退到天边。 */
    private static final double MAX_REWIND_DISTANCE = 2.0D;

    private LagCompensation() {
    }

    /**
     * 构造一个"命中盒提供者"。
     *
     * @param ageTicks 该发包落后服务端多少 tick（{@code serverTick - clientTick}）
     * @param inflate  命中盒额外膨胀（格），补偿匀速外推的误差
     * @return 回退后的命中盒；ageTicks ≤ 0 时返回 null（单机 / AI，直接用当前盒）
     */
    @Nullable
    public static Function<Entity, AABB> rewinder(int ageTicks, double inflate) {
        if (ageTicks <= 0) {
            return null;
        }
        int age = Math.min(ageTicks, MAX_REWIND_TICKS);
        double pad = inflate + 0.02D * age;
        return entity -> {
            Vec3 motion = entity.getDeltaMovement();
            double speed = motion.length();
            double scale = age;
            if (speed * scale > MAX_REWIND_DISTANCE) {
                scale = speed > 1e-6 ? MAX_REWIND_DISTANCE / speed : 0.0D;
            }
            AABB box = entity.getBoundingBox();
            if (scale <= 0.0D) {
                return box.inflate(pad);
            }
            return box.move(-motion.x * scale, -motion.y * scale, -motion.z * scale).inflate(pad);
        };
    }
}
