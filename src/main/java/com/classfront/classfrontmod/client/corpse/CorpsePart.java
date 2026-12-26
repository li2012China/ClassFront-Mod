package com.classfront.classfrontmod.client.corpse;

import com.classfront.classfrontmod.entity.CorpseCameraEntity;
import com.classfront.classfrontmod.client.match.DeathCamController;
import com.classfront.classfrontmod.client.corpse.physics.RigidBodyHandle;
import com.classfront.classfrontmod.client.corpse.physics.Transform;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart.Cube;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos.MutableBlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * 布娃娃身上的一个刚体部位（头、躯干、一条胳膊……）。
 *
 * <p>构造时它只拿着「死亡瞬间的位姿」和一组几何 graphene，还没有物理身份；
 * {@link CorpseManager} 稍后才会真正把它注册进 Rust 世界并连上关节。</p>
 *
 * <p><strong>为什么 {@code pivot} 是「负的中心」而不是中心本身：</strong>
 * Minecraft 的 {@code ModelPart} 绕自己的原点（颈部、肩、髋这些真正的关节位置）旋转，
 * 而它的方块列表是相对那个原点写的。物理刚体却习惯绕<b>几何中心</b>旋转 —— 两者差一个
 * 「필方块中心」偏移。这里在刚体的 {@code position} 里预先叠加了 rot(center)，
 * 渲染时 reverse 掉 {@code translate(-center)}，于是model遍历的是相对原点的坐标，
 * 转的是刚体的四元数，两者严丝合缝。</p>
 *
 * <p>物理步进固定 20Hz，渲染是 60fps+，所以这里同时维护 {@code previous} 和 {@code current}
 * 两帧位姿，渲染时插值。少这一步尸体会明显地「一卡一卡」。</p>
 */
public class CorpsePart {
    /** 典型关节限位：颈（能转不能侧翻太多）、肩（大范围）、髋（前后只能这样）×（弧度轴限量）。 */
    public static final Vector3dc LIMIT_NECK = new Vector3d(Math.PI / 4, 0.0, Math.PI / 8);
    public static final Vector3dc LIMIT_SHOULDER = new Vector3d(Math.PI / 8, Math.PI / 8, Math.PI * 4.0 / 5.0);
    public static final Vector3dc LIMIT_HIP = new Vector3d(Math.PI / 3, Math.PI / 2, Math.PI / 6);

    /** 取位姿/插值用的线程局部缓冲，避免每帧为几十个部位分配向量。 */
    private static final ThreadLocal<Transform> SCRATCH_TRANSFORM = ThreadLocal.withInitial(Transform::new);
    private static final ThreadLocal<Quaternionf> SCRATCH_QUAT = ThreadLocal.withInitial(Quaternionf::new);
    private static final ThreadLocal<Matrix4f> SCRATCH_POSE = ThreadLocal.withInitial(Matrix4f::new);
    private static final ThreadLocal<Matrix3f> SCRATCH_NORMAL = ThreadLocal.withInitial(Matrix3f::new);
    private static final ThreadLocal<MutableBlockPos> SCRATCH_POS = ThreadLocal.withInitial(MutableBlockPos::new);
    /** 泡水检测用的采样半径（方块）。 */
    private static final double FLUID_SAMPLE = 0.1;

    @NotNull
    private final CorpsePartType type;
    @NotNull
    private final Transform current;
    @NotNull
    private final Transform previous;
    @NotNull
    private final ModelPiece[] pieces;
    private final double modelScale;
    private final double colliderScale;
    @NotNull
    private final Vector3dc halfExtents;
    @NotNull
    private final List<CorpseJoint> joints = new ObjectArrayList<>();
    @Nullable
    private RigidBodyHandle body;
    @Nullable
    private Entity cameraEntity;

