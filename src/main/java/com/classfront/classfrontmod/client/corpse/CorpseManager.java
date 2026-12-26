package com.classfront.classfrontmod.client.corpse;

import com.boehmod.blockfront.client.corpse.physics.RustCorpsePhysics;
import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.client.corpse.physics.BlockCollider;
import com.classfront.classfrontmod.client.corpse.physics.BlockPhysicsDataBakery;
import com.classfront.classfrontmod.client.corpse.physics.RigidBodyHandle;
import com.classfront.classfrontmod.client.corpse.physics.Transform;
import com.classfront.classfrontmod.entity.CorpseCameraEntity;
import com.classfront.classfrontmod.entity.ModEntities;
import com.classfront.classfrontmod.entity.RecruitEntity;
import com.classfront.classfrontmod.mixin.CameraAccessor;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.NotNull;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;

/**
 * 客户端布娃娃系统的大脑：死亡快照、刚体注册、物理步进、地形上传、生命周期与渲染。
 *
 * <p><strong>服务端完全不参与。</strong>服务端只在实体死亡的那一刻下发一个几百字节都不到的
 * 参数包，之后几十具尸体怎么倒、怎么滚、怎么卡在墙缝里，都是各自客户端自己算出来的。
 * 因此不同玩家看到的同一具尸体姿势并不需要一致（也不必同步）。</p>
 *
 * <p>物理是 20Hz 固定步长的，与服务端的 tick 无关，也与帧率无关 —— 这既保证 Rapier 稳定收敛，
 * 也让物理结果不随机器性能漂移。</p>
 */
public class CorpseManager {
    /** 重力：比 MC 原版（约 -32 m/s² 按方块换算）略轻，尸体落地更有分量感又不会弹太快。 */
    public static final double GRAVITY_Y = -26.0;
    /** 物理固定步长（秒），对应 20Hz。 */
    public static final double PHYSICS_STEP = 0.05;
    /** 关节的角度上限参数（传给 Rapier 的 cone limit）。 */
    public static final double JOINT_MAX_ANGLE = 5.0;
    /** 由死亡姿势差分出的初速度的安全上限，防止顺间飞出世界。 */
    public static final double VELOCITY_CLAMP = 15.0;
    /** 双快照之间假想的时间差（秒）—— 差分求速度的除数。 */
    public static final double MOMENTUM_DT = 0.05;
    /** 爆炸死亡给躯干附加的随机自旋上限（rad/s）。 */
    public static final double EXPLOSION_SPIN = 20.0;
    /** 收到死亡包的最远距离（格）。 */
    public static final double RESPONSE_DISTANCE = 256.0;
    /** 区块多久没被任何尸体用到就卸载（tick）。 */
    public static final int SECTION_EXPIRE_TICKS = 20;
    /** 模型原点到实体脚下的高度偏移，与原版 {@code LivingEntityRenderer#render} 一致。 */
    public static final double MODEL_ORIGIN_OFFSET = -1.501;

    private static final int MAX_CORPSES_FANCY = 64;
    private static final int MAX_CORPSES_FAST = 32;

    // ---- 稳态校正（解卡 / 悬空）----
    /** 支撑检测：向下遍历这么深（格）找可站立方块。 */
    private static final double SUPPORT_SEARCH = 2.0;
    /** 判定「几乎静止」的位移阈值（格/物理步）；大于它认为还在动。 */
    private static final double REST_STEP = 0.01;
    /** 悬空满这么多轮 {@link #SETTLE_INTERVAL} 就移除尸体（约 2.4 秒）。 */
    private static final int HOVER_DISPOSE_PASSES = 12;
    /** 稳态校正的间隔（tick）：这类问题演化慢，没必要每 tick 都查一遍。 */
    private static final int SETTLE_INTERVAL = 4;
    /** 认为「真的嵌进方块」的最小穿透深度（格）：浅于它就只是正常的接触余量。 */
    private static final double EMBED_MIN_DEPTH = 0.12;
    /** 解卡逃逸速度上限（格/秒）。深嵌入要克服接触求解器的反力，给到 3.5。 */
    private static final double ESCAPE_SPEED = 3.5;
    /** 脱离世界底部多少格算「掉出去了」。 */
    private static final double VOID_MARGIN = 4.0;
    private static final double GRAVITY_NUDGE = -0.6;

    /** 进程唯一实例（Rust 侧也只有一个物理世界）。 */
    @NotNull
    private static final CorpseManager INSTANCE = new CorpseManager();

    @NotNull
    public static CorpseManager instance() {
        return INSTANCE;
    }

    @NotNull
    private final List<Ragdoll> corpses = new ObjectArrayList<>();
    /** 已上传的区块 → 最后被使用的 gameTime。 */
    @NotNull
    private final Map<SectionPos, Long> uploadedSections = new Object2ObjectOpenHashMap<>();
    @NotNull
    private final AtomicInteger bodyIds = new AtomicInteger();
    /** 复用的 4096 长度数组：每帧只填不分配。 */
    private final int[] sectionIds = new int[4096];
    /** 已有布娃娃在场的实体 UUID：用于隐藏它们的原版死亡渲染。 */
    @NotNull
    private final Set<UUID> ragdolled = new HashSet<>();
    @Nullable
    private BlockPhysicsDataBakery bakery;
    /** 自己阵亡时那具尸体的引用：死亡镜头要绕它转、要在它上方取中心。 */
    @Nullable
    private Ragdoll ownCorpse;
    @Nullable
    private CorpsePart ownCorpseHead;
    @Nullable
    private CorpseCameraEntity ownCorpseCamera;
    /** 渲染调试日志节流：每 ~120 帧打印一次 corpses 状态，用于定位「生成了但不画」问题。 */
    private int renderLogCooldown = 0;
    /** 稳态校正的节流计数。 */
    private int settleCooldown = 0;
    /** 施加线性速度时配的角速度常量（零向量，避免每次分配）。 */
    private static final org.joml.Vector3d ZERO_ANGULAR = new org.joml.Vector3d();

