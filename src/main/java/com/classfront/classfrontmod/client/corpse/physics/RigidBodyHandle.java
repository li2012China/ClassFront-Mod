package com.classfront.classfrontmod.client.corpse.physics;

import com.boehmod.blockfront.client.corpse.physics.RustCorpsePhysics;
import org.jetbrains.annotations.NotNull;
import org.joml.Quaterniondc;
import org.joml.Vector3dc;

/**
 * 一个 Rust 侧刚体的轻量句柄，只带一个 int id。
 *
 * <p>{@code getPoseInto} 是零分配快速路径（写调用方缓冲），但老版本库可能没导出它 ——
 * 一旦解析失败就永久降级到 {@code getPose}（每次返回一个新数组），并只警告一次。
 * 因为布娃娃每帧要对几十个部位取位姿，这条路径对 GC 压力影响很大。</p>
 */
public record RigidBodyHandle(int id) {
    private static final ThreadLocal<double[]> SCRATCH = ThreadLocal.withInitial(() -> new double[7]);
    private static volatile boolean usePoseInto = true;

    /** 从 Rust 侧释放这个刚体。必须调，否则 native 层泄漏。 */
    public void dispose() {
        RustCorpsePhysics.removeObject(this.id);
    }

    /** 把物理世界的当前位姿读进 {@code out}，返回 out。 */
    @NotNull
    public Transform readInto(@NotNull Transform out) {
        if (usePoseInto) {
            try {
                double[] buf = SCRATCH.get();
                RustCorpsePhysics.getPoseInto(this.id, buf);
                out.position().set(buf[0], buf[1], buf[2]);
                out.rotation().set(buf[3], buf[4], buf[5], buf[6]);
                return out;
            } catch (UnsatisfiedLinkError e) {
                usePoseInto = false;
                ClassFrontCorpseLog.warn(
                        "[ClassFront] Native getPoseInto unavailable; falling back to allocating getPose.", e);
            }
        }
        double[] pose = RustCorpsePhysics.getPose(this.id);
        out.position().set(pose[0], pose[1], pose[2]);
        out.rotation().set(pose[3], pose[4], pose[5], pose[6]);
        return out;
    }

    public void addVelocities(@NotNull Vector3dc linear, @NotNull Vector3dc angular) {
        RustCorpsePhysics.addLinearAngularVelocities(
                this.id, linear.x(), linear.y(), linear.z(), angular.x(), angular.y(), angular.z());
    }

    /** 整体缩放速度（水阻尼用）。 */
    public void multiplyVelocities(double factor) {
        RustCorpsePhysics.multiplyVelocities(this.id, factor);
    }

    /** 用布娃娃关节把 this 刚体和另一个绑起来。 */
    public void addConstraint(
            @NotNull RigidBodyHandle other,
            @NotNull Vector3dc pivotA,
            @NotNull Vector3dc pivotB,
            @NotNull Quaterniondc frameA,
            @NotNull Quaterniondc frameB,
            @NotNull Vector3dc limits,
            double maxAngle) {
        RustCorpsePhysics.addRagdollConstraint(
                this.id, other.id,
                pivotA.x(), pivotA.y(), pivotA.z(), frameA.x(), frameA.y(), frameA.z(), frameA.w(),
                pivotB.x(), pivotB.y(), pivotB.z(), frameB.x(), frameB.y(), frameB.z(), frameB.w(),
                limits.x(), limits.y(), limits.z(), maxAngle);
    }
}