    public CorpsePart(@NotNull CorpsePartType type, @NotNull Transform initialPose,
                      @NotNull ModelPiece[] pieces, double modelScale, double colliderScale) {
        this.type = type;
        this.current = new Transform(initialPose);
        this.previous = new Transform(this.current);
        this.pieces = pieces;
        this.modelScale = modelScale;
        this.colliderScale = colliderScale;

        Bounds bounds = new Bounds();
        double unit = ModelPiece.UNIT;
        for (ModelPiece piece : pieces) {
            if (piece.kind() != PieceKind.BASIC) {
                continue;
            }
            unit = piece.scale().x();
            for (Cube cube : piece.cubes()) {
                bounds.expand(cube.minX, cube.minY, cube.minZ);
                bounds.expand(cube.maxX, cube.maxY, cube.maxZ);
            }
        }
        if (bounds.isEmpty()) {
            throw new IllegalArgumentException("Ragdoll part must have at least one basic cube");
        }

        double conversion = unit * modelScale;
        Vector3d center = new Vector3d(bounds.centerX(), bounds.centerY(), bounds.centerZ()).mul(conversion);
        this.current.pivot().set(center);
        this.current.position().add(this.current.rotation().transform(new Vector3d(center)));
        this.halfExtents = new Vector3d(bounds.sizeX(), bounds.sizeY(), bounds.sizeZ()).mul(0.5 * conversion);
    }

    // ------------------------------------------------------------------ 属性

    @NotNull
    public CorpsePartType type() {
        return this.type;
    }

    @NotNull
    public Transform currentPose() {
        return this.current;
    }

    @NotNull
    public Transform previousPose() {
        return this.previous;
    }

    @NotNull
    public Vector3dc halfExtents() {
        return this.halfExtents;
    }

    public double colliderScale() {
        return this.colliderScale;
    }

    @NotNull
    public ModelPiece[] pieces() {
        return this.pieces;
    }

    @NotNull
    public Collection<CorpseJoint> joints() {
        return Collections.unmodifiableList(this.joints);
    }

    @NotNull
    public RigidBodyHandle body() {
        return Objects.requireNonNull(this.body, "Ragdoll part has no physics body");
    }

    public void setBody(@NotNull RigidBodyHandle body) {
        this.body = Objects.requireNonNull(body);
    }

    /** 刚体可能还没注册 / 已释放（稳态校正要在 null 时安静跳过，而不是抛异常打断 tick）。 */
    @Nullable
    public RigidBodyHandle bodyOrNull() {
        return this.body;
    }

    @Nullable
    public Entity cameraEntity() {
        return this.cameraEntity;
    }

    public void setCameraEntity(@Nullable Entity entity) {
        this.cameraEntity = entity;
    }

    // ------------------------------------------------------------------ 装配

    /**
     * 把本部位用关节挂到 {@code other} 上。
     *
     * @param limits 锥形限位（弧度）
     * @param frameA 本端子午参考系
     */
    public void connect(@NotNull CorpsePart other, @NotNull Vector3dc limits, @NotNull Quaterniondc frameA) {
        Transform a = this.current;
        Transform b = other.current;
        // 连接点 = 本部位的模型原点（即 -pivot），换算到世界，再换算到对方局部坐标系
        Vector3d pivotA = new Vector3d(a.pivot()).negate();
        Vector3d joint = new Vector3d();
        a.rotation().transform(pivotA, joint).add(a.position());
        Vector3d relative = new Vector3d(joint).sub(b.position());
        Vector3d pivotB = new Vector3d();
        new Quaterniond(b.rotation()).conjugate().transform(relative, pivotB);
        this.joints.add(new CorpseJoint(other, new Quaterniond(frameA), new Quaterniond(), pivotA, pivotB,
                new Vector3d(limits)));
    }

    // ------------------------------------------------------------------ 步进

    /** 物理步进后：把 current 存为 previous，再读出新的 current。 */
    public void postPhysics(@NotNull ClientLevel level) {
        this.previous.set(this.current);
        this.body().readInto(this.current);
        double fluid = this.sampleFluid(level);
        double volume = this.halfExtents.x() * this.halfExtents.y() * this.halfExtents.z() * 8.0;
        this.body().multiplyVelocities(1.0 - fluid / volume * 0.01);
    }