    public CorpseManager() {
        if (RustCorpsePhysics.LOADED) {
            RustCorpsePhysics.initialize(0.0, GRAVITY_Y, 0.0);
        }
    }

    public boolean available() {
        return RustCorpsePhysics.LOADED;
    }

    @NotNull
    public List<Ragdoll> corpses() {
        return this.corpses;
    }

    /** 这个实体是否已经变成布娃娃（原版渲染据此让位）。 */
    public boolean hasCorpse(@NotNull UUID entity) {
        return this.ragdolled.contains(entity);
    }

    // ------------------------------------------------------------ 世界的生命周期

    /** 进入/切换level时调用：烘焙器按世界重建（VoxelShape 依赖关卡上下文）。 */
    public void beginLevel(@NotNull ClientLevel level) {
        this.endLevel();
        this.bakery = new BlockPhysicsDataBakery(level);
    }

    /** 离开世界 / 断开连接：销毁所有尸体并清空 Rust 侧地形。 */
    public void endLevel() {
        this.clearCorpses();
        this.uploadedSections.clear();
        this.ragdolled.clear();
        this.bakery = null;
        if (RustCorpsePhysics.LOADED) {
            RustCorpsePhysics.clearLevel();
        }
    }

    public void clearCorpses() {
        for (Ragdoll corpse : this.corpses) {
            corpse.dispose();
        }
        this.corpses.clear();
        this.ragdolled.clear();
        // 己方尸体引用一并清掉：否则下一局死亡镜头若还没生成新尸体，会绕到上一局的 stale 中心。
        this.ownCorpse = null;
        this.ownCorpseHead = null;
        this.ownCorpseCamera = null;
    }

    // ------------------------------------------------------------------ 生成

    /**
     * 实体死亡：在客户端造出这具尸体。
     *
     * <p><strong>双快照是动量继承的关键。</strong>分别用 partialTick=1.0 和 0.0 各摆一次
     * 死亡前的模型 —— 两次都由同一套动画驱动，只是插值位置不同（相差一个 tick）。
     * 把两个姿势相减再除以 {@value #MOMENTUM_DT}，就得到死亡瞬间每个部位真实的线速度和角速度。
     * 于是「奔跑中被击杀」会向前扑倒、「转头中被击杀」脑袋会继续甩过去。</p>
     */
    public void spawnDeath(@NotNull Minecraft mc, @NotNull ClientLevel level, @NotNull LocalPlayer viewer,
                           @NotNull LivingEntity dead, @NotNull RagdollSetup setup, @NotNull RandomSource random) {
        if (!RustCorpsePhysics.LOADED || this.bakery == null) {
            ClassFrontMod.LOGGER.warn("[corpse] skip ragdoll for {}: nativeLoaded={}, bakery={}",
                    dead.getName().getString(), RustCorpsePhysics.LOADED, this.bakery != null);
            return;
        }
        if (dead.distanceTo(viewer) > RESPONSE_DISTANCE) {
            return;
        }
        boolean ownDeath = dead == mc.player;
        Ragdoll simulated;
        Ragdoll reference;
        try {
            simulated = this.snapshot(mc, setup, dead, 1.0F);
            reference = this.snapshot(mc, setup, dead, 0.0F);
        } catch (RuntimeException e) {
            ClassFrontMod.LOGGER.warn("[corpse] Cannot ragdoll entity {}: {}", dead.getName().getString(), e.getMessage());
            return;
        }
        ClassFrontMod.LOGGER.info("[corpse] spawned ragdoll for {} (ownDeath={}, parts={})",
                dead.getName().getString(), ownDeath, simulated.parts().size());
        if (ownDeath) {
            // 上一次自己死亡的相机实体还在跟着上一具尸体 —— 先解绑，否则视角会粘在上具尸体上
            for (Ragdoll corpse : this.corpses) {
                corpse.detachCamera();
            }
        }
        this.add(simulated);
        this.ragdolled.add(dead.getUUID());

        // ★ 消除「卡进地里」：尸体生成当帧若先跑物理、脚下方块还没上传给物理引擎，
        // 刚体会穿过地面、再被碰撞体卡在地下（表现就是"尸体陷进地里"）。这里生成完立刻
        // 把尸体附近地形上传一次，保证第一次物理步进前地面已存在（BF 也是在 spawn 时上传）。
        this.uploadSectionsNearCorpses(level);

        // 临时诊断：记录头部刚体的初始世界坐标 + 死亡实体脚底坐标，用来判断尸体
        // 是「出生就在地下」还是「出生正常、被物理拽穿地面」。camY 即死亡镜头所在高度。
        if (ownDeath) {
            for (CorpsePart p : simulated.parts()) {
                if (p.type() == CorpsePartType.HEAD) {
                    Vector3d head = p.currentPose().position();
                    ClassFrontMod.LOGGER.info(
                            "[corpse][spawn] ownDeath head=({} {} {}) playerFeet=({} {} {})",
                            String.format("%.2f", head.x), String.format("%.2f", head.y), String.format("%.2f", head.z),
                            String.format("%.2f", dead.getX()), String.format("%.2f", dead.getY()), String.format("%.2f", dead.getZ()));
                    break;
                }
            }
        }

        List<CorpsePart> current = simulated.parts();
        List<CorpsePart> previous = reference.parts();
        for (int i = 0; i < current.size(); i++) {
            CorpsePart part = current.get(i);
            CorpsePart ref = previous.get(i);
            // 旋转差 → 轴角 → 角速度
            Quaterniond delta = new Quaterniond(ref.currentPose().rotation())
                    .div(part.currentPose().rotation(), new Quaterniond());
            Vector3d angular = new Vector3d(delta.x, delta.y, delta.z);
            if (angular.lengthSquared() <= 1.0E-15) {
                angular.mul(2.0 / delta.w);
            } else {
                angular.normalize().mul(2.0 * org.joml.Math.safeAcos(delta.w));
            }
            // 位移差 → 线速度；再叠加服务端给的击杀冲量
            Vector3d linear = new Vector3d(ref.currentPose().position())
                    .sub(part.currentPose().position(), new Vector3d())
                    .div(MOMENTUM_DT)
                    .negate()
                    .add(setup.deathImpulse().x(), setup.deathImpulse().y(), setup.deathImpulse().z());
            angular.div(MOMENTUM_DT).negate();

            if (part.type() == CorpsePartType.BODY && setup.explosive()) {
                angular.add((random.nextFloat() * 2.0F - 1.0F) * EXPLOSION_SPIN,
                        (random.nextFloat() * 2.0F - 1.0F) * EXPLOSION_SPIN,
                        (random.nextFloat() * 2.0F - 1.0F) * EXPLOSION_SPIN);
            }
            if (part.type() == CorpsePartType.HEAD && ownDeath) {
                this.attachCorpseCamera(mc, level, simulated, part);
            }
            part.body().addVelocities(clamp(linear), clamp(angular));
        }
    }

