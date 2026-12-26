package com.classfront.classfrontmod.client.corpse;

import org.jetbrains.annotations.NotNull;
import org.joml.Quaterniondc;
import org.joml.Vector3dc;

/**
 * 一条关节：把本部位用二端枢轴挂在 {@code other} 上。
 *
 * <p>{@code pivotA} 是本部位局部坐标系里的连接点（通常就是 ModelPart 的旋转原点），
 * {@code pivotB} 是同一个点在对方部位局部坐标系里的位置。物理引擎据此把两个刚体
 * 的这两个点绑在一起，配合 {@code limits} 形成锥形限位 —— 这就是胳膊不能 360° 乱转的原因。</p>
 */
public record CorpseJoint(
        @NotNull CorpsePart other,
        @NotNull Quaterniondc frameA,
        @NotNull Quaterniondc frameB,
        @NotNull Vector3dc pivotA,
        @NotNull Vector3dc pivotB,
        @NotNull Vector3dc limits) {
}
