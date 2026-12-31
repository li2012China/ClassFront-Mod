package com.classfront.classfrontmod.client.match;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.match.CapturePoint;
import com.classfront.classfrontmod.match.MatchStage;
import com.classfront.classfrontmod.match.MatchTimer;
import com.classfront.classfrontmod.match.MatchTeam;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.List;

/**
 * 征服模式 HUD，对应 BlockFront 的 {@code sL} 五个组件：
 * 队伍名 / 阵营A分数条 / 占领点指示条 / 阵营B分数条 / 倒计时。
 *
 * <p>整体是一条居中的横条，底色半透明黑，跟右下角弹药面板同一种视觉语言。</p>
 */
public final class DominationHud {

    private static final int TOP = 8;
    private static final int PAD = 5;
    private static final int SP = 7;          // 组件之间的间距
    private static final int BAR_W = 64;
    /** 据点通报：顶部横条正下方（横条底边 y≈26）。 */
    private static final int ANNOUNCE_TOP = 30;
    private static final int HEIGHT_ANN = 14;
    private static final int BAR_H = 7;
    private static final int ICON = 11;       // 占领点图标边长
    private static final int GAP = 13;        // 图标间距（规格：11×11，间距 13）
    private static final int BG = 0x80000000;
    private static final int BORDER = 0x30FFFFFF;
    private static final int TRACK = 0x80202020;
    /** 最后 20 秒倒计时变红（换算成 ST，1 ST ≈ 1.05 秒）。 */
    private static final int WARNING_TICKS = MatchTimer.secondsToSt(20);

    private static final ResourceLocation ICON_TEAM_A =
            tex("textures/gui/hud/capturepoint/teama.png");
    private static final ResourceLocation ICON_TEAM_B =
            tex("textures/gui/hud/capturepoint/teamb.png");
    private static final ResourceLocation ICON_NEUTRAL =
            tex("textures/gui/hud/capturepoint/neutral.png");
    private static final ResourceLocation ICON_FLICKER =
            tex("textures/gui/hud/capturepoint/flicker.png");
    private static final ResourceLocation ICON_AMMO = tex("textures/misc/ammopoint.png");

    /** 世界标记最远画到多远（屏幕空间，超出就不画）。 */
    private static final double WORLD_MARKER_MAX_DISTANCE = 256.0;
    /** 比这更近时投影会失控（点几乎就在相机上），固定摆到屏幕中央偏上，保证「一直看得到」。 */
    private static final double WORLD_MARKER_MIN_DISTANCE = 1.5;

    /**
     * 世界图标的「越近越大」：这个距离处画 2 倍（22px），距离减半就放大一倍。
     *
     * <p>倍率<b>只取整数</b>（1×/2×/3×/4×）—— GUI 层是 NEAREST 采样，整数倍放大时
     * 每个纹素正好铺满同样多的屏幕像素，边缘是干净的方块；非整数倍立刻就糊了。
     * 文字不跟着缩放（字体一缩放就糊，保持 HUD 字号最清楚）。</p>
     */
    private static final double ICON_REF_DISTANCE = 24.0;
    private static final int ICON_MIN_TILES = 1;
    private static final int ICON_MAX_TILES = 4;

    private DominationHud() {
    }