    private static Vector3d clamp(@NotNull Vector3d v) {
        return v.set(Mth.clamp(v.x, -VELOCITY_CLAMP, VELOCITY_CLAMP),
                Mth.clamp(v.y, -VELOCITY_CLAMP, VELOCITY_CLAMP),
                Mth.clamp(v.z, -VELOCITY_CLAMP, VELOCITY_CLAMP));
    }

    /** 自己死亡：建出相机实体并记下来，但<b>先不挂上</b>——死亡镜头第一人称阶段还要用玩家自己的眼。
     *  真正的挂载由 {@link #attachOwnDeathCamera} 在「近景」阶段起点完成。 */
    private void attachCorpseCamera(@NotNull Minecraft mc, @NotNull ClientLevel level, @NotNull Ragdoll ragdoll,
                                    @NotNull CorpsePart head) {
        CorpseCameraEntity camera = new CorpseCameraEntity(ModEntities.CORPSE_CAMERA.get(), level);
        // 必须把相机实体先放到头部刚体处：level.addEntity 不带位置时实体落在 (0,0,0)，
        // 而同步（syncCamera）每帧才发生——不同步期间死亡视角会先飞到世界原点，
        // 表现为「死亡屏幕背景在地下/原点，几十秒后才回到死亡地点」。
        Vector3d headPos = head.currentPose().position();
        camera.setPos(headPos.x, headPos.y, headPos.z);
        camera.xo = headPos.x;
        camera.yo = headPos.y;
        camera.zo = headPos.z;
        level.addEntity(camera);
        // 记下引用，等「近景」阶段再由 DeathCamController 调 attachOwnDeathCamera 挂上。
        this.ownCorpse = ragdoll;
        this.ownCorpseHead = head;
        this.ownCorpseCamera = camera;
    }

    /**
     * 死亡镜头「近景」阶段起点：把相机钉到尸体头部刚体上。仅当本局自己的尸体已生成才成功。
     *
     * @return true 表示已挂载（相机实体已就位且成为活动相机）
     */
    public boolean attachOwnDeathCamera(@NotNull Minecraft mc) {
        if (this.ownCorpseHead == null || this.ownCorpseCamera == null) {
            return false;
        }
        this.ownCorpseHead.setCameraEntity(this.ownCorpseCamera);
        CameraAccessor accessor = (CameraAccessor) mc.gameRenderer.getMainCamera();
        // 相机原点钉到刚体位置（不再抬到 1.62 的眼睛高度），所见即尸体所在处。
        accessor.classfront$setEyeHeight(0.0F);
        accessor.classfront$setEyeHeightOld(0.0F);
        mc.setCameraEntity(this.ownCorpseCamera);
        // 切到尸体相机 = 离开第一人称：立刻关掉手持 viewmodel，
        // 否则第三人称镜头前仍悬浮着玩家自己的手/枪。
        mc.gameRenderer.setRenderHand(false);
        return true;
    }

    /** 重生 / 退场收尾：解绑相机、清空己方尸体引用（刚体本身由 Ragdoll 自己释放）。 */
    public void detachOwnDeathCamera() {
        if (this.ownCorpseHead != null) {
            this.ownCorpseHead.detachCameraEntity();
        }
        this.ownCorpseHead = null;
        this.ownCorpseCamera = null;
        this.ownCorpse = null;
    }

