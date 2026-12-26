package com.classfront.classfrontmod.client.corpse;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import net.minecraft.client.GraphicsStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.joml.Vector3d;

/**
 * 一具布娃娃尸体的客户端表示：一组 {@link CorpsePart} + 生命周期状态。
 *
 * <p>它自己并不知道怎么死亡、怎么模拟 —— 那只ことでsnapshot 和 {@link CorpseManager} 的事。
 * 这里只负责「活多久、要不要画、什么时候响苍蝇」。</p>
 */
public class Ragdoll {
    /** 血液纹理；成形 highlighted 要记录在 RenderType 上。 */
    public static final ResourceLocation BLOOD_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("classfrontmod", "textures/models/entities/corpse/blood.png");
    public static final ResourceLocation BURNED_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("classfrontmod", "textures/models/entities/corpse/burned.png");

    /** 生命周期常量（秒 → 内部以「每 tick +0.05」的计数为准）。 */
    private static final double TTL_VISIBLE_FANCY = 140.0;
    private static final double TTL_VISIBLE_FAST = 60.0;
    private static final double TTL_HIDDEN_FANCY = 20.0;
    private static final double TTL_HIDDEN_FAST = 5.0;
    private static final double AGE_STEP = 0.05;
    /** 剔除距离（平方，256 格）。 */
    private static final double MAX_DISTANCE_SQ = 256.0 * 256.0;
    /** 苍蝇声：每 200 tick 判定一次、1% 概率、8 格内才响。 */
    private static final int SOUND_INTERVAL = 200;
    private static final double SOUND_RANGE = 8.0;
    private static final double SOUND_SPREAD = 2.0;

    @NotNull
    private final List<CorpsePart> parts;
    @NotNull
    private final List<ResourceLocation> textures = new ObjectArrayList<>();
    @NotNull
    private final Bounds bounds = new Bounds();
    /** 死亡实体的 UUID：用来把原版的死亡渲染让位给布娃娃。 */
    @NotNull
    private final UUID sourceUuid;
    private double visibleAge;
    private double hiddenAge;
    private int soundTimer = SOUND_INTERVAL;
    private float bloodFactor;
    /** 连续「悬在空中且几乎不动」被检测到的轮数（见 {@code CorpseManager#settleCorpses}）。 */
    private int hoverPasses;

    public Ragdoll(@NotNull UUID sourceUuid, @NotNull Collection<CorpsePart> parts) {
        this.sourceUuid = sourceUuid;
        this.parts = new ObjectArrayList<>(parts);
        if (this.parts.isEmpty()) {
            throw new IllegalArgumentException("Ragdoll missing parts!");
        }
        for (CorpsePart part : this.parts) {
            for (ModelPiece piece : part.pieces()) {
                ResourceLocation texture = piece.texture();
                if (!this.textures.contains(texture)) {
                    this.textures.add(texture);
                }
            }
        }
        this.updateBounds();
    }

    /** 死亡实体的 UUID：用来把原版的死亡渲染让位给布娃娃。 */
    @NotNull
    public UUID sourceUuid() {
        return this.sourceUuid;
    }

    /** 是否处于高画质档（决定子步数、数量上限与 TTL）。 */
    public static boolean fancyGraphics() {
        Minecraft mc = Minecraft.getInstance();
        return mc.options.graphicsMode().get() != GraphicsStatus.FAST;
    }

    @NotNull
    public List<CorpsePart> parts() {
        return this.parts;
    }

    /** 这具尸体用到的所有皮肤纹理，渲染时按它们分批以合批 draw call。 */
    @NotNull
    public List<ResourceLocation> textures() {
        return this.textures;
    }

    @NotNull
    public Bounds bounds() {
        return this.bounds;
    }

    /** 血迹浓淡（0→1 渐显）。 */
    public float bloodFactor() {
        return this.bloodFactor;
    }

    public void setBloodFactor(float factor) {
        this.bloodFactor = factor;
    }

    /** 悬空轮数（由 {@code CorpseManager} 维护）。 */
    public int hoverPasses() {
        return this.hoverPasses;
    }

    public void setHoverPasses(int passes) {
        this.hoverPasses = Math.max(0, passes);
    }

    /** 重算整具尸体的包围盒（部位上游оминает поворот世界分布）。 */
    public void updateBounds() {
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        double maxZ = Double.NEGATIVE_INFINITY;
        for (CorpsePart part : this.parts) {
            Vector3d pos = part.currentPose().position();
            minX = Math.min(minX, pos.x);
            minY = Math.min(minY, pos.y);
            minZ = Math.min(minZ, pos.z);
            maxX = Math.max(maxX, pos.x);
            maxY = Math.max(maxY, pos.y);
            maxZ = Math.max(maxZ, pos.z);
        }
        // 外扩 1 格：既给视锥留余量，也保证刚体附近的区块一定被上传
        this.bounds.set(minX - 1.0, minY - 1.0, minZ - 1.0, maxX + 1.0, maxY + 1.0, maxZ + 1.0);
    }

    /**
     * 每 tick 调用一次：推进寿命、随机播放苍蝇声。
     *
     * @return true 表示这具尸体该被移除了（调用方负责从列表里删）
     */
    public boolean tick(@NotNull Minecraft mc, @NotNull ClientLevel level, @NotNull LocalPlayer player,
                        @NotNull Frustum frustum) {
        this.updateBounds();
        this.maybePlayFlySound(level, player);
        if (!this.isTooFar(player) && !this.isExpired(frustum)) {
            return false;
        }
        this.dispose();
        return true;
    }