    private static ResourceLocation tex(String path) {
        return ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, path);
    }

    public static void render(GuiGraphics gfx, DeltaTracker delta) {
        // 倒地 / 死亡转场整屏让位（过场运镜不走这里：它只隐藏常规 HUD 元素，仍要保留中下方动员字幕）
        if (DownedClientState.selfDowned() || DeathCinematic.active()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) {
            return;
        }
        boolean cinematic = WarmupCinematic.overlayActive();
        if (DominationClientState.active() && !cinematic) {
            renderWorldMarkers(gfx, mc, delta);
            renderBar(gfx, mc);
        }
        // 热身阶段：顶部 HUD 显示「正在等待玩家 (n/20)」（照 BF 的 PRE_GAME 状态行），
        // 取代旧的热身提示消息。正式开打后这条自动消失。
        if (DominationClientState.isWarmup() && !cinematic) {
            renderWarmupWaiting(gfx, mc);
        }
        if (!cinematic) {
            renderAnnounce(gfx, mc);
            // 击杀 / 助攻 / 爆头的 HUD 弹出提示（BF 的 popup message），画在准星左上方
            MatchPopups.render(gfx, mc);
            renderBanner(gfx, mc);
        }
        // 准备阶段战前动员字幕（屏幕中下方）：过场运镜期间也保留（黑边之内、屏幕中下方）
        com.classfront.classfrontmod.client.voice.RallySubtitleRenderer.render(gfx, mc);
    }

    // ---------------------------------------------------------------- 世界标记（屏幕空间）

    /**
     * 占领点的图标 / 进度条 / 点名 / 距离。
     *
     * <p><b>为什么画在屏幕空间而不是世界空间</b>：世界里的贴图和字体都是 NEAREST 采样，
     * 而世界坐标投影到屏幕后的位置是任意实数 —— 只要落点半像素，采样点就卡在纹素边界上，
     * 字就是糊的；而且固定世界尺寸会让贴脸时图标撑满屏幕、远处又看不见。
     * 挪到 GUI 层按屏幕坐标画，字体天生落在整数像素网格上（和 HUD 一样锐利），
     * 图标大小也恒定，离多远都在那儿。</p>
     *
     * <p>世界投影矩阵取自 {@link MatchWorldRender} 缓存的上一帧数据 —— GUI 阶段的
     * {@code RenderSystem} 已经换成正交投影，不能拿来投世界坐标。</p>
     */
    private static void renderWorldMarkers(GuiGraphics gfx, Minecraft mc, DeltaTracker delta) {
        if (mc.screen != null || !MatchWorldRender.haveFrame()) {
            return;
        }
        // 举枪/开镜时让出准星：据点标志全部在屏幕空间中绘制，会盖在机瞄与枪模上挡视野。
        if (com.classfront.classfrontmod.gun.client.GunClientState.aimProgress() > 0.12F) {
            return;
        }
        Matrix4f projection = MatchWorldRender.projection();
        Matrix4f view = MatchWorldRender.view();
        if (projection == null || view == null) {
            return;
        }
        Font font = mc.font;
        Vec3 camPos = MatchWorldRender.cameraPos();
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();

        // 近的优先：遮挡/重叠判断都以近点为先，避免远处图标挡住近处。
        List<CapturePoint> points = new java.util.ArrayList<>(DominationClientState.points());
        points.sort(java.util.Comparator.comparingDouble(p -> camPos.distanceToSqr(p.getCenter())));
        // 已占用的屏幕矩形（[x0,y0,x1,y1]）：重叠的远处图标让位，避免堆成一坨糊在准星上
        List<int[]> occupied = new java.util.ArrayList<>();

        for (CapturePoint point : points) {
            Vec3 center = point.getCenter();
            double distance = camPos.distanceTo(center);
            if (distance > WORLD_MARKER_MAX_DISTANCE || distance < WORLD_MARKER_MIN_DRAWDIST) {
                continue;
            }
            // 视线被地形/建筑挡住就不画（不再“全知”地透墙显示，也不抢在最上层）
            if (!hasLineOfSight(mc, camPos, center.add(0.0, 1.2, 0.0))) {
                continue;
            }
            float[] screen = project(center, camPos, projection, view);
            if (screen == null) {
                continue;   // 在相机背后
            }
            int cx;
            int cy;
            if (distance < WORLD_MARKER_MIN_DISTANCE) {
                // 几乎站在点正中心：投影会失控，固定摆到屏幕中央偏上
                cx = sw / 2;
                cy = sh / 2 - 30;
            } else {
                cx = Math.round(screen[0]);
                cy = Math.round(screen[1]);
                if (cx < -60 || cy < -60 || cx > sw + 60 || cy > sh + 60) {
                    continue;
                }
            }
            int tiles = iconTiles(distance);
            int size = tiles * ICON;
            int x = cx - size / 2;
            int y = cy - size - 4;
            int[] rect = markerRect(x, y, size, tiles);
            // 与已画标志重叠：整体向上让一格，仍重叠就跳过（远处让近处）
            boolean overlap = true;
            for (int attempt = 0; attempt < 3 && overlap; attempt++) {
                overlap = false;
                for (int[] r : occupied) {
                    if (rect[0] < r[2] && rect[2] > r[0] && rect[1] < r[3] && rect[3] > r[1]) {
                        overlap = true;
                        break;
                    }
                }
                if (overlap && attempt < 2) {
                    int shift = (rect[3] - rect[1]) + 2;
                    y -= shift;
                    rect = markerRect(x, y, size, tiles);
                }
            }
            if (overlap) {
                continue;
            }
            occupied.add(rect);
            drawWorldMarker(gfx, font, point, cx, y, size, tiles, distance);
        }

        for (var ammo : DominationClientState.ammoPoints()) {
            Vec3 center = ammo.getCenter();
            if (camPos.distanceTo(center) > WORLD_MARKER_MAX_DISTANCE) {
                continue;
            }
            if (!hasLineOfSight(mc, camPos, center.add(0.0, 0.8, 0.0))) {
                continue;
            }
            float[] screen = project(center, camPos, projection, view);
            if (screen == null) {
                continue;
            }
            int cx = Math.round(screen[0]);
            int cy = Math.round(screen[1]);
            if (cx < 0 || cy < 0 || cx > sw || cy > sh) {
                continue;
            }
            gfx.blit(ICON_AMMO, cx - 5, cy - 16, 0.0F, 0.0F, 10, 10, 10, 10);
        }
    }

    /** 据点图标在屏幕上的占位矩形（含进度条与距离文字），用于重叠避让。 */
    private static int[] markerRect(int x, int y, int size, int tiles) {
        int bh = Math.max(2, tiles);
        int by = y + size + 1;
        return new int[]{x - 2, y - 2, x + size + 2, by + bh + 11};
    }

    /** 从相机到目标点做一次方块碰撞射线检测；被挡住返回 false。 */
    private static boolean hasLineOfSight(Minecraft mc, Vec3 from, Vec3 to) {
        if (mc.level == null) {
            return true;
        }
        net.minecraft.world.phys.BlockHitResult hit = mc.level.clip(new net.minecraft.world.level.ClipContext(
                from, to, net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS) {
            return true;
        }
        double hitDist = hit.getLocation().distanceToSqr(from);
        double targetDist = to.distanceToSqr(from);
        // 命中点几乎就在目标处（比如目标贴墙）时仍算可见
        return hitDist >= targetDist - 1.0;
    }

    /** 距离下限：站在点旁边时不再糊一个大图标在脸上。 */
    private static final double WORLD_MARKER_MIN_DRAWDIST = 5.0;

    /** 世界坐标 → GUI 像素坐标；在相机背后返回 {@code null}。 */
    @Nullable
    private static float[] project(Vec3 world, Vec3 camPos, Matrix4f projection, Matrix4f view) {
        Vector4f clip = new Vector4f(
                (float) (world.x - camPos.x), (float) (world.y - camPos.y),
                (float) (world.z - camPos.z), 1.0F);
        new Matrix4f(projection).mul(view).transform(clip);
        if (clip.w <= 1.0E-4F) {
            return null;
        }
        Window window = Minecraft.getInstance().getWindow();
        float scale = (float) Math.max(1.0, window.getGuiScale());
        float px = (clip.x / clip.w * 0.5F + 0.5F) * window.getWidth();
        float py = (0.5F - clip.y / clip.w * 0.5F) * window.getHeight();
        return new float[]{px / scale, py / scale};
    }

    private static void drawWorldMarker(GuiGraphics gfx, Font font, CapturePoint point,
                                        int cx, int y, int size, int tiles, double distance) {
        MatchTeam owner = point.getOwner();
        ResourceLocation icon = owner == null ? ICON_NEUTRAL
                : (owner.isTeamA() ? ICON_TEAM_A : ICON_TEAM_B);
        int x = cx - size / 2;

        // 整数倍缩放：translate 到目标位置后 scale(tiles)，再按 1:1 画 —— 位置精确、边缘锐利
        PoseStack pose = gfx.pose();
        pose.pushPose();
        pose.translate(x, y, 0.0F);
        pose.scale(tiles, tiles, 1.0F);
        gfx.blit(icon, 0, 0, 0.0F, 0.0F, ICON, ICON, ICON, ICON);
        // 争夺中叠一层闪烁
        if (point.isContested()) {
            float pulse = 0.45F + 0.55F * (0.5F + 0.5F * Mth.sin(
                    (System.currentTimeMillis() % 800) / 800.0F * Mth.TWO_PI));
            gfx.setColor(1.0F, 1.0F, 1.0F, pulse);
            gfx.blit(ICON_FLICKER, 0, 0, 0.0F, 0.0F, ICON, ICON, ICON, ICON);
            gfx.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        }
        pose.popPose();

        // 据点字母画在图标正中间（白字+阴影，跟顶部 HUD 图标一致）
        String title = point.title == null ? "" : point.title;
        int tw = font.width(title);
        gfx.drawString(font, title, cx - tw / 2, y + (size - font.lineHeight) / 2 + 1,
                0xFFFFFFFF, true);

        // 进度条：谁在推就用谁的颜色（粗细跟着图标放大，远处也不会细到看不见）
        int by = y + size + 1;
        int bh = Math.max(2, tiles);
        gfx.fill(x, by, x + size, by + bh, TRACK);
        float ratio = point.progressRatio(12);
        if (ratio > 0.0F) {
            gfx.fill(x, by, x + Math.max(1, Math.round(size * ratio)), by + bh,
                    0xFF000000 | DominationClientState.colorOf(point.getCurrentOwner()));
        }

        // 距离（图标下方）—— 字号恒定，GUI 层字体天然清晰
        String dist = String.format("%.0fm", distance);
        gfx.drawString(font, dist, cx - font.width(dist) / 2, by + bh + 2, 0xFFFFFFFF, true);
    }

    /** 该距离下图标放大几倍（整数，1..4）。 */
    private static int iconTiles(double distance) {
        double d = Math.max(2.0, distance);
        double ideal = ICON * 2.0 * ICON_REF_DISTANCE / d;
        return Mth.clamp((int) Math.round(ideal / ICON), ICON_MIN_TILES, ICON_MAX_TILES);
    }

    // ---------------------------------------------------------------- 横条

    private static void renderBar(GuiGraphics gfx, Minecraft mc) {
        Font font = mc.font;
        int sw = mc.getWindow().getGuiScaledWidth();
        List<CapturePoint> points = DominationClientState.points();

        Component name = DominationClientState.myTeam() == null
                ? Component.translatable("classfrontmod.match.spectator")
                : DominationClientState.myTeam().display();
        int nameW = font.width(name);
        int iconsW = points.isEmpty() ? 0 : (points.size() - 1) * GAP + ICON;
        int timerW = font.width(DominationClientState.timerText());

        int total = nameW + SP + BAR_W + SP + iconsW + SP + BAR_W + SP + timerW;
        int x = Math.max(PAD, (sw - total) / 2);
        int y = TOP;

        gfx.fill(x - PAD, y - PAD, x + total + PAD, y + ICON + 2 + PAD, BG);
        gfx.fill(x - PAD, y - PAD, x + total + PAD, y - PAD + 1, BORDER);
        gfx.fill(x - PAD, y + ICON + 1 + PAD, x + total + PAD, y + ICON + 2 + PAD, BORDER);

        int cursor = x;
        // ① 队伍名
        gfx.drawString(font, name, cursor, y + 1, DominationClientState.myTeam() == null
                ? 0xFFCCCCCC : (0xFF000000 | DominationClientState.myTeam().getTextColor()), false);
        cursor += nameW + SP;

        // ② 阵营A 分数条（从左往右填）
        drawScoreBar(gfx, font, cursor, y + 1, BAR_W, BAR_H, DominationClientState.teamA(),
                DominationClientState.scoreA(), DominationClientState.scoreLimit(), false);
        cursor += BAR_W + SP;

        // ③ 占领点指示条
        if (!points.isEmpty()) {
            for (int i = 0; i < points.size(); i++) {
                drawPointIcon(gfx, font, points.get(i), cursor + i * GAP, y);
            }
            cursor += iconsW + SP;
        }

        // ④ 阵营B 分数条（从右往左填，跟 A 对称）
        drawScoreBar(gfx, font, cursor, y + 1, BAR_W, BAR_H, DominationClientState.teamB(),
                DominationClientState.scoreB(), DominationClientState.scoreLimit(), true);
        cursor += BAR_W + SP;

        // ⑤ 倒计时
        boolean warning = DominationClientState.remainingTicks() > 0
                && DominationClientState.remainingTicks() <= WARNING_TICKS;
        gfx.drawString(font, DominationClientState.timerText(), cursor, y + 1,
                warning ? 0xFFFF6666 : 0xFFFFFFFF, false);
    }

    private static void drawScoreBar(GuiGraphics gfx, Font font, int x, int y, int w, int h,
                                     MatchTeam team, int score, int limit, boolean fromRight) {
        gfx.fill(x, y, x + w, y + h, TRACK);
        int filled = limit <= 0 ? 0 : Math.round(w * Mth.clamp(score / (float) limit, 0.0F, 1.0F));
        int colour = 0xFF000000 | team.getColor();
        if (fromRight) {
            gfx.fill(x + w - filled, y, x + w, y + h, colour);
        } else {
            gfx.fill(x, y, x + filled, y + h, colour);
        }
        // 描边
        gfx.fill(x, y, x + w, y + 1, BORDER);
        gfx.fill(x, y + h - 1, x + w, y + h, BORDER);

        String text = String.valueOf(score);
        gfx.drawString(font, text, x + (w - font.width(text)) / 2, y, 0xFFFFFFFF, true);
    }

    /** 单个占领点：归属图标（中心带据点字母）+ 下方进度条（争夺中叠加闪烁层）。 */
    private static void drawPointIcon(GuiGraphics gfx, Font font, CapturePoint point, int x, int y) {
        MatchTeam owner = point.getOwner();
        ResourceLocation icon = owner == null ? ICON_NEUTRAL
                : (owner.isTeamA() ? ICON_TEAM_A : ICON_TEAM_B);
        gfx.blit(icon, x, y, 0.0F, 0.0F, ICON, ICON, ICON, ICON);
        if (point.isContested()) {
            float pulse = 0.45F + 0.55F * (0.5F + 0.5F * Mth.sin((System.currentTimeMillis() % 1000) / 1000.0F * Mth.TWO_PI));
            gfx.setColor(1.0F, 1.0F, 1.0F, pulse);
            gfx.blit(ICON_FLICKER, x, y, 0.0F, 0.0F, ICON, ICON, ICON, ICON);
            gfx.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        }
        // 据点字母居中在图标内（原来只有纯色底、没有字母）
        String title = point.title == null ? "" : point.title;
        int tw = font.width(title);
        gfx.drawString(font, title, x + (ICON - tw) / 2, y + (ICON - font.lineHeight) / 2 + 1,
                0xFFFFFFFF, true);

        // 进度条：谁在推就用谁的颜色
        MatchTeam current = point.getCurrentOwner();
        float ratio = point.progressRatio(12);
        int by = y + ICON + 1;
        gfx.fill(x, by, x + ICON, by + 2, TRACK);
        if (ratio > 0.0F) {
            gfx.fill(x, by, x + Math.max(1, Math.round(ICON * ratio)), by + 2,
                    0xFF000000 | DominationClientState.colorOf(current));
        }
    }

    // ---------------------------------------------------------------- 据点通报（顶部居中）

    /**
     * 「据点被夺 / 占领」的结果性通报，占屏幕顶部居中那块（HUD 横条正下方）。
     *
     * <p>为什么和击杀提示分开：击杀反馈要跟着视线走（准星左上方），而据点得失是<b>要看一眼结果</b>的
     * 大事，摆顶部居中才显眼 —— 两者各占各的位置，不会互相顶掉。</p>
     */
    private static void renderAnnounce(GuiGraphics gfx, Minecraft mc) {
        Component text = DominationClientState.announceComponent();
        if (text == null) {
            return;
        }
        float alpha = DominationClientState.announceAlpha();
        if (alpha <= 0.02F) {
            return;
        }
        Font font = mc.font;
        int sw = mc.getWindow().getGuiScaledWidth();
        int w = font.width(text) + PAD * 2 + 2;
        int x = (sw - w) / 2;
        int y = ANNOUNCE_TOP;
        int a = (int) (alpha * 255.0F);
        gfx.fill(x, y, x + w, y + HEIGHT_ANN, ((int) (a * 0.55F) << 24) | 0x000000);
        gfx.fill(x, y, x + w, y + 1, (a << 24) | 0x40FFFFFF);
        gfx.fill(x, y + HEIGHT_ANN - 1, x + w, y + HEIGHT_ANN, (a << 24) | 0x40FFFFFF);
        gfx.drawCenteredString(font, text, x + w / 2, y + 3, (a << 24) | DominationClientState.announceColor());
    }

    // ---------------------------------------------------------------- 热身等待（顶部居中）

    /**
     * 热身阶段顶部居中的「正在等待玩家 (n/20)」状态行（照 BF 的 PRE_GAME match_status）。
     *
     * <p>和据点通报共用顶部那块位置，但热身期不会发生占领，两者不会打架；
     * 这条是常驻的（不淡入淡出），开打瞬间消失。</p>
     */
    private static void renderWarmupWaiting(GuiGraphics gfx, Minecraft mc) {
        Component text = Component.translatable("classfrontmod.match.warmup.waiting",
                DominationClientState.waitingPlayers(), DominationClientState.MATCH_MAX_PLAYERS);
        Font font = mc.font;
        int sw = mc.getWindow().getGuiScaledWidth();
        int w = font.width(text) + PAD * 2 + 2;
        int x = (sw - w) / 2;
        int y = ANNOUNCE_TOP;
        gfx.fill(x, y, x + w, y + HEIGHT_ANN, ((int) (0.55F * 255.0F) << 24) | 0x000000);
        gfx.fill(x, y, x + w, y + 1, (int) (0.25F * 255.0F) << 24 | 0x40FFFFFF);
        gfx.fill(x, y + HEIGHT_ANN - 1, x + w, y + HEIGHT_ANN, (int) (0.25F * 255.0F) << 24 | 0x40FFFFFF);
        gfx.drawCenteredString(font, text, x + w / 2, y + 3, 0xFFFFFFFF);
    }

    // ---------------------------------------------------------------- 横幅

    private static void renderBanner(GuiGraphics gfx, Minecraft mc) {
        Component text = DominationClientState.bannerComponent();
        if (text == null) {
            return;
        }
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();
        int alpha = (int) (DominationClientState.bannerAlpha() * 255.0F);
        if (alpha <= 3) {
            return;
        }
        Font font = mc.font;
        PoseStack pose = gfx.pose();
        pose.pushPose();
        pose.translate(sw / 2.0F, sh * 0.20F, 0.0F);
        pose.scale(2.0F, 2.0F, 1.0F);
        gfx.drawCenteredString(font, text, 0, 0, (alpha << 24) | 0xFFFFFF);
        pose.popPose();
    }

    /** 供世界渲染复用：某队伍的颜色（0xRRGGBB）。 */
    public static int teamColor(@Nullable MatchTeam team) {
        return DominationClientState.colorOf(team);
    }

    /** 当前是否处于正式对局（用于决定要不要画世界标记）。 */
    public static boolean inMatch() {
        return DominationClientState.active() && !MatchStage.ID_NONE.equals(DominationClientState.stage());
    }
}