    /**
     * 己方尸体中心（头 + 躯干中点），供死亡镜头近景 / 环绕取景。未生成时返回 null。
     * 用 currentPose（最新物理步），尸体早已静止，足够稳定。
     */
    @Nullable
    public Vec3 ownCorpseCenter(float partialTick) {
        if (this.ownCorpse == null) {
            return null;
        }
        Vector3d head = null;
        Vector3d body = null;
        for (CorpsePart part : this.ownCorpse.parts()) {
            if (part.type() == CorpsePartType.HEAD) {
                head = part.currentPose().position();
            } else if (part.type() == CorpsePartType.BODY) {
                body = part.currentPose().position();
            }
        }
        if (head != null && body != null) {
            return new Vec3((head.x() + body.x()) * 0.5, (head.y() + body.y()) * 0.5, (head.z() + body.z()) * 0.5);
        }
        if (head != null) {
            return new Vec3(head.x(), head.y(), head.z());
        }
        double sx = 0.0, sy = 0.0, sz = 0.0;
        int n = 0;
        for (CorpsePart part : this.ownCorpse.parts()) {
            Vector3d p = part.currentPose().position();
            sx += p.x();
            sy += p.y();
            sz += p.z();
            n++;
        }
        return n > 0 ? new Vec3(sx / n, sy / n, sz / n) : null;
    }

    /** 把尸体真正注册进 Rust 世界：先建刚体，再连关节（两步走，因为关节要引用对方句柄）。 */
    private void add(@NotNull Ragdoll ragdoll) {
        this.corpses.add(ragdoll);
        for (CorpsePart part : ragdoll.parts()) {
            int id = this.bodyIds.getAndIncrement();
            part.setBody(RustCorpsePhysics.createBody(id, part.currentPose(), part.halfExtents(), part.colliderScale()));
        }
        for (CorpsePart part : ragdoll.parts()) {
            RigidBodyHandle body = part.body();
            for (CorpseJoint joint : part.joints()) {
                body.addConstraint(joint.other().body(), joint.pivotA(), joint.pivotB(),
                        joint.frameA(), joint.frameB(), joint.limits(), JOINT_MAX_ANGLE);
            }
        }
        int limit = Ragdoll.fancyGraphics() ? MAX_CORPSES_FANCY : MAX_CORPSES_FAST;
        while (this.corpses.size() > limit) {
            Ragdoll oldest = this.corpses.removeFirst();
            // 超限被顶掉的实体要把「原版渲染让位」一并撤销，否则它从此不再现身
            this.ragdolled.remove(oldest.sourceUuid());
            oldest.dispose();
        }
    }

    private void remove(@NotNull Ragdoll ragdoll) {
        this.corpses.remove(ragdoll);
        this.ragdolled.remove(ragdoll.sourceUuid());
        ragdoll.dispose();
    }

    // ------------------------------------------------------------ 死亡姿势快照

    /**
     * 摆一次死亡瞬间的模型，把每个 ModelPart 的位置朝向抽出来。
     *
     * <p>变换链必须和 {@code LivingEntityRenderer#render} 逐步等价 ——
     * {@code scale(-1,-1,1)}、玩家的 0.9375、{@code translate(0,-1.501,0)}、{@code scale(1/16)}，
     * 一个都不能少、顺序也不能变，否则尸体出生位置会系统性地偏移。</p>
     */
    @NotNull
    private Ragdoll snapshot(@NotNull Minecraft mc, @NotNull RagdollSetup setup, @NotNull LivingEntity dead,
                             float partialTick) {
        EntityRenderer<?> renderer = mc.getEntityRenderDispatcher().getRenderer(dead);
        if (!(renderer instanceof RagdollableEntityRenderer<?> ragdollable)
                || !(renderer instanceof SetupRotationsInvoker rotations)) {
            throw new IllegalStateException(dead.getName().getString() + " cannot be ragdolled: " + renderer);
        }
        double modelScale = 1.0F;
        // 用 ModelLayers.PLAYER 骨架的都走玩家的 0.9375 缩放（否则出生位置会和原版模型差一截）
        if (dead instanceof AbstractClientPlayer || dead instanceof RecruitEntity) {
            modelScale = 0.9375F;
        }
        Vec3 renderOffset = ((EntityRenderer) renderer).getRenderOffset(dead, partialTick);
        Vec3 position = dead.getPosition(partialTick).add(renderOffset);
        float ticks = dead.tickCount + partialTick;
        float bodyRotation = dead.getPreciseBodyRotation(partialTick);

        PoseStack poseStack = new PoseStack();
        poseStack.translate(position.x, position.y, position.z);
        rotations.classfront$setupRotations(dead, poseStack, ticks, bodyRotation, partialTick, dead.getScale());
        poseStack.scale(-1.0F, -1.0F, 1.0F);
        poseStack.scale((float) modelScale, (float) modelScale, (float) modelScale);
        poseStack.translate(0.0, MODEL_ORIGIN_OFFSET, 0.0);
        poseStack.scale(0.0625F, 0.0625F, 0.0625F);

        if (dead instanceof LocalPlayer localPlayer) {
            // 死亡后客户端通常不再为其跑动画，这里手动补一次 setupAnim，
            // 好让布娃娃继承的是「死亡那一帧」的姿态（比如正在转头、正在挥手）
            float bodyRotationPrevious = Mth.rotLerp(partialTick, localPlayer.yBodyRotO, localPlayer.yBodyRot);
            float headRotation = Mth.rotLerp(partialTick, localPlayer.yHeadRotO, localPlayer.yHeadRot);
            float pitch = Mth.lerp(partialTick, localPlayer.xRotO, localPlayer.getXRot());
            @SuppressWarnings({"unchecked", "rawtypes"})
            EntityModel rawModel = ((LivingEntityRenderer) renderer).getModel();
            rawModel.setupAnim(localPlayer, 0.0F, 0.0F, ticks, headRotation - bodyRotationPrevious, pitch);
        }

        CorpseFactory factory = new CorpseFactory(poseStack, (float) modelScale);
        @SuppressWarnings({"unchecked", "rawtypes"})
        Collection<CorpsePart> parts = ((RagdollableEntityRenderer) ragdollable).collectRagdollParts(factory, setup, dead);
        return new Ragdoll(dead.getUUID(), parts);
    }

