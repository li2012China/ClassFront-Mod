package com.classfront.classfrontmod.client.renderer;

import com.classfront.classfrontmod.gun.client.GunClientState;
import com.classfront.classfrontmod.gun.item.GunItem;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.cache.object.GeoCube;
import software.bernie.geckolib.cache.object.GeoQuad;
import software.bernie.geckolib.cache.object.GeoVertex;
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

    /** 第一人称手臂占位骨骼：geo 里它们是零宽 UV 的 cube，只用来定位，不能直接渲染。 */
    private static final Set<String> ARM_BONES = Set.of("left", "right");

    /** 枪口火光挂点：geo 模型里的 {@code muzzleflash} locator 骨骼（缺该骨骼的枪退回 eject / gun）。 */
    private static final String[] MUZZLE_BONE_CANDIDATES = {"muzzleflash", "eject", "gun"};
    /** 火光持续时间（tick）：开火后同一 tick + 下一 tick 可见，约 50~100ms，和原来 1 tick 粒子相近。 */
    private static final int MUZZLE_FLASH_TICKS = 1;
    private static final ResourceLocation[] MUZZLE_FLASH_TEXTURES = {
            ResourceLocation.fromNamespaceAndPath("classfrontmod", "textures/particle/muzzle_flash/flash0.png"),
            ResourceLocation.fromNamespaceAndPath("classfrontmod", "textures/particle/muzzle_flash/flash1.png"),
            ResourceLocation.fromNamespaceAndPath("classfrontmod", "textures/particle/muzzle_flash/flash2.png"),
            ResourceLocation.fromNamespaceAndPath("classfrontmod", "textures/particle/muzzle_flash/flash3.png"),
    };

    private ItemDisplayContext context = ItemDisplayContext.NONE;
    /** 当前模型用于挂枪口火光的骨骼名（每帧从模型里解析，null = 没有可用挂点）。 */
    private String muzzleBoneName;
    private final Map<String, AimState> states = new HashMap<>();
    private AimState state;
    /** 缓存的标准/纤细玩家手臂模型（用于第一人称渲染玩家自己的皮肤手臂）。 */
    private PlayerModel<AbstractClientPlayer> normalArms;
    private PlayerModel<AbstractClientPlayer> slimArms;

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
        muzzleBoneName = null;
        for (String candidate : MUZZLE_BONE_CANDIDATES) {
            if (model.getBone(candidate).isPresent()) {
                muzzleBoneName = candidate;
                break;
            }
        }
        if (!context.firstPerson()) {
            state = null;
            return;
        }
        state = states.computeIfAbsent(gun.getGunId(), k -> new AimState());
        // 本帧 preRender 的姿态：测量时用它把骨骼换算回局部空间（此时尚未叠加我们的平移）
        state.base.set(pose.last().pose());

        // 换弹时 aimAlign 平滑归零：否则 aimpos 对齐会抵消换弹动画里枪的位移，看着像没播动画
        float progress = GunClientState.aimProgress(partialTick) * GunClientState.aimAlign(partialTick);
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
        if (context.firstPerson() && ARM_BONES.contains(bone.getName())) {
            // 枪模型里的 left/right cube 只是零宽 UV 的定位占位块（贴图是错的），
            // 真正要画的是玩家自己的手臂，跟着这些骨骼的 idle/fire/reload 动画走。
            renderFirstPersonArm(pose, bone, buffer, packedLight, packedOverlay);
            return;
        }
        if (muzzleBoneName != null && bone.getName().equalsIgnoreCase(muzzleBoneName)) {
            renderMuzzleFlash(pose, bone, buffer, gun);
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

    /**
     * 枪口火光：画在枪械模型的 {@code muzzleflash} 骨骼（枪口 locator）上，而不是"眼睛前 1 格"
     * 的独立粒子 —— 枪怎么晃、怎么转、开镜怎么平移，火光都牢牢咬在枪口。
     *
     * <p>做法：取骨骼 pivot 在当前 pose 空间的位置作为火光中心；为了让它正对相机，
     * 新建一个公告板矩阵 B，使 {@code ModelView × B} 的旋转部分为撤去前后的单位阵
     * （相机平面内 XY 摆放），其中 {@code ModelView} 从 RenderSystem 取。
     * 第一人称手持渲染（模型视图 = R_cam × pose）与第三人称实体渲染（旋转已烘进 pose）
     * 两种情况都成立。</p>
     */
    private void renderMuzzleFlash(PoseStack pose, GeoBone bone, MultiBufferSource buffer, GunItem gun) {
        if (context == ItemDisplayContext.GUI || context == ItemDisplayContext.FIXED
                || context == ItemDisplayContext.GROUND) {
            return;
        }
        ItemStack stack = getCurrentItemStack();
        if (stack == null || stack.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        long now = mc.level.getGameTime();
        long last = gun.getLastFire(stack);
        long age = now - last;
        if (last <= 0L || age < 0L || age > MUZZLE_FLASH_TICKS) {
            return;
        }
        // 枪口点在当前 pose 空间的坐标：骨骼 pivot（geo 单位 ÷16）
        PoseStack probe = new PoseStack();
        probe.last().pose().set(pose.last().pose());
        RenderUtil.prepMatrixForBone(probe, bone);
        Vector3f muzzle = new Vector3f(bone.getPivotX() / GEO_UNITS,
                bone.getPivotY() / GEO_UNITS, bone.getPivotZ() / GEO_UNITS);
        probe.last().pose().transformPosition(muzzle);

        // 公告板：B 的旋转 = ModelView 旋转的逆（正交矩阵转置），保证 MV × B 的旋转为单位阵
        Matrix4f mv = RenderSystem.getModelViewMatrix();
        Vector3f c0 = new Vector3f(mv.m00(), mv.m01(), mv.m02());
        Vector3f c1 = new Vector3f(mv.m10(), mv.m11(), mv.m12());
        Vector3f c2 = new Vector3f(mv.m20(), mv.m21(), mv.m22());
        if (c0.lengthSquared() > 1.0E-8F) c0.normalize();
        if (c1.lengthSquared() > 1.0E-8F) c1.normalize();
        if (c2.lengthSquared() > 1.0E-8F) c2.normalize();
        Matrix4f billboard = new Matrix4f(
                c0.x, c1.x, c2.x, 0.0F,
                c0.y, c1.y, c2.y, 0.0F,
                c0.z, c1.z, c2.z, 0.0F,
                0.0F, 0.0F, 0.0F, 1.0F);
        billboard.setTranslation(muzzle.x, muzzle.y, muzzle.z);
        // 每发随机转向 + 选一张火光贴图（同一发子弹的多个渲染上下文结果一致）
        int hash = gun.getGunId().hashCode() * 31 + (int) (last * 17L);
        int textureIndex = Math.floorMod(hash, MUZZLE_FLASH_TEXTURES.length);
        float angle = (float) Math.toRadians(Math.floorMod(hash * 7, 360));
        float size = 0.34F + Math.floorMod(hash * 3, 4) * 0.04F;
        billboard.rotateZ(angle);
        billboard.scale(size, size, size);

        ResourceLocation tex = MUZZLE_FLASH_TEXTURES[textureIndex];
        VertexConsumer vc = buffer.getBuffer(RenderType.entityTranslucentEmissive(tex));
        float h = 0.5F;
        vc.addVertex(billboard, -h, -h, 0.0F).setUv(0.0F, 1.0F)
                .setColor(255, 255, 255, 255).setLight(LightTexture.FULL_BRIGHT)
                .setOverlay(OverlayTexture.NO_OVERLAY).setNormal(0.0F, 0.0F, 1.0F);
        vc.addVertex(billboard, h, -h, 0.0F).setUv(1.0F, 1.0F)
                .setColor(255, 255, 255, 255).setLight(LightTexture.FULL_BRIGHT)
                .setOverlay(OverlayTexture.NO_OVERLAY).setNormal(0.0F, 0.0F, 1.0F);
        vc.addVertex(billboard, h, h, 0.0F).setUv(1.0F, 0.0F)
                .setColor(255, 255, 255, 255).setLight(LightTexture.FULL_BRIGHT)
                .setOverlay(OverlayTexture.NO_OVERLAY).setNormal(0.0F, 0.0F, 1.0F);
        vc.addVertex(billboard, -h, h, 0.0F).setUv(0.0F, 0.0F)
                .setColor(255, 255, 255, 255).setLight(LightTexture.FULL_BRIGHT)
                .setOverlay(OverlayTexture.NO_OVERLAY).setNormal(0.0F, 0.0F, 1.0F);
    }

    /**
     * 第一人称持枪手臂：用枪模型 {@code left}/{@code right} 骨骼的动画变换作为锚点，
     * 渲染玩家自己的手臂与袖子（取玩家皮肤贴图），避免零宽 UV 占位块造成的「手臂缺失/贴图错乱」。
     *
     * <p>锚点算法与 BlockFront 一致：沿父链应用 GeckoLib 骨骼变换 → 取占位 cube 顶点中心 →
     * 左右各偏移 1/16（纤细 1/32）格 → 下移 0.25 格 → 绕 Y 转 180°。</p>
     */
    private void renderFirstPersonArm(PoseStack pose, GeoBone bone, MultiBufferSource buffer,
                                      int packedLight, int packedOverlay) {
        Minecraft mc = Minecraft.getInstance();
        AbstractClientPlayer player = mc.player;
        if (player == null) {
            return;
        }
        boolean slim = player.getSkin().model() == net.minecraft.client.resources.PlayerSkin.Model.SLIM;
        PlayerModel<AbstractClientPlayer> model = playerModel(mc, slim);
        boolean left = "left".equalsIgnoreCase(bone.getName());
        ModelPart arm = left ? model.leftArm : model.rightArm;
        ModelPart sleeve = left ? model.leftSleeve : model.rightSleeve;
        // 与 BlockFront (mD.a) 一致：原版手臂 model 的 x/y/z 是建模时的 ±5px / 2px 偏移，
        // 这里必须连同旋转一起清零，否则手臂会整体偏移 (0.3125, 0.125, 0) 格。
        arm.x = arm.y = arm.z = 0.0F;
        sleeve.x = sleeve.y = sleeve.z = 0.0F;
        arm.xRot = arm.yRot = arm.zRot = 0.0F;
        sleeve.xRot = sleeve.yRot = sleeve.zRot = 0.0F;
        arm.visible = sleeve.visible = true;

        pose.pushPose();
        RenderUtil.prepMatrixForBone(pose, bone);
        Vector3f center = new Vector3f();
        boneCubeCenter(bone, center);
        float half = slim ? 0.03125F : 0.0625F;
        float sideShift = left ? -half : half;
        pose.translate(center.x - sideShift, center.y - 0.25F, center.z);
        pose.mulPose(new Quaternionf().rotateY((float) Math.PI));
        VertexConsumer vc = buffer.getBuffer(RenderType.entityTranslucent(player.getSkin().texture()));
        arm.render(pose, vc, packedLight, OverlayTexture.NO_OVERLAY);
        sleeve.render(pose, vc, packedLight, OverlayTexture.NO_OVERLAY);
        // 中枪血渍：第一人称自己的手臂也按血渍量叠一层血迹贴图（与第三人称渲染层同款）
        float blood = com.classfront.classfrontmod.client.blood.ClientBlood.get(player);
        if (blood > 0.02F) {
            int alpha = Math.min(255, Math.max(0, Math.round(blood * 255.0F)));
            VertexConsumer bvc = buffer.getBuffer(RenderType.entityTranslucent(
                    com.classfront.classfrontmod.client.blood.BloodRenderLayer.BLOOD_TEXTURE));
            arm.render(pose, bvc, packedLight, OverlayTexture.NO_OVERLAY, (alpha << 24) | 0x00FFFFFF);
            sleeve.render(pose, bvc, packedLight, OverlayTexture.NO_OVERLAY, (alpha << 24) | 0x00FFFFFF);
        }
        pose.popPose();
    }

    private PlayerModel<AbstractClientPlayer> playerModel(Minecraft mc, boolean slim) {
        if (slim) {
            if (slimArms == null) {
                slimArms = new PlayerModel<>(mc.getEntityModels().bakeLayer(ModelLayers.PLAYER_SLIM), true);
            }
            return slimArms;
        }
        if (normalArms == null) {
            normalArms = new PlayerModel<>(mc.getEntityModels().bakeLayer(ModelLayers.PLAYER), false);
        }
        return normalArms;
    }

    /** 取骨骼所有占位 cube 顶点包围盒中心（模型空间，已 ÷16）。 */
    private static void boneCubeCenter(GeoBone bone, Vector3f out) {
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        for (GeoCube cube : bone.getCubes()) {
            for (GeoQuad quad : cube.quads()) {
                if (quad == null) {
                    continue;
                }
                for (GeoVertex vertex : quad.vertices()) {
                    Vector3f p = vertex.position();
                    minX = Math.min(minX, p.x()); maxX = Math.max(maxX, p.x());
                    minY = Math.min(minY, p.y()); maxY = Math.max(maxY, p.y());
                    minZ = Math.min(minZ, p.z()); maxZ = Math.max(maxZ, p.z());
                }
            }
        }
        if (minX == Float.MAX_VALUE) {
            out.set(bone.getPivotX() / GEO_UNITS, bone.getPivotY() / GEO_UNITS, bone.getPivotZ() / GEO_UNITS);
        } else {
            out.set((minX + maxX) * 0.5F, (minY + maxY) * 0.5F, (minZ + maxZ) * 0.5F);
        }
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
