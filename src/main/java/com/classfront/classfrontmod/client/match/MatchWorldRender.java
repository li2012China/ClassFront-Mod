package com.classfront.classfrontmod.client.match;

import com.classfront.classfrontmod.match.CapturePoint;
import com.classfront.classfrontmod.match.CapturePointBase;
import com.classfront.classfrontmod.match.MatchTeam;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * 占领点的<b>世界空间</b>表现：只有地面色环（标出占领范围）。
 *
 * <p><b>图标、进度条、点名、距离已经全部移到屏幕空间（见 {@link DominationHud#render}）</b>。
 * 原因：世界空间里的贴图和字体都是 NEAREST 采样，只要位置落在半个屏幕像素上就会糊，
 * 而世界坐标投影出来的位置是任意实数 —— 靠「量化尺寸 + 吸附像素」只能缓解，
 * 想做到和 HUD 一样锐利，唯一可靠的办法就是在 GUI 层按屏幕坐标画。</p>
 *
 * <p>世界里只剩色环这「真实贴着地面的一圈」，保持固定世界尺寸才有体积感。</p>
 *
 * <p>顺带职责：缓存当前帧的世界投影矩阵，供 GUI 层把世界坐标投影到屏幕
 * （GUI 阶段的 {@code RenderSystem} 投影已经换成正交，不能拿来投世界坐标）。</p>
 */
public final class MatchWorldRender {

    /** 超过这个距离的点不画。 */
    private static final double MAX_DISTANCE = 256.0;
    /** 最后这么远开始淡出。 */
    private static final double FAR_FADE_SPAN = 48.0;
    private static final double ICON_RADIUS = 3.0;

    private static final Matrix4f CACHED_PROJECTION = new Matrix4f();
    private static final Matrix4f CACHED_VIEW = new Matrix4f();
    private static Vec3 cachedCameraPos = Vec3.ZERO;
    private static boolean haveFrame = false;

    private MatchWorldRender() {
    }

    // ------------------------------------------------------- 缓存（给 GUI 层投影用）

    /** 上一帧的世界投影矩阵；没有渲染过世界时返回 {@code null}。 */
    @Nullable
    public static Matrix4f projection() {
        return haveFrame ? CACHED_PROJECTION : null;
    }

    /** 上一帧的视图矩阵（相机旋转的逆，不含平移）。 */
    @Nullable
    public static Matrix4f view() {
        return haveFrame ? CACHED_VIEW : null;
    }

    public static Vec3 cameraPos() {
        return cachedCameraPos;
    }

    public static boolean haveFrame() {
        return haveFrame;
    }

    // ------------------------------------------------------- 渲染

    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            return;
        }

        // 无论是否在对局中都要缓存 —— GUI 层靠它把点位投影到屏幕
        CACHED_PROJECTION.set(event.getProjectionMatrix());
        CACHED_VIEW.set(event.getModelViewMatrix());
        cachedCameraPos = event.getCamera().getPosition();
        haveFrame = true;

        if (!DominationClientState.active()) {
            return;
        }
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        Vec3 cameraPos = cachedCameraPos;

        // 相机空间：RenderLevelStageEvent 的 PoseStack 是单位矩阵，而 modelView 栈里只有
        // 「相机旋转的逆」（见 GameRenderer#renderLevel 传给 LevelRenderer 的那个 Matrix4f），
        // 相机平移并不在里面 —— 原版渲染实体时也是自己在 pose 里 translate(pos - cameraPos)。
        // 少这一步，所有标记都会被多推一个「相机位置」的量，直接飞出视野（据点全看不见）。
        pose.pushPose();
        pose.translate(-cameraPos.x, -cameraPos.y, -cameraPos.z);

        for (CapturePoint point : DominationClientState.points()) {
            Vec3 center = point.getCenter();
            double distance = cameraPos.distanceTo(center);
            if (distance > MAX_DISTANCE) {
                continue;
            }
            renderGroundMarker(level, pose, buffers, point, center, distance);
        }

        // F3+B：占领盒线框
        if (mc.getEntityRenderDispatcher().shouldRenderHitBoxes()) {
            VertexConsumer lines = buffers.getBuffer(RenderType.lines());
            for (CapturePoint point : DominationClientState.points()) {
                LevelRenderer.renderLineBox(pose, lines, point.getCaptureBox((int) ICON_RADIUS), 1.0F, 1.0F, 1.0F, 1.0F);
            }
        }
        buffers.endBatch(RenderType.lines());

        // F3 + 创造模式：从相机到各点的红色连线
        if (mc.getDebugOverlay().showDebugScreen() && mc.player != null && mc.player.isCreative()
                && !DominationClientState.points().isEmpty()) {
            VertexConsumer lines = buffers.getBuffer(RenderType.lines());
            for (CapturePoint point : DominationClientState.points()) {
                line(pose, lines, cameraPos, point.getCenter(), 1.0F, 0.0F, 0.0F);
            }
            buffers.endBatch(RenderType.lines());
        }

        // 倒地玩家名称标签（Sable 布娃娃隐藏了玩家实体，原版名牌事件不会再触发）
        DownedNameplateRenderer.render(event, pose, buffers,
                event.getPartialTick().getGameTimeDeltaPartialTick(false));

        buffers.endBatch();
        pose.popPose();
    }

    /** 地面色环（占领范围，争夺时呼吸）。 */
    private static void renderGroundMarker(ClientLevel level, PoseStack pose,
                                           MultiBufferSource.BufferSource buffers,
                                           CapturePoint point, Vec3 center, double distance) {
        MatchTeam current = point.getCurrentOwner();
        int color = DominationClientState.colorOf(current);
        float r = ((color >> 16) & 0xFF) / 255.0F;
        float g = ((color >> 8) & 0xFF) / 255.0F;
        float b = (color & 0xFF) / 255.0F;

        float pulse = 0.5F + 0.5F * Mth.sin((level.getGameTime() % 60) / 5.0F);
        float fade = (float) Mth.clamp((MAX_DISTANCE - distance) / FAR_FADE_SPAN, 0.0, 1.0);
        if (fade <= 0.02F) {
            return;
        }
        float breathe = point.isContested() ? 0.45F + 0.55F * pulse : 0.75F;

        // 地面色环：占领盒底面线框
        AABB box = point.getCaptureBox((int) ICON_RADIUS);
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        LevelRenderer.renderLineBox(pose, lines, new AABB(box.minX, center.y + 0.06, box.minZ,
                box.maxX, center.y + 0.06, box.maxZ), r, g, b, Mth.clamp(breathe * fade, 0.0F, 1.0F));
        buffers.endBatch(RenderType.lines());
    }

    private static void line(PoseStack pose, VertexConsumer vc, Vec3 from, Vec3 to,
                             float r, float g, float b) {
        vc.addVertex(pose.last().pose(), (float) from.x, (float) from.y, (float) from.z)
                .setColor(r, g, b, 1.0F).setNormal(0.0F, 1.0F, 0.0F);
        vc.addVertex(pose.last().pose(), (float) to.x, (float) to.y, (float) to.z)
                .setColor(r, g, b, 1.0F).setNormal(0.0F, 1.0F, 0.0F);
    }

    /** 点是否值得画（世界渲染与粒子共用）。 */
    public static boolean visible(@Nullable CapturePointBase point, Vec3 cameraPos) {
        return point != null && cameraPos.distanceTo(point.getCenter()) <= MAX_DISTANCE;
    }
}