    // ------------------------------------------------------------------ 步进

    public void tick(@NotNull Minecraft mc, @NotNull ClientLevel level, @NotNull LocalPlayer viewer) {
        if (!RustCorpsePhysics.LOADED) {
            return;
        }
        this.uploadSectionsNearCorpses(level);
        if (this.corpses.isEmpty()) {
            return;
        }
        int substeps = Minecraft.useFancyGraphics() ? 2 : 1;
        for (int i = 0; i < substeps; i++) {
            RustCorpsePhysics.tick(PHYSICS_STEP / substeps);
            for (Ragdoll corpse : this.corpses) {
                for (CorpsePart part : corpse.parts()) {
                    part.postPhysics(level);
                }
            }
        }
        Frustum frustum = mc.levelRenderer.getFrustum();
        if (frustum != null) {
            this.corpses.removeIf(corpse -> {
                if (!corpse.tick(mc, level, viewer, frustum)) {
                    return false;
                }
                this.ragdolled.remove(corpse.sourceUuid());
                return true;
            });
        }
        // 稳态校正：把嵌进方块里的部位推出来、把悬停空中的尸体清掉。
        if (++this.settleCooldown >= SETTLE_INTERVAL) {
            this.settleCooldown = 0;
            this.settleCorpses(level);
        }
        this.updateBloodFactors();
    }

    /**
     * 稳态校正：物理 solver 在狭小空间 / 睡眠状态下会留下两类僵局，这里从 Java 侧兜底。
     *
     * <p><b>① 部位嵌进方块</b>（典型是 2 格高空间里头卡进天花板和重力只是在 pads 之间较劲）：
     * 用碰撞盒算出最小穿透轴，朝那一侧给一个逃逸速度把它挤出来。</p>
     *
     * <p><b>② 整具悬停空中</b>（Rapier 的刚体睡眠后不会因新上传的地形自动醒来，于是停在半空）：
     * 先给一个向下的轻推把它唤醒；如果连续若干轮依旧「静止 + 下方无支撑」，判定为宕 UA 尸体直接移除，
     * 而不是让它永远挂在天上。</p>
     *
     * <p><b>③ 掉出世界</b>（脚下地形没上传、被推到虚空）：低于地面 4 格直接回收。</p>
     */
    private void settleCorpses(@NotNull ClientLevel level) {
        int bottomY = level.getMinBuildHeight();
        for (Iterator<Ragdoll> it = this.corpses.iterator(); it.hasNext(); ) {
            Ragdoll corpse = it.next();
            boolean supported = false;
            boolean resting = true;
            boolean fellOut = false;
            for (CorpsePart part : corpse.parts()) {
                Vector3d pos = part.currentPose().position();
                if (pos.y < bottomY - VOID_MARGIN) {
                    fellOut = true;
                }
                if (part.previousPose().position().distance(pos) > REST_STEP) {
                    resting = false;
                }
                this.pushOutOfBlocks(level, part);
                if (!supported && this.hasSupportBelow(level, part)) {
                    supported = true;
                }
            }
            if (fellOut) {
                // 掉出世界：没法指望物理自己回来，直接回收，避免无限下落占用实体预算
                it.remove();
                this.ragdolled.remove(corpse.sourceUuid());
                corpse.dispose();
                continue;
            }
            if (supported || !resting) {
                corpse.setHoverPasses(0);
                continue;
            }
            // 悬空且几乎不动：先轻推（打破睡眠），持续悬空再移除
            int passes = corpse.hoverPasses() + 1;
            corpse.setHoverPasses(passes);
            this.nudgeDown(corpse);
            if (passes > HOVER_DISPOSE_PASSES) {
                it.remove();
                this.ragdolled.remove(corpse.sourceUuid());
                corpse.dispose();
            }
        }
    }

    /** 整具尸体给一个轻微向下的速度：唤醒可能已休眠的刚体，让它继续下落 / 重新贴合地面。 */
    private void nudgeDown(@NotNull Ragdoll corpse) {
        Vector3d linear = new Vector3d(0.0, GRAVITY_NUDGE, 0.0);
        for (CorpsePart part : corpse.parts()) {
            RigidBodyHandle body = part.bodyOrNull();
            if (body != null) {
                body.addVelocities(linear, ZERO_ANGULAR);
            }
        }
    }

