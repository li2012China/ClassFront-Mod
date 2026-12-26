package com.classfront.classfrontmod.entity;

import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.Util;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * 自己死亡时的「尸体视角」锚点。
 *
 * <p>这是一个纯客户端的隐形实体：它不被服务端知晓、不参与存档、不做任何 tick 逻辑，
 * 唯一的作用是给相机一个合法的可跟随目标 —— Minecraft 的相机只能跟 {@link Entity}，
 * 不能直接盯着一个 vector。</p>
 *
 * <p>为什么还要额外把 {@code Camera#eyeHeight} 钉成 0：默认情况下相机会自动抬高到
 * 实体的眼睛高度（这里 end 起来 1.62），那样就不是「头躺在地上」的视角了。</p>
 *
 * <p>位置 / 朝向每帧由 {@code CorpsePart#syncCameraEntity} 经 {@link #updateCamera} 喂进来。
 * 布娃娃物理的步进很慢（且阵亡后很快静止），直接拿来当相机角度会一顿一顿；这里用
 * 真实时间差做指数缓动（{@link #SMOOTH_TAU}），让镜头在物理更新稀疏时仍平滑地追上目标。</p>
 */
public class CorpseCameraEntity extends Entity {
    /** 缓动时间常数（秒）：越大越「黏」、越平滑，越小越跟手。0.15s 在平滑与跟手间取平衡。 */
    private static final float SMOOTH_TAU = 0.15F;

    private float curYaw, curPitch;
    private double curX, curY, curZ;
    private boolean initialised = false;
    private long lastUpdateMs = -1L;

    public CorpseCameraEntity(EntityType<? extends CorpseCameraEntity> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.setNoGravity(true);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
    }

    @Override
    protected void readAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
    }

    @Override
    protected void addAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
    }

    @Override
    protected Component getTypeName() {
        return Component.translatable("entity.classfrontmod.corpse_camera");
    }

    @Override
    public void tick() {
        // 相机实体不自洽任何逻辑：位置全靠外部同步，因此这里连基类 tick 都不跑。
    }

    /**
     * 由 {@code CorpsePart#syncCameraEntity} 每渲染帧调用：把尸体头部算出的目标
     * 偏航 / 俯仰 / 位置，按真实经过时间做指数缓动后写进实体。
     *
     * <p>首次调用直接吸附到目标，避免从默认 (0,0,0) / yaw 0 拉过来那种「飞一下」。</p>
     */
    public void updateCamera(float targetYaw, float targetPitch, double x, double y, double z) {
        long now = Util.getMillis();
        if (!this.initialised || this.lastUpdateMs < 0L) {
            this.curYaw = targetYaw;
            this.curPitch = targetPitch;
            this.curX = x;
            this.curY = y;
            this.curZ = z;
            this.initialised = true;
        } else {
            float dt = (now - this.lastUpdateMs) / 1000.0F;
            if (dt > 0.25F) {
                dt = 0.25F; // 卡顿 / 切回前台时别一下子跳太多
            }
            float k = 1.0F - (float) Math.exp(-dt / SMOOTH_TAU);
            this.curYaw = lerpAngle(this.curYaw, targetYaw, k);
            this.curPitch = Mth.lerp(k, this.curPitch, targetPitch);
            this.curX = Mth.lerp(k, this.curX, x);
            this.curY = Mth.lerp(k, this.curY, y);
            this.curZ = Mth.lerp(k, this.curZ, z);
        }
        this.lastUpdateMs = now;

        this.setYRot(this.curYaw);
        this.setXRot(this.curPitch);
        this.setPos(this.curX, this.curY, this.curZ);
        // 让渲染层用的 xo/yo/zo 也同步，避免额外的位置插值抖动
        this.xo = this.curX;
        this.yo = this.curY;
        this.zo = this.curZ;
    }

    /** 偏航角环绕插值（最近路径），避免 179°→-179° 那种反向甩头。 */
    private static float lerpAngle(float a, float b, float t) {
        float diff = Mth.wrapDegrees(b - a);
        return a + diff * t;
    }

    /**
     * 死亡镜头角度由 {@code #updateCamera} 每帧直接写进 yRot/xRot（已平滑）。
     * 原版这里会从 yRotO → yRot 插值，而我们的相机实体从不 tick（yRotO 恒为 0），
     * 会造成每帧镜头角度随 partialTick 抖动、且永远偏离设定值。直接返回设定值即可。
     */
    @Override
    public float getViewYRot(float p_20268_) {
        return this.getYRot();
    }

    @Override
    public float getViewXRot(float p_20269_) {
        return this.getXRot();
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean isAttackable() {
        return false;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return false;
    }
}
