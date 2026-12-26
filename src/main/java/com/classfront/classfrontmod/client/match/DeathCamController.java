package com.classfront.classfrontmod.client.match;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.client.corpse.CorpseManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * 对局死亡镜头：玩家在对局里阵亡后，不走原版死亡界面，而是播放一段电影化镜头，
 * 躺满 {@value #DEATH_CAM_TICKS} tick（5 秒）后屏幕渐暗，渐暗完成即自动向服务端申请重生。
 *
 * <p>镜头分三段（相对阵亡时刻的 tick 数）：</p>
 * <ul>
 *   <li><b>第一人称</b>（0 ~ {@value #FIRST_PERSON_TICKS}）：相机停在玩家自己眼里，看你死的那一刻；</li>
 *   <li><b>近景</b>（{@value #FIRST_PERSON_TICKS} ~ {@value #ORBIT_START_TICKS}）：相机推到尸体近旁，
 *       以 3/4 俯角特写倒下的身体；</li>
 *   <li><b>远景环绕</b>（{@value #ORBIT_START_TICKS} ~ 渐暗前）：相机拉远并以恒定角速度绕尸体旋转。</li>
 * </ul>
 *
 * <p><strong>为什么放在客户端：</strong>相机是纯客户端概念，重生也是「客户端发 PERFORM_RESPAWN、
 * 服务端在 {@code PlayerRespawnEvent} 里 preparePlayer」这套既定流程，这里只是把「手动点重生按钮」
 * 换成「5 秒后自动发」。服务端零改动。</p>
 */
public final class DeathCamController {

    /** 死亡镜头时长：100 服务端 tick = 5 秒（约）。 */
    private static final int DEATH_CAM_TICKS = 100;
    /** 渐暗时长：25 tick ≈ 1.25 秒，叠在死亡镜头末尾。 */
    private static final int FADE_TICKS = 25;
    /** 第一人称阶段长度（tick）：阵亡后先停在自己眼里一小段。 */
    private static final int FIRST_PERSON_TICKS = 15;
    /** 近景阶段起点（tick）。 */
    private static final int CLOSEUP_START_TICKS = FIRST_PERSON_TICKS;
    /** 远景环绕阶段起点（tick）。 */
    private static final int ORBIT_START_TICKS = 60;
    /** 累计到此 tick 即向服务端申请重生。 */
    private static final int RESPAWN_AT_TICKS = DEATH_CAM_TICKS + FADE_TICKS;

    /** 死亡镜头子阶段：相机行为由它决定。 */
    public enum DeathSubPhase {
        NONE,
        FIRST_PERSON,
        CLOSEUP,
        ORBIT
    }

    private enum Phase {
        IDLE,
        DYING
    }

    private static Phase phase = Phase.IDLE;
    private static long deathStartTick = 0L;
    private static boolean respawnSent = false;
    /** 尸体相机是否已挂上（CLOSEUP 起点才挂，第一人称阶段不挂）。 */
    private static boolean corpseCamAttached = false;
    /** 最近一次算出的 elapsed（render 阶段读 subPhase 用，避免再去够 level）。 */
    private static long cachedElapsed = 0L;
    /** 阵亡瞬间玩家的坐标：远景环绕以此固定点为圆心（尸体物理会滑动，不能拿尸体做圆心）。 */
    @Nullable
    private static Vec3 deathPoint = null;
    /** 长按空格跳过的累计 tick 数。 */
    private static int skipHoldTicks = 0;
    /** 长按空格跳过所需的持续按住 tick 数（≈0.8 秒）。 */
    private static final int SKIP_HOLD_TICKS = 16;

    private DeathCamController() {
    }

    /** 外部（断线 / 退出世界，mc.level 已为 null 时 onClientTick 不会被调用）强制收尾：
     *  还原第一人称手持渲染、解绑尸体相机、清零状态，避免把 renderHand=false 带到别处。 */
    public static void reset(@NotNull Minecraft mc) {
        end(mc);
    }

    /** 每帧（客户端 tick 后）调用：检测死亡、压制死亡界面、到时发重生。 */
    public static void clientTick(@NotNull Minecraft mc, @NotNull ClientLevel level) {
        if (!DominationClientState.active()) {
            // 离开对局：把残留状态抹掉，别污染下一局
            if (phase != Phase.IDLE) {
                end(mc);
            }
            return;
        }
        LocalPlayer player = mc.player;
        if (player == null) {
            return;
        }

        if (phase == Phase.IDLE) {
            // ★ 仅阵亡（且不是旁观）时进入死亡镜头；旁观 / 没死都不触发
            if (!player.isSpectator() && player.isDeadOrDying()) {
                begin(level);
            }
            return;
        }

        long elapsed = level.getGameTime() - deathStartTick;
        cachedElapsed = elapsed;

        // ---- 已进入死亡镜头 ----
        // 即使死亡界面试图弹出来，也立刻关掉：对局里没有「死亡界面」这一说
        if (mc.screen instanceof DeathScreen) {
            mc.setScreen(null);
        }

        // 第一人称阶段结束、进入近景时，才把相机挂到尸体上（并隐藏第一人称手持，
        // 否则镜头已切到尸体、玩家自己的枪 viewmodel 仍会渲染在镜头前）。
        if (!corpseCamAttached && elapsed >= CLOSEUP_START_TICKS
                && CorpseManager.instance().attachOwnDeathCamera(mc)) {
            corpseCamAttached = true;
            ClassFrontMod.LOGGER.info("[deathcam] switched to corpse camera (close-up)");
        }

        // 长按空格跳过等待：累计按住 keyJump 的 tick，到阈值就把镜头时序快进到渐暗起点
        // （之后 25 tick 渐暗 → 自动重生），既不突兀也不浪费时间。
        if (mc.options.keyJump.isDown()) {
            skipHoldTicks++;
            if (skipHoldTicks >= SKIP_HOLD_TICKS && elapsed < DEATH_CAM_TICKS) {
                deathStartTick = level.getGameTime() - DEATH_CAM_TICKS;
                cachedElapsed = DEATH_CAM_TICKS;
                ClassFrontMod.LOGGER.info("[deathcam] skip requested via space, fast-forwarding to fade");
            }
        } else {
            skipHoldTicks = 0;
        }

        // 阵亡满 DEATH_CAM_TICKS 后先渐暗（computeFade 负责），渐暗走完（再 +FADE_TICKS）才发重生：
        // 否则服务端重生会在渐暗还没显现时就回来，cachedFade 被 end() 清零 → 屏幕永远看不到黑幕。
        if (!respawnSent && elapsed >= RESPAWN_AT_TICKS) {
            respawnSent = true;
            if (mc.getConnection() != null) {
                mc.getConnection().send(
                        new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
                ClassFrontMod.LOGGER.info("[deathcam] death cam + fade done, requesting respawn");
            }
        }
        // 重生已生效（玩家活过来了）→ 收尾：解绑尸体相机、把视角交还给玩家
        if (respawnSent && !player.isDeadOrDying()) {
            end(mc);
        }
    }

    private static void begin(@NotNull ClientLevel level) {
        phase = Phase.DYING;
        deathStartTick = level.getGameTime();
        respawnSent = false;
        corpseCamAttached = false;
        cachedElapsed = 0L;
        skipHoldTicks = 0;
        LocalPlayer p = Minecraft.getInstance().player;
        deathPoint = p != null ? p.position() : null;
        // 第一人称阶段保留手持渲染（阵亡那一刻还能看到自己的枪）；切到尸体相机时再隐藏。
        ClassFrontMod.LOGGER.info("[deathcam] player died in match, entering death cam (first-person)");
    }

    /** 重生收尾：把所有尸体身上的相机解绑，并把 Minecraft 相机交还给（新的）玩家。 */
    private static void end(@NotNull Minecraft mc) {
        CorpseManager manager = CorpseManager.instance();
        if (manager != null) {
            manager.detachOwnDeathCamera();
            for (var corpse : manager.corpses()) {
                corpse.detachCamera();
            }
        }
        LocalPlayer player = mc.player;
        if (player != null && mc.getCameraEntity() != player) {
            mc.setCameraEntity(player);
        }
        // 还原第一人称手持渲染（死亡镜头里关掉了）
        mc.gameRenderer.setRenderHand(true);
        phase = Phase.IDLE;
        deathStartTick = 0L;
        respawnSent = false;
        corpseCamAttached = false;
        cachedElapsed = 0L;
        deathPoint = null;
        skipHoldTicks = 0;
    }

    /** 当前死亡镜头子阶段（相机行为由它决定）。非死亡镜头时返回 {@link DeathSubPhase#NONE}。 */
    public static DeathSubPhase subPhase() {
        if (phase != Phase.DYING) {
            return DeathSubPhase.NONE;
        }
        if (cachedElapsed < CLOSEUP_START_TICKS) {
            return DeathSubPhase.FIRST_PERSON;
        }
        if (cachedElapsed < ORBIT_START_TICKS) {
            return DeathSubPhase.CLOSEUP;
        }
        return DeathSubPhase.ORBIT;
    }

    /** 当前屏幕渐暗强度（0 = 不暗，1 = 全黑），由 {@link #computeFade} 每帧更新。 */
    public static float fadeAlpha() {
        return cachedFade;
    }

    /** 距重生还有多少整秒（向上取整）。非死亡镜头返回 0。 */
    public static int respawnCountdown() {
        if (phase != Phase.DYING) {
            return 0;
        }
        int remaining = (int) Math.ceil((RESPAWN_AT_TICKS - cachedElapsed) / 20.0);
        return Math.max(0, remaining);
    }

    /** HUD 层是否应当隐藏：死亡镜头期间（含第一人称阶段）一切游戏 HUD 都让位给电影镜头。 */
    public static boolean hideHud() {
        return phase == Phase.DYING;
    }

    /** 阵亡时刻玩家坐标（远景环绕圆心）。未进入死亡镜头返回 null。 */
    @Nullable
    public static Vec3 deathPoint() {
        return deathPoint;
    }

    /** 本帧渐暗值缓存（GUI 层绘制时读取，避免再去够 level 的世界时间）。 */
    private static float cachedFade = 0.0F;

    /** 每帧在 {@link #clientTick} 里算出本帧渐暗强度。 */
    public static void computeFade(@NotNull ClientLevel level) {
        if (phase != Phase.DYING) {
            cachedFade = 0.0F;
            return;
        }
        long elapsed = level.getGameTime() - deathStartTick;
        cachedElapsed = elapsed;
        float fade = 0.0F;
        if (elapsed > DEATH_CAM_TICKS) {
            // 用 smoothstep 缓动（t²(3-2t)）：两头平缓、中段线性，黑幕是「渐」暗而非一下压黑。
            float t = (float) (elapsed - DEATH_CAM_TICKS) / FADE_TICKS;
            t = Math.max(0.0F, Math.min(1.0F, t));
            fade = t * t * (3.0F - 2.0F * t);
        }
        // 第一人称 → 尸体相机的切换黑场：在切点两侧各 PHASE_CUT_TICKS 内先压黑再抬起，
        // 让视角硬切被黑场盖住，形成「过场」而不是跳切。
        long toCut = elapsed - CLOSEUP_START_TICKS;
        if (toCut >= -PHASE_CUT_TICKS && toCut <= PHASE_CUT_TICKS) {
            float t = 1.0F - Math.abs(toCut) / (float) PHASE_CUT_TICKS;
            fade = Math.max(fade, t * t * (3.0F - 2.0F * t) * 0.95F);
        }
        cachedFade = fade;
    }

    /** 阶段切换黑场的半宽（tick）：切点前后各压黑这么久。 */
    private static final int PHASE_CUT_TICKS = 5;

    /** 把渐暗画成一层全屏黑。应在 GUI 层 Post（盖住 HUD）时调用。 */
    public static void drawFade(@NotNull GuiGraphics gui, int width, int height) {
        float a = cachedFade;
        if (a <= 0.0F) {
            return;
        }
        int color = ((int) (a * 255.0F) << 24) | 0xFF000000;
        gui.fill(0, 0, width, height, color);
    }

    /**
     * 死亡镜头倒计时 HUD：在 GUI 层 Post 绘制一枚「重生倒计时」面板，盖在场景之上、
     * 渐暗之上，保证倒计时全程可见。仅在对局死亡镜头进行中绘制。
     * 风格与弹药 / 生命值面板一致（半透明黑底 + 1px 描边 + 白字）。
     */
    public static void drawOverlay(@NotNull GuiGraphics gui, int width, int height) {
        if (phase != Phase.DYING) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        // 面板尺寸贴合其它 HUD：内边距 5、描边 1px、底色 0xB4000000、描边 0x30FFFFFF
        int pad = 5;
        int innerW = 132;
        int labelH = mc.font.lineHeight;
        int numH = 22;                       // 大号秒数行高
        int innerH = labelH + 2 + numH;
        int panelW = innerW + pad * 2;
        int panelH = innerH + pad * 2;
        int px = width / 2 - panelW / 2;     // 屏幕底部居中
        int py = height - 8 - panelH;
        // 底框 + 1px 描边
        gui.fill(px, py, px + panelW, py + panelH, 0xB4000000);
        gui.fill(px, py, px + panelW, py + 1, 0x30FFFFFF);
        gui.fill(px, py + panelH - 1, px + panelW, py + panelH, 0x30FFFFFF);
        gui.fill(px, py, px + 1, py + panelH, 0x30FFFFFF);
        gui.fill(px + panelW - 1, py, px + panelW, py + panelH, 0x30FFFFFF);

        int tx = px + pad;
        int ty = py + pad;
        // 标题
        gui.drawString(mc.font, Component.translatable("hud.classfrontmod.respawn"), tx, ty, 0xFFC8C8C8, false);
        // 大号秒数（右对齐）
        int secs = respawnCountdown();
        String num = String.valueOf(secs);
        gui.drawString(mc.font, num, tx + innerW - mc.font.width(num), ty + labelH + 2, 0xFFF2F2F2, false);
        // 底部 1px 进度条（照搬耐力 / 换弹条）：剩余时间占比
        int barY = py + panelH - 1 - 2;
        int total = RESPAWN_AT_TICKS;
        float left = Mth.clamp((float) (total - cachedElapsed) / total, 0.0F, 1.0F);
        gui.fill(tx, barY, tx + innerW, barY + 1, 0x40202020);
        int fillW = Math.round(innerW * left);
        if (fillW > 0) {
            gui.fill(tx, barY, tx + fillW, barY + 1, 0xFFFFFFFF);
        }
        // 长按空格跳过的提示
        String hint = "长按 [空格] 跳过";
        int hintW = mc.font.width(hint);
        gui.drawCenteredString(mc.font, Component.literal(hint), width / 2, py - 14,
                skipHoldTicks > 0 ? 0xFFF2F2F2 : 0x80C8C8C8);
    }
}
