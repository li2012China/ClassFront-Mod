package com.classfront.classfrontmod.match;

import net.minecraft.world.phys.Vec3;

/**
 * 过场运镜的一个相机路径点：相机位置（眼睛世界坐标）+ 朝向（yaw / pitch）。
 *
 * <p>每<b>两个</b>路径点组成一段运镜（从前一个飞到后一个）；路径点按添加顺序两两配对，
 * 多段运镜在上一段播完后立刻硬切到下一段。</p>
 */
public record CinematicWaypoint(double x, double y, double z, float yaw, float pitch) {

    public Vec3 pos() {
        return new Vec3(x, y, z);
    }
}
