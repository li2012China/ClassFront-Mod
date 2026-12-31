package com.classfront.classfrontmod.client.match;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.match.ClientboundDeathCamPacket;
import net.minecraft.client.CameraType;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 彻底死亡镜头：从尸体头部视角出发，沿一条平滑的<b>抛物线弧</b>直接飞到本次重生点的
 * 新玩家视角（不再有「抬高 → 悬停俯视 → 下降」的分段），镜头就位后在黑屏下请求重生并交还视角。
 *
 * <p>实现要点：</p>
 * <ul>
 *   <li><b>相机实体始终保持为本地玩家</b>：相机位置 / 旋转由 {@code Camera#setup} 的 TAIL
 *       钩子（{@code DeathCinematicCameraMixin}）逐帧覆写。之前把相机切到一个不加入世界的
 *       标记实体，会导致转场期间实体渲染异常（整个世界看不到任何实体）；保持玩家为相机实体后，
 *       渲染管线和倒地时完全一致。</li>
 *   <li><b>逐帧插值</b>：每 tick 记录 {@code prev → cur} 的位置与角度，由相机按 partialTick 插值，
 *       不是 20Hz 硬跳；角度用连续值避免 ±360° 甩头。</li>
 *   <li><b>隐藏第一人称手持 / 死亡歪斜</b>：{@code setRenderHand(false)} 关掉手持渲染；
 *       {@code DeathCamGameRendererMixin} 取消死亡时的受击 / 死亡视角倾斜。</li>
 *   <li><b>保持黑白滤镜</b>：{@link DownedScreenFilter} 在 {@link #active()} 期间继续挂载。</li>
 *   <li><b>无缝返回出生点</b>：弧线末端渐黑，黑屏下请求重生并等出生点区块就绪，对齐朝向后再
 *       交还视角（相机实体一直是玩家，无需切换实体），最后淡入；原版「加载地形中」界面在渲染前
 *       被清掉，不会闪一下。</li>
 * </ul>
 */
public final class DeathCinematic {

    /** 路径总时长下限（tick）。 */
    private static final int MIN_DURATION = 70;
    /** 死亡后原地停留（不立即开始转场）的 tick：1 秒。 */
    public static final int WAIT_TICKS = 20;
    /** 淘汰者卡片从屏幕底部滑出的 tick。 */
    private static final int CARD_SLIDE_TICKS = 12;
    /** 路径最后多少 tick 渐黑（盖住重生 / 区块装载 / 视角交还）。 */
    private static final int FADE_OUT_TICKS = 12;
    /** 交还相机后淡入的 tick 数。 */
    private static final int FADE_IN_TICKS = 12;
    /** 镜头到达出生点后，等新玩家与区块就绪的最长 tick。 */
    private static final int ARRIVAL_TIMEOUT = 120;
    /** 抛物线中段额外下俯量（度）。 */
    private static final float ARC_PITCH_DIP = 11.0F;

    private static boolean active;
    private static int tick;
    private static int duration = 100;
    private static boolean respawnSent;
    private static int arrivedTicks;

    // ---- 相机插值：上一 tick / 本 tick 的位置与角度（交给 Camera 按 partialTick 插值） ----
    private static Vec3 posPrev = Vec3.ZERO;
    private static Vec3 posCur = Vec3.ZERO;
    private static float yawPrev;
    private static float yawCur;
    private static float pitchPrev;
    private static float pitchCur;

    // ---- 路径参数 ----
    private static Vec3 startPos = Vec3.ZERO;
    private static float startYaw;
    private static float startPitch;
    private static Vec3 corpsePos = Vec3.ZERO;
    private static Vec3 spawnFeet = Vec3.ZERO;
    private static Vec3 spawnEye = Vec3.ZERO;
    private static float spawnYawCont;
    /** 抛物线拱高（格）。 */
    private static double arcHeight;
    private static boolean farSpawn;
    private static double safeRadius;

    // ---- 黑场 ----
    private static float fadePrev;
    private static float fadeCur;
    private static int fadeInTicks;

    // ---- 淘汰者卡片（淘汰你的那个人） ----
    private static String cardName = "";
    private static String cardUuid = "";
    private static int cardKills;
    private static int cardDeaths;
    /** 卡片滑出进度（0 = 屏幕外，1 = 就位）。 */
    private static float cardPrev;
    private static float cardCur;

    // ---- 视图状态 ----
    private static boolean handHidden;
    private static boolean cameraTypeForced;
    @Nullable
    private static CameraType savedCameraType;

    private DeathCinematic() {
    }

    public static boolean active() {
        return active;
    }

    /** 收到服务端死亡镜头参数：从当前视角开始沿抛物线飞向出生点。 */
    public static void start(ClientboundDeathCamPacket p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        active = true;
        tick = 0;
        respawnSent = false;
        arrivedTicks = 0;
        duration = Math.max(MIN_DURATION, p.durationTicks());
        corpsePos = p.corpse();
        cardName = p.killerName() == null ? "" : p.killerName();
        cardUuid = p.killerUuid() == null ? "" : p.killerUuid();
        cardKills = Math.max(0, p.kills());
        cardDeaths = Math.max(0, p.deaths());
        cardPrev = cardCur = 0.0F;
        spawnFeet = p.spawn();
        spawnEye = spawnFeet.add(0.0, 1.62, 0.0);
        float spawnYawRaw = p.spawnYaw();

        // 起点用当前渲染中的相机值（倒地时已贴在布娃娃头部），与上一帧画面完全一致
        var camera = mc.gameRenderer.getMainCamera();
        Vec3 camPos = camera.getPosition();
        float yaw = camera.getYRot();
        float pitch = camera.getXRot();
        startPos = camPos;
        startYaw = yaw;
        startPitch = pitch;

        // 角度用连续值推进（避免相位切换时 ±360° 插值甩头）
        spawnYawCont = startYaw + Mth.wrapDegrees(spawnYawRaw - startYaw);

        double dx = spawnEye.x - startPos.x;
        double dz = spawnEye.z - startPos.z;
        double hd = Math.hypot(dx, dz);
        // 抛物线拱高：距离越远拱得越高，近处保持轻微弧线；垂直高差也计入一点
        arcHeight = Mth.clamp(2.5 + hd * 0.16 + Math.max(0.0, spawnEye.y - startPos.y) * 0.4, 3.0, 24.0);

        posPrev = camPos;
        posCur = camPos;
        yawPrev = yawCur = startYaw;
        pitchPrev = pitchCur = startPitch;
        fadePrev = fadeCur = 0.0F;
        fadeInTicks = 0;

        // 出生点是否超出客户端已加载的区块范围（超出时提前渐黑，避免镜头飞进虚空）
        safeRadius = Math.max(48.0, (mc.options.getEffectiveRenderDistance() - 3) * 16.0);
        farSpawn = hd > safeRadius - 8.0;

        mc.gameRenderer.setRenderHand(false);
        handHidden = true;
        ensureFirstPerson(mc);
    }

    /** 每客户端 tick 调用（镜头激活中推进路径；结束后继续跑淡入）。 */
    public static void tick(Minecraft mc) {
        if (!active) {
            tickFadeIn();
            return;
        }
        LocalPlayer player = mc.player;
        if (mc.level == null || player == null) {
            reset(mc);
            return;
        }
        // 原版重生时会无条件弹出「加载地形中」界面（ReceivingLevelScreen）：在渲染前的
        // 这个 tick 里直接清掉，避免黑屏/转场期间闪一下屏幕。
        if (mc.screen instanceof ReceivingLevelScreen) {
            mc.setScreen(null);
        }
        // 持续压制：隐藏第一人称手/枪、强制第一人称（防止 Sable 结束布娃娃相机时切回第三人称）
        mc.gameRenderer.setRenderHand(false);
        handHidden = true;
        ensureFirstPerson(mc);

        // ---- 开场等待：死亡后先原地停留 1 秒（相机定格在尸体头部），不渐黑、不出卡片、不转场 ----
        if (tick < WAIT_TICKS) {
            posPrev = posCur;
            yawPrev = yawCur;
            pitchPrev = pitchCur;
            posCur = startPos;
            yawCur = startYaw;
            pitchCur = startPitch;
            fadePrev = fadeCur;
            fadeCur = 0.0F;
            cardPrev = cardCur;
            cardCur = 0.0F;
            tick++;
            return;
        }
        int pathTick = tick - WAIT_TICKS;

        double u = Mth.clamp(pathTick / (double) duration, 0.0, 1.0);
        // 沿抛物线弧飞行：水平方向缓入缓出，竖直方向叠加 4·s·(1-s)·H 的拱形
        double s = easeInOut(u);
        Vec3 pos = startPos.lerp(spawnEye, s).add(0.0, arcHeight * 4.0 * s * (1.0 - s), 0.0);
        float yaw = startYaw + (spawnYawCont - startYaw) * (float) s;
        float pitch = Mth.lerp((float) s, startPitch, 0.0F)
                + (float) (ARC_PITCH_DIP * Math.sin(Math.PI * s));

        posPrev = posCur;
        yawPrev = yawCur;
        pitchPrev = pitchCur;
        posCur = pos;
        yawCur = yaw;
        pitchCur = pitch;

        fadePrev = fadeCur;
        fadeCur = computeFade(pos, u);

        // 淘汰者卡片：等待结束后从屏幕底部滑出，一直停留到转场结束（stop）
        cardPrev = cardCur;
        cardCur = Mth.clamp((pathTick + 1) / (float) CARD_SLIDE_TICKS, 0.0F, 1.0F);

        // 重生已发出（远处出生点的黑屏飞行阶段）：新玩家已就位，冻住输入与视角，防止乱跑/转鼠标
        if (respawnSent && player.isAlive() && !player.isDeadOrDying()) {
            alignPlayer(player);
        }

        boolean atEnd = pathTick >= duration;
        if (!atEnd) {
            tick++;
            // 黑屏后即可请求重生（近处出生点是在镜头飞完时才全黑；远处出生点是提前渐黑时）
            if (!respawnSent && fadeCur >= 0.999F) {
                sendRespawn(mc);
            }
            return;
        }

        // ---- 镜头已到出生点（黑屏）：等新玩家就位 + 出生点区块编译好，再交还视角 ----
        if (!respawnSent) {
            sendRespawn(mc);
        }
        arrivedTicks++;
        boolean alive = player.isAlive() && !player.isDeadOrDying();
        if (alive) {
            // 把新玩家姿态对齐到镜头终态（防止这期间鼠标转动/移动导致交还时跳变）
            alignPlayer(player);
            boolean near = player.position().distanceToSqr(spawnFeet) < 1.0D;
            boolean compiled = mc.levelRenderer.isSectionCompiled(player.blockPosition());
            if ((near && compiled && arrivedTicks >= 2) || arrivedTicks > ARRIVAL_TIMEOUT) {
                stop(mc);
            }
        } else if (arrivedTicks == 40 && mc.getConnection() != null) {
            // 重生包丢了：重发一次
            mc.getConnection().send(new ServerboundClientCommandPacket(
                    ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
        } else if (arrivedTicks > ARRIVAL_TIMEOUT) {
            stop(mc);
        }
    }

    // ---------------------------------------------------------------- 相机取样（供 Camera mixin）

    /** 当前帧的相机世界坐标（按 partialTick 在上一 tick / 本 tick 之间插值）。 */
    public static double[] cameraPosition(float partialTick) {
        Vec3 p = posPrev.lerp(posCur, partialTick);
        return new double[]{p.x, p.y, p.z};
    }

    public static float cameraYaw(float partialTick) {
        return Mth.lerp(partialTick, yawPrev, yawCur);
    }

    public static float cameraPitch(float partialTick) {
        return Mth.lerp(partialTick, pitchPrev, pitchCur);
    }

    // ---------------------------------------------------------------- 淘汰者卡片状态

    /** 卡片是否在显示：等待 1 秒结束后滑出，一直保留到转场结束（{@link #stop}）。 */
    public static boolean cardVisible() {
        return active && (cardCur > 0.001F || cardPrev > 0.001F);
    }

    /** 卡片滑出进度（0 = 在屏幕底部之外，1 = 完全就位；按 partialTick 插值）。 */
    public static float cardSlide(float partialTick) {
        return Mth.clamp(Mth.lerp(partialTick, cardPrev, cardCur), 0.0F, 1.0F);
    }

    public static String cardName() {
        return cardName;
    }

    /** 淘汰者 UUID 字符串（空串 = 无）。 */
    public static String cardUuid() {
        return cardUuid;
    }

    public static int cardKills() {
        return cardKills;
    }

    public static int cardDeaths() {
        return cardDeaths;
    }

    // ---------------------------------------------------------------- 淡入淡出

    /** 淡入阶段：镜头结束后每 tick 递减黑幕。 */
    private static void tickFadeIn() {
        if (fadeInTicks > 0) {
            fadePrev = fadeCur;
            fadeInTicks--;
            fadeCur = fadeInTicks <= 0 ? 0.0F : smooth(fadeInTicks / (float) FADE_IN_TICKS);
        } else if (fadeCur != 0.0F) {
            fadePrev = fadeCur;
            fadeCur = 0.0F;
        }
    }

    /** 黑幕渲染（GUI 层，画在最上面；与 tick 值做 partialTick 插值，逐帧平滑）。 */
    public static void renderFade(GuiGraphics gfx, DeltaTracker delta) {
        if (fadeCur <= 0.001F && fadePrev <= 0.001F) {
            return;
        }
        float pt = Mth.clamp(delta.getGameTimeDeltaPartialTick(false), 0.0F, 1.0F);
        float a = Mth.lerp(pt, fadePrev, fadeCur);
        int alpha = Mth.clamp((int) (a * 255.0F + 0.5F), 0, 255);
        if (alpha <= 0) {
            return;
        }
        gfx.fill(0, 0, gfx.guiWidth(), gfx.guiHeight(), alpha << 24);
    }

    /** 镜头到达出生点后交还视角（相机实体一直是玩家），并开始淡入。 */
    private static void stop(Minecraft mc) {
        if (!active) {
            return;
        }
        active = false;
        respawnSent = false;
        arrivedTicks = 0;
        cardPrev = cardCur = 0.0F;
        LocalPlayer player = mc.player;
        if (player != null) {
            alignPlayer(player);
        }
        restoreView(mc);
        fadeInTicks = FADE_IN_TICKS;
        fadeCur = 1.0F;
        fadePrev = 1.0F;
    }

    /** 离开世界 / 对局重置：立刻清状态并恢复视图设置（不播淡入）。 */
    public static void reset(@Nullable Minecraft mc) {
        active = false;
        respawnSent = false;
        tick = 0;
        arrivedTicks = 0;
        fadePrev = 0.0F;
        fadeCur = 0.0F;
        fadeInTicks = 0;
        cardPrev = cardCur = 0.0F;
        restoreView(mc);
    }

    /**
     * 兼容旧无参调用（不推荐）：仅清状态，不恢复 renderHand / 相机类型。
     */
    public static void reset() {
        active = false;
        respawnSent = false;
        tick = 0;
        arrivedTicks = 0;
        fadePrev = 0.0F;
        fadeCur = 0.0F;
        fadeInTicks = 0;
        cardPrev = cardCur = 0.0F;
        handHidden = false;
        cameraTypeForced = false;
        savedCameraType = null;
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

    private static void ensureFirstPerson(Minecraft mc) {
        if (mc.options.getCameraType() != CameraType.FIRST_PERSON) {
            if (!cameraTypeForced) {
                savedCameraType = mc.options.getCameraType();
                cameraTypeForced = true;
            }
            mc.options.setCameraType(CameraType.FIRST_PERSON);
        }
    }

    /** 黑幕强度：路径末端渐黑 + 远距离出生点离开已加载区块前提前渐黑。 */
    private static float computeFade(Vec3 pos, double u) {
        float f = 0.0F;
        double endStart = 1.0 - FADE_OUT_TICKS / (double) duration;
        if (u >= endStart) {
            double t = (u - endStart) / Math.max(1.0E-6, 1.0 - endStart);
            f = smooth(t);
        }
        if (farSpawn) {
            double dist = Math.hypot(pos.x - corpsePos.x, pos.z - corpsePos.z);
            double start = safeRadius - 40.0;
            double end = safeRadius - 8.0;
            if (dist > start) {
                double t = Mth.clamp((dist - start) / Math.max(1.0, end - start), 0.0, 1.0);
                f = Math.max(f, smooth(t));
            }
        }
        return f;
    }

    /** 把新玩家姿态对齐到镜头终态（位置由传送保证，这里锁朝向 / 清速度）。 */
    private static void alignPlayer(LocalPlayer player) {
        float y = Mth.wrapDegrees(spawnYawCont);
        player.setYRot(y);
        player.yRotO = y;
        player.setXRot(0.0F);
        player.xRotO = 0.0F;
        player.setYHeadRot(y);
        player.yHeadRotO = y;
        player.setDeltaMovement(Vec3.ZERO);
        player.fallDistance = 0.0F;
    }

    private static void sendRespawn(Minecraft mc) {
        respawnSent = true;
        if (mc.getConnection() != null) {
            mc.getConnection().send(new ServerboundClientCommandPacket(
                    ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
            ClassFrontMod.LOGGER.info("[deathcam] 镜头就位，请求重生");
        }
    }

    private static float smooth(double t) {
        t = Mth.clamp(t, 0.0, 1.0);
        return (float) (t * t * (3.0 - 2.0 * t));
    }

    private static double easeInOut(double t) {
        t = Mth.clamp(t, 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }
}