    /** 这个部位正下方 {@value #SUPPORT_SEARCH} 格内有没有可站立的碰撞形状。 */
    private boolean hasSupportBelow(@NotNull ClientLevel level, @NotNull CorpsePart part) {
        Vector3dc pos = part.currentPose().position();
        Vector3dc half = part.halfExtents();
        int minX = Mth.floor(pos.x() - half.x());
        int maxX = Mth.floor(pos.x() + half.x());
        int minZ = Mth.floor(pos.z() - half.z());
        int maxZ = Mth.floor(pos.z() + half.z());
        int startY = Mth.floor(pos.y() - half.y() - 0.05);
        int endY = Mth.floor(pos.y() - half.y() - SUPPORT_SEARCH);
        BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();
        for (int y = startY; y >= endY; y--) {
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    mutable.set(x, y, z);
                    // 区块没加载时不要误判成悬空（真加载了再判），否则会把正常尸体删掉
                    if (!level.isLoaded(mutable)) {
                        continue;
                    }
                    BlockState state = level.getBlockState(mutable);
                    if (!state.getCollisionShape(level, mutable).isEmpty()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * 把嵌进方块里的部位沿最小穿透轴推出去。
     *
     * <p>只处理「真的互相重叠」（穿透 &gt; {@value #EMBED_MIN_DEPTH}）的情况 —— 躺在地上的
     * 部位不可避免地会与地面有极小重叠，那是 Rapier 允许的接触余量，不能去推。</p>
     */
    private void pushOutOfBlocks(@NotNull ClientLevel level, @NotNull CorpsePart part) {
        Vector3dc pos = part.currentPose().position();
        Vector3dc half = part.halfExtents();
        double minX = pos.x() - half.x();
        double minY = pos.y() - half.y();
        double minZ = pos.z() - half.z();
        double maxX = pos.x() + half.x();
        double maxY = pos.y() + half.y();
        double maxZ = pos.z() + half.z();
        int x0 = Mth.floor(minX);
        int x1 = Mth.floor(maxX);
        int y0 = Mth.floor(minY);
        int y1 = Mth.floor(maxY);
        int z0 = Mth.floor(minZ);
        int z1 = Mth.floor(maxZ);
        // 取「所有重叠里最小的那个」：初始无穷大，循环里不断收敛。
        // （不能用 EMBED_MIN_DEPTH 当初值——那会把深嵌入整体过滤掉，只剩浅重叠被推，正好反了。）
        double bestDepth = Double.POSITIVE_INFINITY;
        double escapeX = 0.0;
        double escapeY = 0.0;
        double escapeZ = 0.0;
        BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();
        EscapeBox least = new EscapeBox();
        for (int bx = x0; bx <= x1; bx++) {
            for (int by = y0; by <= y1; by++) {
                for (int bz = z0; bz <= z1; bz++) {
                    mutable.set(bx, by, bz);
                    if (!level.isLoaded(mutable)) {
                        continue;
                    }
                    // 取当地@Entity's 碰撞形状（不是单纯的 isSolid）：台阶 / 半砖这类本就该容让
                    VoxelShape shape = level.getBlockState(mutable).getCollisionShape(level, mutable);
                    if (shape.isEmpty()) {
                        continue;
                    }
                    least.reset();
                    // lambda 只能捕获 effectively final：把循环变量拷一份出来
                    final int blockX = bx;
                    final int blockY = by;
                    final int blockZ = bz;
                    shape.forAllBoxes((sx0, sy0, sz0, sx1, sy1, sz1) -> {
                        // 方块形状的局部坐标 → 世界坐标
                        double wx0 = blockX + sx0, wy0 = blockY + sy0, wz0 = blockZ + sz0;
                        double wx1 = blockX + sx1, wy1 = blockY + sy1, wz1 = blockZ + sz1;
                        double ox = Math.min(maxX, wx1) - Math.max(minX, wx0);
                        double oy = Math.min(maxY, wy1) - Math.max(minY, wy0);
                        double oz = Math.min(maxZ, wz1) - Math.max(minZ, wz0);
                        if (ox <= 0.0 || oy <= 0.0 || oz <= 0.0) {
                            return;
                        }
                        // 最小穿透轴 = 最容易脱离的方向
                        if (ox <= oy && ox <= oz) {
                            least.offer(ox, pos.x() < (wx0 + wx1) * 0.5 ? -1.0 : 1.0, 0.0, 0.0);
                        } else if (oy <= oz) {
                            least.offer(oy, 0.0, pos.y() < (wy0 + wy1) * 0.5 ? -1.0 : 1.0, 0.0);
                        } else {
                            least.offer(oz, 0.0, 0.0, pos.z() < (wz0 + wz1) * 0.5 ? -1.0 : 1.0);
                        }
                    });
                    if (least.depth <= 0.0 || least.depth >= bestDepth) {
                        continue;
                    }
                    bestDepth = least.depth;
                    escapeX = least.dx;
                    escapeY = least.dy;
                    escapeZ = least.dz;
                }
            }
        }
        if (escapeX == 0.0 && escapeY == 0.0 && escapeZ == 0.0) {
            return;
        }
        // 关键闸门：只推「真的嵌进去」的（穿透超过阈值）。浅重叠是 Rapier 的正常接触余量，
        // 躺在地上的部位都有一点，推它们只会让尸体轻微抽搐。
        if (!(bestDepth > EMBED_MIN_DEPTH)) {
            return;
        }
        RigidBodyHandle body = part.bodyOrNull();
        if (body == null) {
            return;
        }
        double scale = ESCAPE_SPEED * Mth.clamp(bestDepth / 0.5, 0.35, 1.0);
        body.addVelocities(new Vector3d(escapeX * scale, escapeY * scale, escapeZ * scale), ZERO_ANGULAR);
    }

    /** 遍历方块形状时记录「当前最小穿透」的小容器（forAllBoxes 是 lambda，无法直接改局部变量）。 */
    private static final class EscapeBox {
        private double depth = 0.0;
        private double dx;
        private double dy;
        private double dz;

        private void reset() {
            this.depth = 0.0;
            this.dx = 0.0;
            this.dy = 0.0;
            this.dz = 0.0;
        }

        private void offer(double newDepth, double nx, double ny, double nz) {
            if (this.depth == 0.0 || newDepth < this.depth) {
                this.depth = newDepth;
                this.dx = nx;
                this.dy = ny;
                this.dz = nz;
            }
        }
    }
    private void updateBloodFactors() {
        for (Ragdoll corpse : this.corpses) {
            corpse.setBloodFactor(Math.min(1.0F, corpse.bloodFactor() + 1.0F / (8.0F * 20.0F)));
        }
    }

    // ------------------------------------------------------------ 地形上传

    /** 只为尸体附近的区块上传碰撞体，并淘汰过期 / 已卸载的区块。 */
    private void uploadSectionsNearCorpses(@NotNull ClientLevel level) {
        long now = level.getGameTime();
        ClientChunkCache chunks = level.getChunkSource();
        int sectionCount = level.getSectionsCount();
        this.uploadedSections.entrySet().removeIf(entry -> {
            SectionPos pos = entry.getKey();
            return entry.getValue() < now - SECTION_EXPIRE_TICKS || !chunks.hasChunk(pos.x(), pos.z());
        });

        for (Ragdoll corpse : this.corpses) {
            Bounds bounds = corpse.bounds();
            int minSectionX = Mth.floor(bounds.minX()) >> 4;
            int minSectionY = Mth.floor(bounds.minY()) >> 4;
            int minSectionZ = Mth.floor(bounds.minZ()) >> 4;
            int maxSectionX = Mth.floor(bounds.maxX()) >> 4;
            int maxSectionY = Mth.floor(bounds.maxY()) >> 4;
            int maxSectionZ = Mth.floor(bounds.maxZ()) >> 4;
            for (int cx = minSectionX; cx <= maxSectionX; cx++) {
                for (int cz = minSectionZ; cz <= maxSectionZ; cz++) {
                    if (!chunks.hasChunk(cx, cz)) {
                        continue;
                    }
                    LevelChunk chunk = level.getChunk(cx, cz);
                    for (int cy = minSectionY; cy <= maxSectionY; cy++) {
                        SectionPos pos = SectionPos.of(cx, cy, cz);
                        int index = level.getSectionIndexFromSectionY(cy);
                        if (index < 0 || index >= sectionCount) {
                            continue;
                        }
                        Long lastUsed = this.uploadedSections.get(pos);
                        if (lastUsed == null) {
                            this.uploadSection(chunk.getSection(index), cx, cy, cz);
                        }
                        this.uploadedSections.put(pos, now);
                    }
                }
            }
        }
    }

    private void uploadSection(@NotNull LevelChunkSection section, int cx, int cy, int cz) {
        BlockPhysicsDataBakery activeBakery = this.bakery;
        if (activeBakery == null) {
            ClassFrontMod.LOGGER.warn("[corpse] Attempted to upload a chunk section without a bakery");
            return;
        }
        if (section.hasOnlyAir()) {
            return;
        }
        int[] ids = this.sectionIds;
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    BlockState state = section.getBlockState(x, y, z);
                    BlockCollider collider = activeBakery.get(state);
                    // 索引约定要和 Rust 侧一致：x + (y << 4) + (z << 8)，0 表示空气
                    ids[x + (y << 4) + (z << 8)] = collider == null ? 0 : collider.id() + 1;
                }
            }
        }
        RustCorpsePhysics.addChunk(cx, cy, cz, ids);
    }

    /**
     * 方块变化时实时更新对应的那一个体素（塌陷测试就靠它）。
     *
     * @return true 表示这次改动落进了已上传的区块
     */
    public boolean handleBlockChange(@NotNull BlockPos pos, @NotNull BlockState state) {
        BlockPhysicsDataBakery activeBakery = this.bakery;
        if (!RustCorpsePhysics.LOADED || activeBakery == null || this.corpses.isEmpty()) {
            return false;
        }
        SectionPos section = SectionPos.of(pos);
        if (!this.uploadedSections.containsKey(section)) {
            return false;
        }
        BlockCollider collider = activeBakery.get(state);
        RustCorpsePhysics.changeBlock(pos.getX(), pos.getY(), pos.getZ(), collider == null ? 0 : collider.id() + 1);
        return true;
    }

    // ------------------------------------------------------------------ 渲染

    /** 每帧调用：把仍在场、仍在视锥内的尸体画出来。 */
    public void render(@NotNull Minecraft mc, @NotNull ClientLevel level, @NotNull PoseStack poseStack,
                       float partialTick, @NotNull MultiBufferSource.BufferSource buffers) {
        if (!RustCorpsePhysics.LOADED || this.corpses.isEmpty()) {
            return;
        }
        Frustum frustum = mc.levelRenderer.getFrustum();
        if (frustum == null) {
            return;
        }
        // ColorModulator 是全局 uniform（由 RenderSystem.setShaderColor 控制），原版实体 / 方块
        // 渲染后可能残留非白色值（常见如洋红 (1,0,1,~0)）。我们的尸体着色器会乘 ColorModulator：
        // 残留 alpha≈0 会让尸体因 `color.a<0.1` 被 discard 整具消失，残留洋红会把皮肤染紫。
        // 这里无条件复位成白色，再开始绘制。
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

        // ★ 真正的根因修复：RenderLevelStageEvent 给的 poseStack 只含「相机旋转」、
        // 不含「相机平移」——世界坐标原点仍停在相机所在处。子弹曳光
        // （BulletTracerManager）也是因为这个必须先 pose.translate(-cameraPos) 才出现在屏幕。
        // 尸体之前直接用世界坐标写顶点、缺这一步平移，被 GPU 当成「相机在原点」去投影，
        // 整具飞出屏幕（但包围盒 / draw 计数 / 着色器全都正常，所以一直查不出）。
        // 这里统一平移 -cameraPos，与曳光完全一致。
        Vec3 camPos = mc.gameRenderer.getMainCamera().getPosition();
        poseStack.pushPose();
        poseStack.translate(-camPos.x, -camPos.y, -camPos.z);

        boolean debugHitBoxes = mc.getEntityRenderDispatcher().shouldRenderHitBoxes();
        if (debugHitBoxes) {
            // F3+B 调试线框：叠画在皮肤上，而不是取而代之——
            // 之前这条分支画完线框直接 return，开着 F3+B 时永远看不到皮肤，像"没皮肤"的 bug。
            for (Ragdoll corpse : this.corpses) {
                if (frustum.isVisible(corpse.bounds().toVanilla())) {
                    corpse.renderDebug(poseStack, buffers.getBuffer(net.minecraft.client.renderer.RenderType.LINES),
                            partialTick);
                }
            }
        }

        // ★ 死亡相机必须每帧同步——哪怕这具尸体在视锥外 / 没画出来。
        // 之前只在「视锥可见分支」里同步：尸体一旦不可见，相机实体就停在原地（初始还是
        // (0,0,0)），表现为「死亡视角先飞到世界原点，几十秒后尸体进视锥才被拉回死亡地点」。
        for (Ragdoll corpse : this.corpses) {
            corpse.syncCamera(partialTick);
        }

        // ★ 渲染改走「共享 bufferSource + endBatch」——与子弹曳光（BulletTracerManager）完全相同、
        // 也是 BF 文档第八章规定的尸体渲染管线。之前用 Tesselator 直绘 drawWithShader 时，拿到的
        // modelView uniform 是 MC 残留矩阵（不是事件 poseStack 里那个），尸体被二次变换飞出屏幕、
        // 但包围盒/draw 计数/着色器全正常，所以一直查不出。共享 bufferSource 由 MC 统一管 modelView，
        // 与子弹同一条已验证可行的路径。
        // 顶点已在上面 poseStack 里烤进了「相机旋转 + -camPos」，落到 view 空间；modelView=单位矩阵
        // （AFTER_ENTITIES 阶段全局矩阵就是单位阵），gl_Position = Proj * viewVerts → 正确上屏。
        int drawn = 0;
        for (Ragdoll corpse : this.corpses) {
            if (!frustum.isVisible(corpse.bounds().toVanilla())) {
                continue;
            }
            for (ResourceLocation texture : corpse.textures()) {
                RenderType rt = CorpseRenderTypes.corpse(texture);
                VertexConsumer vc = buffers.getBuffer(rt);
                corpse.render(level, poseStack, vc, partialTick, OverlayTexture.NO_OVERLAY, texture);
                buffers.endBatch(rt);
                drawn++;
            }
        }

        // 临时诊断：total=布娃娃数 drawn=实际 draw call；只用来确认渲染确实发生、定位「生成了但不画」
        if (--this.renderLogCooldown <= 0) {
            this.renderLogCooldown = 600;
            double camY = Double.NaN;
            double nearestPartDist = Double.POSITIVE_INFINITY;
            for (Ragdoll c : this.corpses) {
                for (CorpsePart p : c.parts()) {
                    Vector3d wp = p.currentPose().position();
                    double d = wp.distance(camPos.x, camPos.y, camPos.z);
                    if (d < nearestPartDist) {
                        nearestPartDist = d;
                    }
                    if (p.cameraEntity() != null) {
                        camY = wp.y;
                    }
                }
            }
            BlockPos camBlock = BlockPos.containing(camPos);
            ClassFrontMod.LOGGER.info("[corpse] render: total={} drawn={} shaderLoaded={} "
                            + "nearestPartDist={} deathCamHeadY={} camBlock=({} {} {})",
                    this.corpses.size(), drawn,
                    CorpseRenderTypes.shaderInstance() != null,
                    Double.isInfinite(nearestPartDist) ? "n/a" : String.format("%.1f", nearestPartDist),
                    Double.isNaN(camY) ? "n/a" : String.format("%.2f", camY),
                    camBlock.getX(), camBlock.getY(), camBlock.getZ());
        }

        poseStack.popPose();
    }
}
