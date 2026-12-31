package com.classfront.classfrontmod.client.match;

import com.classfront.classfrontmod.match.CinematicWaypoint;
import com.classfront.classfrontmod.match.ClientboundWarmupCinematicPacket;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.CameraType;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/**
 * 准备阶段（等待玩家）的电影式过场运镜。
 *
 * <ul>
 *   <li><b>相机路径</b>：服务端下发的路径点按顺序两两配对，每两个点组成一段运镜
 *       （从 A 匀速飞到 B，不加缓入缓出）；多段时上一段播完立刻硬切到下一段。每段
 *       {@value #TICKS_PER_SEGMENT} tick（10 秒）。</li>
 *   <li><b>跳过</b>：运镜期间单击鼠标左键可跳过动画（黑边合拢后交还相机）。</li>
 *   <li><b>电影黑边 + 标题</b>：屏幕上下各有黑色横条；中央主标题为地图名（大写、宽字距），
 *       下方副标题「占领」字号更小。入场展开黑边 + 淡入标题，最后一段末尾黑边合拢成全屏，
 *       在黑屏下交还相机，再拉开黑边露出玩家视角。</li>
 *   <li><b>相机接管</b>：与死亡镜头一样保持相机实体为本地玩家，由
 *       {@code Camera#setup} 的 TAIL 钩子（{@code DeathCinematicCameraMixin}）逐帧覆写
 *       位置 / 朝向，不会触发实体渲染异常。</li>
 *   <li><b>锁定输入</b>：运镜期间冻结移动 / 开火 / 交互；兵种选择屏推迟到过场结束后再弹。</li>
 * </ul>
 */
public final class WarmupCinematic {

    /** 每段运镜（两个路径点之间）的时长（tick）：10 秒。 */
    public static final int TICKS_PER_SEGMENT = 200;
    /** 黑边 / 标题入场 tick。 */
    private static final int IN_TICKS = 14;
    /** 最后多少 tick 把黑边合拢到全屏（盖住交还相机的那一下）。 */
    private static final int CLOSE_TICKS = 14;
    /** 交还相机后黑边拉开的 tick。 */
    private static final int REVEAL_TICKS = 26;
    /** 正常状态下黑边占屏幕高度的比例。 */
    private static final double BAR_FRACTION = 0.115D;

    private static final int PHASE_IDLE = 0;
    private static final int PHASE_PLAY = 1;
    private static final int PHASE_REVEAL = 2;

    private static int phase = PHASE_IDLE;
    private static int tick;
    private static int revealTick;
    /** 进入 reveal 阶段那一刻的黑边开合度（2 = 全黑），保证衔接连续。 */
    private static float revealStartOpen = 2.0F;
    private static int segments;
    private static String mapName = "";
    private static List<CinematicWaypoint> points = List.of();
    private static int lastSeg = -1;
    /** 上一 tick 左键是否按下（「单击跳过动画」的按下沿检测）。 */
    private static boolean skipPrevDown;

    // ---- 相机插值 ----
    private static Vec3 posPrev = Vec3.ZERO;
    private static Vec3 posCur = Vec3.ZERO;
    private static float yawPrev;
    private static float yawCur;
    private static float pitchPrev;
    private static float pitchCur;

    // ---- 黑边开合：0 = 无黑边，1 = 正常黑边，2 = 合拢成全屏 ----
    private static float openPrev;
    private static float openCur;

    // ---- 视图状态 ----
    private static boolean handHidden;
    private static boolean cameraTypeForced;
    @Nullable
    private static CameraType savedCameraType;

    private WarmupCinematic() {
    }

    /** 相机是否被接管（包含最后收黑阶段）。供相机 mixin / 视角抖动屏蔽使用。 */
    public static boolean active() {
        return phase == PHASE_PLAY;
    }

    /** 黑边 / 标题是否在显示（含相机交还后的拉开阶段）。 */
    public static boolean overlayActive() {
        return phase != PHASE_IDLE;
    }

    /** 是否要冻结玩家移动 / 开火 / 交互。 */
    public static boolean locksInput() {
        return phase == PHASE_PLAY;
    }

    /** 是否要推迟弹屏（兵种选择屏等）。 */
    public static boolean blocksScreen() {
        return phase != PHASE_IDLE;
    }

