package com.classfront.classfrontmod.client.corpse.physics;

import org.joml.Quaterniond;
import org.joml.Vector3d;

/**
 * 一个可变的刚体位姿（位置 + 旋转 + 枢轴 + 缩放）。
 *
 * <p>{@code pivot} 不是物理概念，它是渲染用的「局部中心偏移」：模型有很多方块，
 * 整个部位的旋转中心在 {@code -pivot} 处。渲染时 {@code translate(-pivot)} 把
 * 旋转中心挪到原点再施加旋转；{@code position} 里已经预先叠加了
 * {@code rotation.transform(pivot)}，所以两者配套使用才不会飘。</p>
 *
 * <p>布娃娃每 tick 会把「物理读回的当前位姿」存进 {@code current}，
 * 同时把上一 tick 的位姿留在 {@code previous}，渲染时按 partialTick 做一次插值 —— 这样
 * 20Hz 的物理步进也能画出丝滑的 60fps 动画。</p>
 */
public class Transform {
    private final Vector3d position = new Vector3d();
    private final Quaterniond rotation = new Quaterniond();
    private final Vector3d pivot = new Vector3d();
    private final Vector3d scale = new Vector3d(1.0, 1.0, 1.0);

    public Transform() {
    }

    public Transform(Transform other) {
        set(other);
    }

    public Transform(Vector3d position, Quaterniond rotation, Vector3d pivot, Vector3d scale) {
        this.position.set(position);
        this.rotation.set(rotation);
        this.pivot.set(pivot);
        this.scale.set(scale);
    }

    public Vector3d position() {
        return this.position;
    }

    public Quaterniond rotation() {
        return this.rotation;
    }

    public Vector3d pivot() {
        return this.pivot;
    }

    public Vector3d scale() {
        return this.scale;
    }

    /** 复制另一个位姿到 this（返回 this 以便链式调用）。 */
    public Transform set(Transform other) {
        this.position.set(other.position);
        this.rotation.set(other.rotation);
        this.pivot.set(other.pivot);
        this.scale.set(other.scale);
        return this;
    }

    /** this 朝 target 插值 t，写回 this。位置线性插值、旋转球面插值。 */
    public Transform lerp(Transform target, float t) {
        this.position.lerp(target.position, t);
        this.rotation.slerp(target.rotation, t);
        this.pivot.lerp(target.pivot, t);
        this.scale.lerp(target.scale, t);
        return this;
    }

    /** 转成 JNI 需要的 {@code [x,y,z,qx,qy,qz,qw]}。 */
    public void writeTo(double[] out) {
        out[0] = this.position.x;
        out[1] = this.position.y;
        out[2] = this.position.z;
        out[3] = this.rotation.x;
        out[4] = this.rotation.y;
        out[5] = this.rotation.z;
        out[6] = this.rotation.w;
    }

    public double[] toArray() {
        double[] out = new double[7];
        writeTo(out);
        return out;
    }
}
