package com.classfront.classfrontmod.client.corpse;

import com.classfront.classfrontmod.client.corpse.physics.Transform;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.PartPose;
import org.jetbrains.annotations.NotNull;
import org.joml.Matrix4f;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * 在「死亡瞬间的原版渲染变换链」之中把一个个 {@code ModelPart} 转成刚体部位。
 *
 * <p>调用方先把 PoseStack 摆到和 {@code LivingEntityRenderer#render} 完全一致的状态
 * （包含 {@code scale(-1,-1,1)}、玩家 0.9375、{@code translate(0,-1.501,0)}、{@code scale(1/16)}），
 * 然后每个部位 push → translate(PartPose) → rotateZYX → 从矩阵里提取世界坐标与朝向。
 * 少乘任何一个因子，出生位置和原版模型都对不上。</p>
 */
public class CorpseFactory {
    @NotNull
    private final PoseStack poseStack;
    private final float modelScale;

    public CorpseFactory(@NotNull PoseStack poseStack, float modelScale) {
        this.poseStack = poseStack;
        this.modelScale = modelScale;
    }

    public float modelScale() {
        return this.modelScale;
    }

    @NotNull
    public PoseStack poseStack() {
        return this.poseStack;
    }

    /**
     * 建一个部位。必须在原版模型遍历 {@code setupAnim} 之后调用，这样 forSelection 的
     * {@link PartPose} 才是死亡姿势下的真实位置。
     */
    @NotNull
    public CorpsePart part(@NotNull CorpsePartType type, @NotNull PartPose pose, double colliderScale,
                           @NotNull ModelPiece... pieces) {
        this.poseStack.pushPose();
        this.poseStack.translate(pose.x, pose.y, pose.z);
        this.poseStack.mulPose(new Quaternionf().rotateZYX(pose.zRot, pose.yRot, pose.xRot));
        Matrix4f matrix = this.poseStack.last().pose();
        Vector3f translation = matrix.getTranslation(new Vector3f());
        Quaternionf rotation = new Quaternionf().setFromUnnormalized(matrix);
        this.poseStack.popPose();

        Transform initial = new Transform(
                new Vector3d(translation),
                new Quaterniond(rotation),
                new Vector3d(),
                new Vector3d(1.0, 1.0, 1.0));
        return new CorpsePart(type, initial, pieces, this.modelScale, colliderScale);
    }
}