    // ------------------------------------------------------------------ 收包

    public static void onPacket(ClientboundWarmupCinematicPacket p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        List<CinematicWaypoint> pts = p.waypoints();
        if (pts == null || pts.size() < 2) {
            // 服务端要求收场（热身结束 / 中止）
            hardStop(mc);
            return;
        }
        int pairs = Math.min(pts.size() / 2, 64);
        points = pts;
        segments = pairs;
        mapName = p.mapName() == null ? "" : p.mapName();
        tick = 0;
        revealTick = 0;
        lastSeg = -1;
        openPrev = 0.0F;
        openCur = 0.0F;
        phase = PHASE_PLAY;
        CinematicWaypoint first = pts.get(0);
        posPrev = posCur = first.pos();
        yawPrev = yawCur = first.yaw();
        pitchPrev = pitchCur = first.pitch();
        skipPrevDown = mc.screen == null && mc.options.keyAttack.isDown();
        hideHandAndForceFirstPerson(mc);
    }

    /** 离开世界 / 对局结束等紧急收场：立刻清状态、恢复视图，不播揭示动画。 */
    public static void hardStop(@Nullable Minecraft mc) {
        phase = PHASE_IDLE;
        tick = 0;
        revealTick = 0;
        lastSeg = -1;
        openPrev = 0.0F;
        openCur = 0.0F;
        skipPrevDown = false;
        restoreView(mc);
    }

    public static void reset(@Nullable Minecraft mc) {
        hardStop(mc);
        points = List.of();
        segments = 0;
        mapName = "";
    }

    // ------------------------------------------------------------------ 每 tick

    public static void tick(Minecraft mc) {
        if (phase == PHASE_IDLE) {
            return;
        }
        LocalPlayer player = mc.player;
        if (mc.level == null || player == null) {
            hardStop(mc);
            return;
        }
        if (phase == PHASE_PLAY) {
            hideHandAndForceFirstPerson(mc);
            // 对局被中止（脱战 / 换存档）兜底：开局那一两个 tick 里客户端可能还没收到 warmup 状态，给点宽限
            if (tick > 20 && !DominationClientState.active()) {
                hardStop(mc);
                return;
            }
            int total = segments * TICKS_PER_SEGMENT;
            // 单击左键跳过动画：按下沿触发，跳过前几 tick 的误触（开局时手还按在扳机上）
            boolean attackDown = mc.screen == null && mc.options.keyAttack.isDown();
            if (attackDown && !skipPrevDown && tick >= 3) {
                requestSkip(mc, total);
                skipPrevDown = attackDown;
                return;
            }
            skipPrevDown = attackDown;
            if (tick >= total) {
                beginReveal(mc);
                return;
            }
            int seg = Math.min(segments - 1, tick / TICKS_PER_SEGMENT);
            int local = tick - seg * TICKS_PER_SEGMENT;
            // 匀速：全程线性插值，不做缓入缓出
            double s = Mth.clamp(local / (double) TICKS_PER_SEGMENT, 0.0, 1.0);
            CinematicWaypoint a = points.get(seg * 2);
            CinematicWaypoint b = points.get(seg * 2 + 1);
            Vec3 pos = a.pos().lerp(b.pos(), s);
            float yaw = a.yaw() + Mth.wrapDegrees(b.yaw() - a.yaw()) * (float) s;
            float pitch = Mth.lerp((float) s, a.pitch(), b.pitch());
            if (seg != lastSeg) {
                // 新一段运镜：硬切（prev 直接对齐到新起点，不做跨段插值）
                lastSeg = seg;
                posPrev = posCur = pos;
                yawPrev = yawCur = yaw;
                pitchPrev = pitchCur = pitch;
            } else {
                posPrev = posCur;
                yawPrev = yawCur;
                pitchPrev = pitchCur;
                posCur = pos;
                yawCur = yaw;
                pitchCur = pitch;
            }
            float open;
            if (tick < IN_TICKS) {
                open = (float) tick / IN_TICKS;
            } else if (tick >= total - CLOSE_TICKS) {
                open = 1.0F + (float) (tick - (total - CLOSE_TICKS)) / CLOSE_TICKS;
            } else {
                open = 1.0F;
            }
            openPrev = openCur;
            openCur = Mth.clamp(open, 0.0F, 2.0F);
            tick++;
            return;
        }
        // PHASE_REVEAL：相机已交还玩家，黑边从全屏拉开直到消失
        openPrev = openCur;
        revealTick++;
        float t = Mth.clamp(revealTick / (float) REVEAL_TICKS, 0.0F, 1.0F);
        openCur = revealStartOpen * (1.0F - (float) easeInOut(t));
        if (revealTick >= REVEAL_TICKS) {
            phase = PHASE_IDLE;
            openPrev = 0.0F;
            openCur = 0.0F;
            revealTick = 0;
            // 过场结束：把被推迟的兵种选择屏弹出来
            ClassSelectState.openDeferred();
        }
    }