    private void maybePlayFlySound(@NotNull ClientLevel level, @NotNull LocalPlayer player) {
        if (this.soundTimer-- > 0 || level.random.nextInt(100) != 0) {
            return;
        }
        this.soundTimer = SOUND_INTERVAL;
        Vector3d center = new Vector3d(this.bounds.centerX(), this.bounds.centerY(), this.bounds.centerZ());
        Vec3 listener = player.position();
        double distance = center.distance(listener.x, listener.y, listener.z);
        if (distance > SOUND_RANGE) {
            return;
        }
        double angle = level.random.nextDouble() * Math.PI * 2.0;
        center.x += Math.cos(angle) * SOUND_SPREAD;
        center.z += Math.sin(angle) * SOUND_SPREAD;
        float pitch = 0.8F + 0.2F * level.random.nextFloat();
        float volume = 0.1F + 0.2F * level.random.nextFloat();
        level.playLocalSound(center.x, center.y, center.z, CorpseSounds.randomFly(level.random),
                SoundSource.AMBIENT, volume, pitch, false);
    }

    private boolean isExpired(@NotNull Frustum frustum) {
        if (frustum.isVisible(this.bounds.toVanilla())) {
            double limit = fancyGraphics() ? TTL_VISIBLE_FANCY : TTL_VISIBLE_FAST;
            return (this.visibleAge += AGE_STEP) > limit;
        }
        double limit = fancyGraphics() ? TTL_HIDDEN_FANCY : TTL_HIDDEN_FAST;
        return (this.hiddenAge += AGE_STEP) > limit;
    }

    private boolean isTooFar(@NotNull LocalPlayer player) {
        Vec3 pos = player.position();
        double dxMin = pos.x - this.bounds.maxX();
        double dyMin = pos.y - this.bounds.maxY();
        double dzMin = pos.z - this.bounds.maxZ();
        double dxMax = pos.x - this.bounds.minX();
        double dyMax = pos.y - this.bounds.minY();
        double dzMax = pos.z - this.bounds.minZ();
        return dxMin * dxMin + dyMin * dyMin + dzMin * dzMin > MAX_DISTANCE_SQ
                || dxMax * dxMax + dyMax * dyMax + dzMax * dzMax > MAX_DISTANCE_SQ;
    }

    // ------------------------------------------------------------------ 渲染

    /** 画出属于指定纹理的所有部位。 */
    public void render(@NotNull ClientLevel level, @NotNull PoseStack poseStack, @NotNull VertexConsumer buffer,
                       float partialTick, int packedOverlay, @NotNull ResourceLocation texture) {
        for (CorpsePart part : this.parts) {
            Vector3d pos = part.currentPose().position();
            BlockPos blockPos = BlockPos.containing(pos.x, pos.y, pos.z);
            int light = LevelRenderer.getLightColor(level, blockPos);
            part.render(poseStack, buffer, partialTick, light, packedOverlay, -1, texture);
        }
    }

    /** 让自己的死亡相机跟随头部刚体。 */
    public void syncCamera(float partialTick) {
        for (CorpsePart part : this.parts) {
            if (part.cameraEntity() != null) {
                part.syncCameraEntity(partialTick);
            }
        }
    }

    /** {@code F3+B} 时画出每个刚体的线框与局部坐标轴 —— 调关节限位全靠它。 */
    public void renderDebug(@NotNull PoseStack poseStack, @NotNull VertexConsumer buffer, float partialTick) {
        RenderSystem.disableDepthTest();
        for (CorpsePart part : this.parts) {
            poseStack.pushPose();
            part.applyTransform(poseStack, partialTick);
            poseStack.translate(part.currentPose().pivot().x, part.currentPose().pivot().y, part.currentPose().pivot().z);
            Vector3d size = new Vector3d(part.halfExtents());
            LevelRenderer.renderLineBox(poseStack, buffer,
                    -size.x, -size.y, -size.z, size.x, size.y, size.z, 1.0F, 1.0F, 1.0F, 1.0F);
            poseStack.scale(0.2F, 0.2F, 0.2F);
            LevelRenderer.renderLineBox(poseStack, buffer, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 1.0F, 0.0F, 0.0F, 1.0F);
            LevelRenderer.renderLineBox(poseStack, buffer, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0F, 1.0F, 0.0F, 1.0F);
            LevelRenderer.renderLineBox(poseStack, buffer, 0.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0F, 0.0F, 1.0F, 1.0F);
            poseStack.popPose();
        }
        RenderSystem.enableDepthTest();
    }

    /** 接触 client-side 相机绑定（重生时用，刚体保留）。 */
    public void detachCamera() {
        for (CorpsePart part : this.parts) {
            part.detachCameraEntity();
        }
    }

    /** 彻底销毁：逐部位释放刚体。忘了这一步 Rust 侧会泄漏。 */
    public void dispose() {
        for (CorpsePart part : this.parts) {
            part.dispose();
        }
    }

    @Nonnull
    public static RenderType debugLines() {
        return RenderType.LINES;
    }
}
