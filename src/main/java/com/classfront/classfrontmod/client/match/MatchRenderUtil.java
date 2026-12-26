package com.classfront.classfrontmod.client.match;

import com.classfront.classfrontmod.ClassFrontMod;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * 世界内标记的绘制工具：面向相机的公告板、竖直光柱、世界文字。
 *
 * <p><b>坐标系（踩过坑，务必读完）</b>：{@code RenderLevelStageEvent} 给的 PoseStack 是<b>单位矩阵</b>，
 * 但 {@code RenderSystem.getModelViewMatrix()} 里的视图矩阵<b>只含相机旋转的逆，不含相机平移</b>
 * —— {@code GameRenderer#renderLevel} 传给 {@code LevelRenderer} 的就是
 * {@code new Matrix4f().rotation(camera.rotation().conjugate())}，{@code LevelRenderer} 只是把它
 * 乘进 modelView 栈。原版渲染实体也是自己在 pose 里 {@code translate(pos - cameraPos)}。</p>
 *
 * <p>所以调用方必须先 {@code pose.translate(-cameraPos)}，本类所有方法才能直接收世界坐标。
 * 「面向相机」不能用 {@code camera.rotation()} 去凑四元数（那是给实体局部坐标系用的），
 * 而是直接在世界空间里算基向量，永远不会出现镜像/倒置。</p>
 */
public final class MatchRenderUtil {

    public static final ResourceLocation ICON_NEUTRAL = tex("misc/capturepoint");
    public static final ResourceLocation ICON_TEAM_A = tex("misc/bfalliesicon");
    public static final ResourceLocation ICON_TEAM_B = tex("misc/bfaxisicon");
    public static final ResourceLocation ICON_CONTESTED = tex("misc/capturepoint_overrun");
    public static final ResourceLocation ICON_AMMO = tex("misc/ammopoint");
    public static final ResourceLocation WHITE = tex("misc/white");

    private static ResourceLocation tex(String path) {
        return ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "textures/" + path + ".png");
    }

    /**
     * 世界内标记统一用 {@code entityTranslucent}：它<b>不剔除背面</b>（NO_CULL），
     * 所以四边形绕序写错也不会消失；同时带混合，alpha 淡出才真的有效果
     * （cutout 是 alpha test，顶点色里的 alpha 只在低于阈值时整块丢弃）。
     */
    public static RenderType translucent(ResourceLocation texture) {
        return RenderType.entityTranslucent(texture, false);
    }

    private MatchRenderUtil() {
    }

    // ---------------------------------------------------------------- 基向量

    /** 面向相机的正交基：right = 屏幕右，up = 屏幕上，toCam = 指向相机。 */
    private static void basis(Camera camera, Vec3 pos, Vector3f right, Vector3f up) {
        basis(camera, pos, right, up, new Vector3f());
    }

    /**
     * 面向相机的正交基。
     *
     * <p>三根轴满足右手系 {@code right × up = toCam}（已数值验证：相机位于 +X 时
     * right=(0,0,-1)、up=(0,1,0)、toCam=(1,0,0)）。注意这是<b>世界空间</b>的基——
     * 不能拿 {@code camera.rotation()} 去凑，那个四元数是给实体局部坐标系用的。</p>
     */
    public static void basis(Camera camera, Vec3 pos, Vector3f right, Vector3f up, Vector3f toCam) {
        toCam.set(
                (float) (camera.getPosition().x - pos.x),
                (float) (camera.getPosition().y - pos.y),
                (float) (camera.getPosition().z - pos.z));
        if (toCam.lengthSquared() < 1.0E-6F) {
            toCam.set(0.0F, 0.0F, 1.0F);
        }
        toCam.normalize();
        Vector3f worldUp = new Vector3f(0.0F, 1.0F, 0.0F);
        worldUp.cross(toCam, right);
        if (right.lengthSquared() < 1.0E-6F) {
            // 相机正对头顶：任取一个水平方向即可
            right.set(1.0F, 0.0F, 0.0F);
        }
        right.normalize();
        toCam.cross(right, up);
        up.normalize();
    }

    private static void vertex(VertexConsumer vc, Matrix4f matrix, Vector3f right, Vector3f up,
                               float ox, float oy, float u, float v, float r, float g, float b, float a) {
        vc.addVertex(matrix,
                        right.x * ox + up.x * oy,
                        right.y * ox + up.y * oy,
                        right.z * ox + up.z * oy)
                .setColor(r, g, b, a)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(0.0F, 1.0F, 0.0F);
    }

    // ---------------------------------------------------------------- 公告板

    /**
     * 画一个面向相机的方形图标。
     *
     * @param half  半边长（格）
     * @param argb  颜色（含 alpha）
     */
    public static void billboard(PoseStack pose, MultiBufferSource buffers, ResourceLocation texture,
                                 Camera camera, Vec3 pos, float half, int argb) {
        billboard(pose, buffers, texture, camera, pos, half, half, 0.0F, 0.0F, 1.0F, 1.0F, argb);
    }

    public static void billboard(PoseStack pose, MultiBufferSource buffers, ResourceLocation texture,
                                 Camera camera, Vec3 pos, float halfW, float halfH,
                                 float u0, float v0, float u1, float v1, int argb) {
        Vector3f right = new Vector3f();
        Vector3f up = new Vector3f();
        basis(camera, pos, right, up);

        float a = ((argb >>> 24) & 0xFF) / 255.0F;
        float r = ((argb >>> 16) & 0xFF) / 255.0F;
        float g = ((argb >>> 8) & 0xFF) / 255.0F;
        float b = (argb & 0xFF) / 255.0F;
        if (a <= 0.002F) {
            return;
        }

        VertexConsumer vc = buffers.getBuffer(translucent(texture));
        pose.pushPose();
        pose.translate(pos.x, pos.y, pos.z);
        Matrix4f matrix = pose.last().pose();
        // 左下 → 左上 → 右上 → 右下（本地 +Y 对应图像上方，所以 v 从 1 到 0）
        vertex(vc, matrix, right, up, -halfW, -halfH, u0, v1, r, g, b, a);
        vertex(vc, matrix, right, up, -halfW, halfH, u0, v0, r, g, b, a);
        vertex(vc, matrix, right, up, halfW, halfH, u1, v0, r, g, b, a);
        vertex(vc, matrix, right, up, halfW, -halfH, u1, v1, r, g, b, a);
        pose.popPose();
    }

    /**
     * 左对齐的进度条（世界内、面向相机）。
     *
     * <p>用 {@code ratio} 直接截断四边形宽度，而不是裁 UV —— 因为贴图是纯白 1×1 像素信息，
     * 裁 UV 只会把白图拉伸，看起来仍是满格。</p>
     */
    public static void bar(PoseStack pose, MultiBufferSource buffers, ResourceLocation texture,
                           Camera camera, Vec3 pos, float halfW, float halfH, float ratio, int argb) {
        float r0 = Math.max(0.0F, Math.min(1.0F, ratio));
        Vector3f right = new Vector3f();
        Vector3f up = new Vector3f();
        basis(camera, pos, right, up);

        float a = ((argb >>> 24) & 0xFF) / 255.0F;
        float r = ((argb >>> 16) & 0xFF) / 255.0F;
        float g = ((argb >>> 8) & 0xFF) / 255.0F;
        float b = (argb & 0xFF) / 255.0F;
        if (a <= 0.002F || r0 <= 0.0F) {
            return;
        }
        VertexConsumer vc = buffers.getBuffer(translucent(texture));
        pose.pushPose();
        pose.translate(pos.x, pos.y, pos.z);
        Matrix4f matrix = pose.last().pose();
        float x0 = -halfW;
        float x1 = -halfW + 2.0F * halfW * r0;
        vertex(vc, matrix, right, up, x0, -halfH, 0.0F, 1.0F, r, g, b, a);
        vertex(vc, matrix, right, up, x0, halfH, 0.0F, 0.0F, r, g, b, a);
        vertex(vc, matrix, right, up, x1, halfH, 1.0F, 0.0F, r, g, b, a);
        vertex(vc, matrix, right, up, x1, -halfH, 1.0F, 1.0F, r, g, b, a);
        pose.popPose();
    }

    // ---------------------------------------------------------------- 光柱

    /**
     * 从 {@code base} 向上画一根半透明光柱。
     *
     * <p>水平方向取「屏幕右」，竖直方向固定为世界 Y —— 这样无论相机怎么俯仰，
     * 光柱都是真正竖直的一条，而不是随视线倾斜的贴片。</p>
     */
    public static void beamQuad(PoseStack pose, MultiBufferSource buffers, Camera camera, Vec3 base,
                                float halfWidth, float height, int argb) {
        Vector3f right = new Vector3f();
        Vector3f up = new Vector3f();
        basis(camera, base, right, up);

        float a = ((argb >>> 24) & 0xFF) / 255.0F;
        float r = ((argb >>> 16) & 0xFF) / 255.0F;
        float g = ((argb >>> 8) & 0xFF) / 255.0F;
        float b = (argb & 0xFF) / 255.0F;
        if (a <= 0.002F) {
            return;
        }
        VertexConsumer vc = buffers.getBuffer(translucent(WHITE));
        pose.pushPose();
        pose.translate(base.x, base.y, base.z);
        Matrix4f matrix = pose.last().pose();
        float ux = right.x * halfWidth;
        float uz = right.z * halfWidth;
        // 左下 → 右下 → 右上 → 左上（从相机看是逆时针，避免被背面剔除）
        vertexWorld(vc, matrix, -ux, 0.0F, -uz, 0.0F, 1.0F, r, g, b, a);
        vertexWorld(vc, matrix, ux, 0.0F, uz, 1.0F, 1.0F, r, g, b, a);
        vertexWorld(vc, matrix, ux, height, uz, 1.0F, 0.0F, r, g, b, a);
        vertexWorld(vc, matrix, -ux, height, -uz, 0.0F, 0.0F, r, g, b, a);
        pose.popPose();
    }

    private static void vertexWorld(VertexConsumer vc, Matrix4f matrix, float x, float y, float z,
                                    float u, float v, float r, float g, float b, float a) {
        vc.addVertex(matrix, x, y, z)
                .setColor(r, g, b, a)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(0.0F, 1.0F, 0.0F);
    }

    // ---------------------------------------------------------------- 文字

    /** 世界内的一段文字（面向相机、水平居中于 {@code pos}）。 */
    public static void label(PoseStack pose, MultiBufferSource buffers, Font font, Component text,
                             Camera camera, Vec3 pos, float scale, int color) {
        Vector3f right = new Vector3f();
        Vector3f up = new Vector3f();
        Vector3f toCam = new Vector3f();
        basis(camera, pos, right, up, toCam);
        drawLabel(pose, buffers, font, text, right, up, toCam, pos, scale, color);
    }

    /**
     * 一段带黑边的文字。世界内的字太小，没描边在亮背景上根本读不出来。
     *
     * <p>做法是沿屏幕四向各偏移 1 <b>屏幕像素</b>画一遍黑字再画正文。偏移在<b>世界空间</b>
     * 沿 right/up 走，所以不管从哪个角度看，描边宽度都恒定，不会随视角被压扁。</p>
     *
     * <p><b>黑边必须先沿法线后退半像素</b>：否则 4 遍黑边和正文落在同一个深度上，
     * 深度测试会在像素级随机互相覆盖，字看起来就是糊的（这个坑踩过）。</p>
     *
     */
    public static void labelOutlined(PoseStack pose, MultiBufferSource buffers, Font font, Component text,
                                     Camera camera, Vec3 pos, float scale, int color) {
        Vector3f right = new Vector3f();
        Vector3f up = new Vector3f();
        Vector3f toCam = new Vector3f();
        basis(camera, pos, right, up, toCam);

        // 字体 1 像素 = scale 格
        double o = scale;
        int shadow = (color & 0x00FFFFFF) | 0xFF000000;
        // col2 = -toCam 是「远离相机」的方向，沿它退半步就把黑边压到正文之后
        double bd = scale * 0.5;
        double bx = -toCam.x * bd;
        double by = -toCam.y * bd;
        double bz = -toCam.z * bd;
        double[] dx = {o, -o, 0.0, 0.0};
        double[] dy = {0.0, 0.0, o, -o};
        for (int i = 0; i < 4; i++) {
            double ox = right.x * dx[i] + up.x * dy[i];
            double oy = right.y * dx[i] + up.y * dy[i];
            double oz = right.z * dx[i] + up.z * dy[i];
            drawLabel(pose, buffers, font, text, right, up, toCam,
                    pos.add(ox + bx, oy + by, oz + bz), scale, shadow);
        }
        drawLabel(pose, buffers, font, text, right, up, toCam, pos, scale, color);
    }

    private static void drawLabel(PoseStack pose, MultiBufferSource buffers, Font font, Component text,
                                  Vector3f right, Vector3f up, Vector3f toCam,
                                  Vec3 pos, float scale, int color) {
        // JOML 是【列主序】：矩阵的第 n 列 = 局部第 n 根轴在世界里的方向。
        // 之前按「行」填过一次，等于把矩阵转置了 —— 文字横向基向量直接退化成零向量，
        // 屏幕上只剩一条被压扁的白道子。这里用 setColumn 写死语义，杜绝再犯。
        //   col0 = 文字向右  → 屏幕右  right
        //   col1 = 文字向下  → 屏幕下  -up（字体坐标的 y 本来就是朝下的）
        //   col2 = 平面法线  → -toCam（必须和前两列正交，不能用 (0,0,1)，
        //         否则相机正东/正西看时会与 right 共线，矩阵奇异）
        float s = scale;
        Matrix4f local = new Matrix4f()
                .setColumn(0, new Vector4f(right.x * s, right.y * s, right.z * s, 0.0F))
                .setColumn(1, new Vector4f(-up.x * s, -up.y * s, -up.z * s, 0.0F))
                .setColumn(2, new Vector4f(-toCam.x, -toCam.y, -toCam.z, 0.0F))
                .setColumn(3, new Vector4f(0.0F, 0.0F, 0.0F, 1.0F));

        // 必须乘在 pose 上 —— 调用方的 pose 已经含 translate(-cameraPos)，
        // 这里若自己塞世界坐标就会漏掉那一步，文字会飞到极远处。
        pose.pushPose();
        pose.translate(pos.x, pos.y, pos.z);
        Matrix4f matrix = pose.last().pose().mul(local, new Matrix4f());
        float w = font.width(text);
        // 居中偏移必须取整：若落在半个字体像素上，字形整体偏半像素，NEAREST 采样又会糊
        float x = -Math.round(w / 2.0F);
        // 用 NORMAL（有深度测试）而不是 SEE_THROUGH —— 否则点名会透过整座山显示出来
        font.drawInBatch(text, x, -4.0F, color, false, matrix, buffers,
                Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
        pose.popPose();
    }
}