    private static void beginReveal(Minecraft mc) {
        revealStartOpen = Mth.clamp(openCur, 0.0F, 2.0F);
        phase = PHASE_REVEAL;
        revealTick = 0;
        restoreView(mc);
    }

    /** 单击跳过：直接进入末尾的黑边合拢阶段（{@value #CLOSE_TICKS} tick），随后黑屏下交还相机。 */
    private static void requestSkip(Minecraft mc, int total) {
        if (tick >= total) {
            beginReveal(mc);
            return;
        }
        tick = Math.max(tick, total - CLOSE_TICKS);
    }

    // ---------------------------------------------------------------- 相机取样（供 Camera mixin）

    public static double[] cameraPosition(float partialTick) {
        float pt = Mth.clamp(partialTick, 0.0F, 1.0F);
        Vec3 p = posPrev.lerp(posCur, pt);
        return new double[]{p.x, p.y, p.z};
    }

    public static float cameraYaw(float partialTick) {
        return Mth.lerp(Mth.clamp(partialTick, 0.0F, 1.0F), yawPrev, yawCur);
    }

    public static float cameraPitch(float partialTick) {
        return Mth.lerp(Mth.clamp(partialTick, 0.0F, 1.0F), pitchPrev, pitchCur);
    }

    // ---------------------------------------------------------------- 渲染（GUI 层）

