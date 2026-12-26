package com.classfront.classfrontmod.client.renderer;

import com.classfront.classfrontmod.gun.client.GunClientState;
import com.classfront.classfrontmod.gun.item.GunItem;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoItemRenderer;
import software.bernie.geckolib.util.RenderUtil;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * 枪械第一人称渲染器（BlockFront 行为）：瞄准时把模型的 {@code aimpos} 骨骼
 * （BF 每把枪都带的"瞄准点"定位骨骼，位于照门/瞄准镜中心）搬到屏幕正中，
 * 使瞄准镜、视线、弹道在同一直线上。
 *
 * <p><b>为什么必须用裁剪空间求解</b>：第一人称手持渲染的 PoseStack 并不是相机空间。
 * {@code GameRenderer#renderItemInHand} 会先 {@code mulPose(R_cam^-1)}，同时把
 * {@code R_cam} 压进 RenderSystem 的模型视图栈，最终模型视图 = {@code R_cam · pose}；
 * 也就是说我们量到的坐标其实是"相机空间旋转了相机逆矩阵"之后的坐标 —— 在这个空间里
 * 令 x=y=0 并不等于屏幕中心，目标射线会随视角旋转，于是看向不同方向、或转动视角时
 * 瞄准点都会偏。这里直接用「投影矩阵 × 模型视图 × 当前姿态」把骨骼投到裁剪空间，
 * 令 clip.x = clip.y = 0（即 NDC 中心 = 准星位置）反解平移量，
 * 视角方向、走路摇晃、FOV、镜头旋转全部自动纳入，与坐标系约定无关。
 *
 * <p>实现要点：
 * <ul>
 *   <li>骨骼位置用 GeckoLib 自己的 {@link RenderUtil#prepMatrixForBone} 量，
 *       不猜测 pivot / position / 旋转顺序的约定。</li>
 *   <li>量到的位置是"含我们上一帧平移"的，换算回 preRender 局部空间后减掉，
 *       得到纯粹的骨骼原点（模型空间常量），所以不会来回漂移。</li>
 *   <li>平移量取最小范数解（深度变化最小），再按 {@link GunClientState#aimProgress()} 缩放，
 *       实现平滑的举枪/收枪过渡。</li>
 * </ul>
 */
public class GunItemRenderer extends GeoItemRenderer<GunItem> {
    /** BlockFront 所有枪械模型里的瞄准点骨骼名。 */
    private static final String AIM_BONE = "aimpos";
    /** geo 单位 → 方块（GeckoLib 内部 ÷16）。 */
    private static final float GEO_UNITS = 16.0F;
    /** 单帧局部平移上限，防止异常矩阵把枪甩飞。 */
    private static final float MAX_CORRECTION = 2.0F;
    /**
     * 第三人称（玩家与 AI 士兵都是第三人称渲染）下要整棵隐藏的骨骼。
     * 这些是枪模型自带的 first-person 手臂（arms → right/left），idle/fire 动画把它们
     * 旋到 85°/67.8° 等角度去「握枪」；第三人称下角色的 {@code RecruitModel}/{@code HumanoidModel}
     * 自己的手臂已经在端枪，这些枪模型手臂直接套用会变成「拉满的弩」姿态，因此隐藏，
     * 只保留枪身（gun 及其子骨骼不在本集合内，位置不受影响）。
     */
    private static final Set<String> THIRD_PERSON_HIDE = Set.of("arms", "right", "left");

    private ItemDisplayContext context = ItemDisplayContext.NONE;
    private final Map<String, AimState> states = new HashMap<>();
    private AimState state;

    public GunItemRenderer(GeoModel<GunItem> model) {
        super(model);
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext ctx, PoseStack pose,
                             MultiBufferSource buffer, int packedLight, int packedOverlay) {
        this.context = ctx;
        super.renderByItem(stack, ctx, pose, buffer, packedLight, packedOverlay);
    }

    @Override
    public void preRender(PoseStack pose, GunItem gun, BakedGeoModel model, MultiBufferSource buffer,
                          VertexConsumer bufferIn, boolean isReRender, float partialTick,
                          int packedLight, int packedOverlay, int colour) {
        super.preRender(pose, gun, model, buffer, bufferIn, isReRender, partialTick,
                packedLight, packedOverlay, colour);
        if (!context.firstPerson()) {
            state = null;
            return;
        }
        state = states.computeIfAbsent(gun.getGunId(), k -> new AimState());
        // 本帧 preRender 的姿态：测量时用它把骨骼换算回局部空间（此时尚未叠加我们的平移）
        state.base.set(pose.last().pose());

        float progress = GunClientState.aimProgress();
        if (progress <= 0.001F || !state.hasBone) {
            state.applied.set(0F, 0F, 0F);
            return;
        }

        // local → clip：投影 × 渲染系统模型视图 × 当前姿态
        Matrix4f toClip = new Matrix4f(RenderSystem.getProjectionMatrix())
                .mul(new Matrix4f(RenderSystem.getModelViewStack()))
                .mul(state.base);
        Vector4f q = toClip.transform(new Vector4f(state.boneLocal, 1F));
        Vector4f cx = toClip.transform(new Vector4f(1F, 0F, 0F, 0F));
        Vector4f cy = toClip.transform(new Vector4f(0F, 1F, 0F, 0F));
        Vector4f cz = toClip.transform(new Vector4f(0F, 0F, 1F, 0F));

        // 目标 clip.x = clip.y = 0，取最小范数解：d = Bᵀ(BBᵀ)⁻¹(−u)
        float s11 = cx.x() * cx.x() + cy.x() * cy.x() + cz.x() * cz.x();
        float s12 = cx.x() * cx.y() + cy.x() * cy.y() + cz.x() * cz.y();
        float s22 = cx.y() * cx.y() + cy.y() * cy.y() + cz.y() * cz.y();
        float det = s11 * s22 - s12 * s12;
        if (!(Math.abs(det) > 1.0e-12F)) {
            state.applied.set(0F, 0F, 0F);
            return;
        }
        float yx = (-s22 * q.x() + s12 * q.y()) / det;
        float yy = (s12 * q.x() - s11 * q.y()) / det;
        float dx = (cx.x() * yx + cx.y() * yy) * progress;
        float dy = (cy.x() * yx + cy.y() * yy) * progress;
        float dz = (cz.x() * yx + cz.y() * yy) * progress;
        if (!isFinite(dx) || !isFinite(dy) || !isFinite(dz)) {
            state.applied.set(0F, 0F, 0F);
            return;
        }
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len > MAX_CORRECTION) {
            float k = MAX_CORRECTION / len;
            dx *= k;
            dy *= k;
            dz *= k;
        }
        pose.translate(dx, dy, dz);
        state.applied.set(dx, dy, dz);
    }

    @Override
    public void renderRecursively(PoseStack pose, GunItem gun, GeoBone bone, RenderType renderType,
                                  MultiBufferSource buffer, VertexConsumer bufferIn, boolean isReRender,
                                  float partialTick, int packedLight, int packedOverlay, int colour) {
        // 第三人称：枪模型自带的 first-person 手臂（arms/right/left）在第三人称下会出现
        // 「拉满弩」的怪异姿态——因为这些骨骼的 idle 旋转是第一人称握持角度，而第三人称里
        // 角色自己的手臂已经在端枪。这里直接整棵跳过渲染，只留枪身。
        // 玩家和 AI 士兵在第三人称都走这条路径，故两者一并修复。
        if (!context.firstPerson() && THIRD_PERSON_HIDE.contains(bone.getName())) {
            return;
        }
        if (state != null && AIM_BONE.equalsIgnoreCase(bone.getName())) {
            // posestack 此时 = preRender 姿态 × 我们的平移 × 父链，尚不含本骨骼自身变换。
            // 直接借 GeckoLib 自己的 prepMatrixForBone 求定位点，避免猜 pivot/pos/旋转顺序的约定。
            // 注意：GeckoLib 的骨骼变换是 T(-posX,posY,posZ)·T(pivot)·R·S·T(-pivot)，
            // 骨骼原点(0,0,0) 并不是 Blockbench 里摆放的定位点；aimpos 这类 locator 的
            // 作者位置是它的 pivot（对 locator 恒有 pos≈0），所以量 pivot 这个点。
            PoseStack probe = new PoseStack();
            probe.pushPose();
            probe.last().pose().set(pose.last().pose());
            RenderUtil.prepMatrixForBone(probe, bone);
            Vector3f pivotPt = new Vector3f(bone.getPivotX() / GEO_UNITS, bone.getPivotY() / GEO_UNITS,
                    bone.getPivotZ() / GEO_UNITS);
            probe.last().pose().transformPosition(pivotPt.x(), pivotPt.y(), pivotPt.z(), pivotPt);
            // 换算回 preRender 局部空间并扣掉我们自己施加的平移 → 纯骨骼定位点
            Matrix4f inv = new Matrix4f(state.base).invert();
            inv.transformPosition(pivotPt.x(), pivotPt.y(), pivotPt.z(), pivotPt);
            state.boneLocal.set(pivotPt).sub(state.applied);
            state.hasBone = true;
        }
        super.renderRecursively(pose, gun, bone, renderType, buffer, bufferIn, isReRender,
                partialTick, packedLight, packedOverlay, colour);
    }

    private static boolean isFinite(float v) {
        return !Float.isNaN(v) && !Float.isInfinite(v);
    }

    /** 每把枪的瞄准对齐状态。 */
    private static final class AimState {
        /** 本帧 preRender 的姿态矩阵（不含我们施加的平移）。 */
        final Matrix4f base = new Matrix4f();
        /** 上一帧量到的 aimpos 骨骼原点（preRender 局部空间，不含我们的平移）。 */
        final Vector3f boneLocal = new Vector3f();
        /** 本帧实际施加的平移（preRender 局部空间）。 */
        final Vector3f applied = new Vector3f();
        boolean hasBone = false;
    }
}