    /** 采样当前所在位置覆盖的流体体积，用于水阻尼。 */
    private double sampleFluid(@NotNull ClientLevel level) {
        Vector3d pos = this.current.position();
        double minX = pos.x - FLUID_SAMPLE;
        double minY = pos.y - FLUID_SAMPLE;
        double minZ = pos.z - FLUID_SAMPLE;
        double maxX = pos.x + FLUID_SAMPLE;
        double maxY = pos.y + FLUID_SAMPLE;
        double maxZ = pos.z + FLUID_SAMPLE;
        MutableBlockPos mutable = SCRATCH_POS.get();
        int x0 = Mth.floor(minX);
        int y0 = Mth.floor(minY);
        int z0 = Mth.floor(minZ);
        int x1 = Mth.floor(maxX);
        int y1 = Mth.floor(maxY);
        int z1 = Mth.floor(maxZ);
        double total = 0.0;
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    BlockState state = level.getBlockState(mutable.set(x, y, z));
                    if (state.getFluidState().isEmpty()) {
                        continue;
                    }
                    double ox = Math.min(maxX, x + 1.0) - Math.max(minX, x);
                    double oy = Math.min(maxY, y + 1.0) - Math.max(minY, y);
                    double oz = Math.min(maxZ, z + 1.0) - Math.max(minZ, z);
                    if (ox > 0.0 && oy > 0.0 && oz > 0.0) {
                        total += ox * oy * oz;
                    }
                }
            }
        }
        return total;
    }

    // ------------------------------------------------------------------ 渲染

    /** 插值出渲染时刻的位姿（返回线程局部缓冲，切勿保存引用跨部位复用）。 */
    @NotNull
    public Transform interpolated(float partialTick) {
        return SCRATCH_TRANSFORM.get().set(this.previous).lerp(this.current, partialTick);
    }

    /** 把插值后的变换压进 PoseStack（之后 poem cube 坐标可直接使用）。 */
    public void applyTransform(@NotNull PoseStack poseStack, float partialTick) {
        Transform t = this.interpolated(partialTick);
        poseStack.translate(t.position().x, t.position().y, t.position().z);
        poseStack.mulPose(SCRATCH_QUAT.get().set(t.rotation()));
        poseStack.scale((float) (this.modelScale * t.scale().x),
                (float) (this.modelScale * t.scale().y),
                (float) (this.modelScale * t.scale().z));
        poseStack.translate(-t.pivot().x, -t.pivot().y, -t.pivot().z);
    }

    /** 只画属于指定纹理的那些 piece。分批由 {@link Ragdoll} 组织。 */
    public void render(@NotNull PoseStack poseStack, @NotNull VertexConsumer buffer, float partialTick,
                       int packedLight, int packedOverlay, int color, @NotNull ResourceLocation texture) {
        boolean relevant = false;
        for (ModelPiece piece : this.pieces) {
            if (piece.texture().equals(texture)) {
                relevant = true;
                break;
            }
        }
        if (!relevant) {
            return;
        }
        poseStack.pushPose();
        this.applyTransform(poseStack, partialTick);
        PoseStack.Pose pose = poseStack.last();
        Matrix4f basePose = SCRATCH_POSE.get().set(pose.pose());
        Matrix3f baseNormal = SCRATCH_NORMAL.get().set(pose.normal());
        boolean needsReset = false;
        for (ModelPiece piece : this.pieces) {
            if (!piece.texture().equals(texture)) {
                continue;
            }
            if (needsReset) {
                pose.pose().set(basePose);
                pose.normal().set(baseNormal);
            }
            needsReset = true;
            // 注意：Cube.compile 内部已经把模型像素坐标 ÷16 换算成方块单位
            // （polygon 顶点在构造时就乘了 1/16），这里绝不能再乘 piece.scale()
            // —— piece.scale 只是「单位换算系数」供碰撞盒换算用，再乘会把皮肤缩小 16 倍。
            for (Cube cube : piece.cubes()) {
                cube.compile(pose, buffer, packedLight, packedOverlay, color);
            }
        }
        poseStack.popPose();
    }

    /** 让自己的死亡相机跟着头部刚体走（位置 + 朝向）。 */
    public void syncCameraEntity(float partialTick) {
        Entity entity = this.cameraEntity;
        if (entity == null) {
            return;
        }
        Transform t = this.interpolated(partialTick);
        Vector3d pos = t.position();
        // 头部本地前向 = 旋转后的 (0,0,-1)；由此反解出实体的偏航/俯仰（头部跟随时的目标）。
        Vector3d fwd = new Vector3d(0.0, 0.0, -1.0);
        t.rotation().transform(fwd);
        float fx = (float) fwd.x, fy = (float) fwd.y, fz = (float) fwd.z;
        float headYaw = (float) Math.toDegrees(Math.atan2(-fx, fz));
        float headPitch = (float) -Math.toDegrees(Math.asin(Mth.clamp(fy, -1.0F, 1.0F)));

        // 死亡镜头进入「近景 / 远景环绕」后，相机不再贴着头部，而是以尸体中心取景：
        // 近景 = 尸体近旁的 3/4 俯角特写；远景环绕 = 拉远并恒速绕尸体转。
        DeathCamController.DeathSubPhase sub = DeathCamController.subPhase();
        if ((sub == DeathCamController.DeathSubPhase.CLOSEUP || sub == DeathCamController.DeathSubPhase.ORBIT)
                && entity instanceof CorpseCameraEntity cam) {
            // 取景圆心用「阵亡坐标」（固定点），不用尸体中心——尸体物理会滑动，
            // 拿尸体做圆心相机会跟着尸体漂，看起来像在追一具乱动的尸体。
            Vec3 center = DeathCamController.deathPoint();
            if (center == null) {
                center = CorpseManager.instance().ownCorpseCenter(partialTick);
            }
            if (center != null) {
                if (sub == DeathCamController.DeathSubPhase.ORBIT) {
                    driveOrbitCamera(cam, center, headYaw);
                } else {
                    driveCloseupCamera(cam, center, headYaw);
                }
                return;
            }
            // center 取不到（极端情况）：落到下面的头部跟随兜底
        }

        // 默认 / 兜底：头部跟随（第一人称头部视角）。相机略微抬到头部上方、并沿头部朝向前一点点，
        // 避免正好卡在头部中心只看到自己的头。
        double cx = pos.x + fwd.x * 0.3;
        double cy = pos.y + 0.2 + fwd.y * 0.3;
        double cz = pos.z + fwd.z * 0.3;
        if (entity instanceof CorpseCameraEntity cam) {
            cam.updateCamera(headYaw, headPitch, cx, cy, cz);
        } else {
            entity.setYRot(headYaw);
            entity.setXRot(headPitch);
            entity.setPos(cx, cy, cz);
            entity.xo = cx;
            entity.yo = cy;
            entity.zo = cz;
        }
    }

    /** 近景：尸体近旁的 3/4 俯角特写（从头部朝向偏 45°、略上方贴近）。 */
    private static void driveCloseupCamera(@NotNull CorpseCameraEntity cam, @NotNull Vec3 center, float headYawDeg) {
        double a = Math.toRadians(headYawDeg) + Math.PI * 0.25;
        double r = 1.9;
        double h = 0.7;
        double cx = center.x + Math.sin(a) * r;
        double cz = center.z + Math.cos(a) * r;
        double cy = center.y + h;
        lookAt(cam, cx, cy, cz, center.x, center.y + 0.2, center.z);
    }

    /** 远景：高处俯视——相机升到尸体上空，以陡峭俯角缓慢环绕（黑色电影式俯瞰）。 */
    private static void driveOrbitCamera(@NotNull CorpseCameraEntity cam, @NotNull Vec3 center, float headYawDeg) {
        double a = Math.toRadians(headYawDeg) + Util.getMillis() * 0.0006;
        double r = 3.0;
        double h = 9.0;
        double cx = center.x + Math.sin(a) * r;
        double cz = center.z + Math.cos(a) * r;
        double cy = center.y + h;
        lookAt(cam, cx, cy, cz, center.x, center.y + 0.2, center.z);
    }

    /** 把相机放到 (camX,camY,camZ) 并朝 (tx,ty,tz) 看：反解 MC 偏航/俯仰后交给实体平滑。 */
    private static void lookAt(@NotNull CorpseCameraEntity cam, double camX, double camY, double camZ,
                               double tx, double ty, double tz) {
        double dx = tx - camX;
        double dy = ty - camY;
        double dz = tz - camZ;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        float pitch = (float) -Math.toDegrees(Math.asin(Mth.clamp(dy / len, -1.0, 1.0)));
        cam.updateCamera(yaw, pitch, camX, camY, camZ);
    }

    // ------------------------------------------------------------------ 清理

    /** 移除刚体；若此刻相机正挂在这个部位上，交还给用户。 */
    public void dispose() {
        if (this.cameraEntity != null) {
            Minecraft mc = Minecraft.getInstance();
            LocalPlayer player = mc.player;
            if (mc.getCameraEntity() == this.cameraEntity && player != null) {
                mc.setCameraEntity(player);
            }
            this.cameraEntity = null;
        }
        if (this.body != null) {
            this.body.dispose();
            this.body = null;
        }
    }

    /** 只解除相机关联（重生时用，刚体仍在）。 */
    public void detachCameraEntity() {
        this.cameraEntity = null;
    }
}