    public static void renderOverlay(GuiGraphics gfx, DeltaTracker delta) {
        if (phase == PHASE_IDLE) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) {
            return;
        }
        float pt = Mth.clamp(delta.getGameTimeDeltaPartialTick(false), 0.0F, 1.0F);
        float open = Mth.clamp(Mth.lerp(pt, openPrev, openCur), 0.0F, 2.0F);
        int w = gfx.guiWidth();
        int h = gfx.guiHeight();
        double base = Math.round(h * BAR_FRACTION);
        double barH = open <= 1.0F
                ? base * open
                : base + (h * 0.5 + 1.0 - base) * (open - 1.0F);
        int bh = (int) Math.round(barH);
        if (bh > 0) {
            gfx.fill(0, 0, w, bh, 0xFF000000);
            gfx.fill(0, h - bh, w, h, 0xFF000000);
        }
        // 标题：入场淡入、收黑时淡出；相机交还后的揭示阶段不再显示
        float titleAlpha = 0.0F;
        if (phase == PHASE_PLAY) {
            int total = segments * TICKS_PER_SEGMENT;
            int t = tick;
            if (t < IN_TICKS) {
                titleAlpha = t / (float) IN_TICKS;
            } else if (t >= total - CLOSE_TICKS) {
                titleAlpha = Math.max(0.0F, 1.0F - (t - (total - CLOSE_TICKS)) / (float) CLOSE_TICKS);
            } else {
                titleAlpha = 1.0F;
            }
        }
        if (titleAlpha > 0.01F && !mapName.isBlank()) {
            int alpha = Mth.clamp((int) (titleAlpha * 255.0F), 0, 255);
            drawTitle(gfx, mc.font, w, h, alpha);
        }
        // 右下角「单击跳过动画」：小白字慢呼吸闪烁；收黑（含跳过）期间淡出
        if (phase == PHASE_PLAY) {
            int total = segments * TICKS_PER_SEGMENT;
            float visible = Mth.clamp((total - tick) / (float) CLOSE_TICKS, 0.0F, 1.0F);
            if (visible > 0.01F) {
                drawSkipHint(gfx, mc.font, w, h, tick + pt, visible);
            }
        }
    }

    /** 右下角跳过提示：小号白字 + 慢呼吸（周期约 50 tick）。 */
    private static void drawSkipHint(GuiGraphics gfx, Font font, int w, int h, float t, float visible) {
        String hint = Component.translatable("classfrontmod.cinematic.skip").getString();
        if (hint == null || hint.isEmpty()) {
            return;
        }
        // 0.35 ~ 0.90 之间缓慢起伏
        float breath = 0.35F + 0.55F * (0.5F + 0.5F * (float) Math.sin(t * (Math.PI * 2.0 / 50.0)));
        int alpha = Mth.clamp((int) (breath * visible * 255.0F), 0, 255);
        if (alpha <= 2) {
            return;
        }
        int color = (alpha << 24) | 0x00F2F2F2;
        int x = w - font.width(hint) - 12;
        int y = h - 16;
        gfx.drawString(font, hint, x, y, color, true);
    }

    private static void drawTitle(GuiGraphics gfx, Font font, int w, int h, int alpha) {
        String title = mapName.toUpperCase(Locale.ROOT);
        String sub = Component.translatable("classfrontmod.cinematic.subtitle").getString();
        int titleColor = (alpha << 24) | 0xFFE8E8E8;
        int subColor = (alpha << 24) | 0xFFC2C2C2;
        float titleScale = Mth.clamp(h / 300.0F * 2.2F, 1.8F, 3.4F);
        float subScale = Math.max(1.1F, titleScale * 0.52F);
        int titleBlock = (int) (9.0F * titleScale);
        int subBlock = (int) (9.0F * subScale);
        int gap = 10;
        int y0 = h / 2 - (titleBlock + gap + subBlock) / 2;
        drawSpaced(gfx, font, title, w / 2, y0, titleColor, titleScale, 7);
        drawSpaced(gfx, font, sub, w / 2, y0 + titleBlock + gap, subColor, subScale, 3);
    }

    /** 居中、带字间距的文字（参考电影标题的宽字距排版）。 */
    private static void drawSpaced(GuiGraphics gfx, Font font, String text, int centerX, int y,
                                   int color, float scale, int spacing) {
        if (text == null || text.isEmpty()) {
            return;
        }
        int[] widths = new int[text.length()];
        int total = 0;
        for (int i = 0; i < text.length(); i++) {
            widths[i] = font.width(String.valueOf(text.charAt(i)));
            total += widths[i] + (i < text.length() - 1 ? spacing : 0);
        }
        PoseStack ps = gfx.pose();
        ps.pushPose();
        ps.translate(centerX - total * scale * 0.5F, y, 0.0F);
        ps.scale(scale, scale, 1.0F);
        float x = 0.0F;
        for (int i = 0; i < text.length(); i++) {
            String ch = String.valueOf(text.charAt(i));
            gfx.drawString(font, ch, Math.round(x), 0, color, false);
            x += widths[i] + spacing;
        }
        ps.popPose();
    }

    // ---------------------------------------------------------------- 视图恢复

    private static void hideHandAndForceFirstPerson(Minecraft mc) {
        mc.gameRenderer.setRenderHand(false);
        handHidden = true;
        if (mc.options.getCameraType() != CameraType.FIRST_PERSON) {
            if (!cameraTypeForced) {
                savedCameraType = mc.options.getCameraType();
                cameraTypeForced = true;
            }
            mc.options.setCameraType(CameraType.FIRST_PERSON);
        }
    }

    private static void restoreView(@Nullable Minecraft mc) {
        if (mc == null) {
            handHidden = false;
            cameraTypeForced = false;
            savedCameraType = null;
            return;
        }
        if (handHidden) {
            mc.gameRenderer.setRenderHand(true);
            handHidden = false;
        }
        if (cameraTypeForced) {
            mc.options.setCameraType(savedCameraType != null ? savedCameraType : CameraType.FIRST_PERSON);
            cameraTypeForced = false;
            savedCameraType = null;
        }
    }

    private static double easeInOut(double t) {
        t = Mth.clamp(t, 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }
}
