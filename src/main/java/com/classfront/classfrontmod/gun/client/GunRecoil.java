package com.classfront.classfrontmod.gun.client;

import com.classfront.classfrontmod.gun.item.GunItem;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;

/**
 * 后坐力视角控制（BlockFront 手感：柔和上抬 + 停火自动回落 + 压枪补偿）。
 *
 * <p>核心是「目标后坐力 / 已施加后坐力」双状态：
 * <ul>
 *   <li><b>target</b>：这一梭子累计想把视角推到哪里；停火后按 RECOVERY 逐 tick 衰减到 0。</li>
 *   <li><b>applied</b>：实际推到玩家视角里、且还没被玩家自己压回来的量。</li>
 * </ul>
 * 每 tick 只施加两者差值的一部分（SMOOTH），于是抬升和回落都是渐进曲线而不是瞬间跳变；
 * 由于 MC 渲染用 xRotO 做 partialTick 插值，20Hz 的逐 tick 施加在画面上是连续的。
 *
 * <p>压枪补偿：玩家自己向下压枪会减少 applied，因此停火回落时不会把玩家压下去的量
 * 再拉回来（避免"回落过头"）。仅客户端使用。
 */
public final class GunRecoil {
    /** 每 tick 向目标靠拢的比例：越小越柔和（抬升与回落共用）。 */
    private static final double SMOOTH = 0.32;
    /** 停火后目标后坐力的每 tick 衰减（回落速度，越小回得越快）。 */
    private static final double RECOVERY = 0.80;
    private static final double MAX_PITCH = 13.0;
    private static final double MAX_YAW = 5.0;
    /** 连发判定间隔（tick）：超过则重新计连发数。 */
    private static final long STREAK_GAP = 14;
    /** 低于该角度视为静止，不再干预玩家视角。 */
    private static final double EPS = 0.005;
    /** 单 tick 玩家输入补偿上限（度），防止传送/切屏等视角突变造成异常。 */
    private static final double MAX_COMPENSATE = 10.0;
    /** 每 tick 施加/回落的角度上限（度），防止出现把视角猛拽一下的突兀感。 */
    private static final double MAX_STEP = 1.2;

    private static double targetPitch = 0;
    private static double appliedPitch = 0;
    private static double targetYaw = 0;
    private static double appliedYaw = 0;
    private static float prevXRot = Float.NaN;
    private static float prevYRot = Float.NaN;
    private static int streak = 0;
    private static long lastShotTick = Long.MIN_VALUE / 4;

    private GunRecoil() {
    }

    /** 开火时调用：累加后坐力目标（连发有轻微爬升）。 */
    public static void onFire(GunItem gun, long tick) {
        if (tick - lastShotTick <= STREAK_GAP) {
            streak = Math.min(streak + 1, 10);
        } else {
            streak = 0;
        }
        lastShotTick = tick;
        double climb = 1.0 + streak * 0.05;
        double p = gun.getRecoilPitchDeg() * climb;
        double y = (Math.random() * 2.0 - 1.0) * gun.getRecoilYawDeg();
        targetPitch = Math.min(MAX_PITCH, targetPitch + p);
        targetYaw = Mth.clamp(targetYaw + y, -MAX_YAW, MAX_YAW);
    }

    /** 每 tick 调用（ClientTickEvent）：渐进施加 + 回落。 */
    public static void tick(LocalPlayer player) {
        float x = player.getXRot();
        float y = player.getYRot();

        if (Float.isNaN(prevXRot)) {
            prevXRot = x;
            prevYRot = y;
            return;
        }
        boolean active = Math.abs(appliedPitch) > EPS || Math.abs(appliedYaw) > EPS
                || Math.abs(targetPitch) > EPS || Math.abs(targetYaw) > EPS;
        if (!active) {
            // 没有待处理的后坐力时绝不碰玩家视角（否则会干扰正常转视角）
            targetPitch = targetYaw = appliedPitch = appliedYaw = 0;
            prevXRot = x;
            prevYRot = y;
            return;
        }

        // 玩家自身转动量（prev 是上一 tick 施加之后的值，所以这里只剩玩家输入）。
        // 只当它与剩余后坐力同向削减时才计入（见 counterCompensate），避免把玩家正常转视角
        // 也当成压枪而一路把视角往回拉 —— 那会让视角像被"粘住"。
        double playerPitch = Mth.clamp(x - prevXRot, -MAX_COMPENSATE, MAX_COMPENSATE);
        double playerYaw = Mth.clamp(y - prevYRot, -MAX_COMPENSATE, MAX_COMPENSATE);
        appliedPitch = counterCompensate(appliedPitch, playerPitch);
        appliedYaw = counterCompensate(appliedYaw, playerYaw);

        targetPitch *= RECOVERY;
        targetYaw *= RECOVERY;
        if (Math.abs(targetPitch) < EPS) targetPitch = 0;
        if (Math.abs(targetYaw) < EPS) targetYaw = 0;

        double dp = Mth.clamp((targetPitch - appliedPitch) * SMOOTH, -MAX_STEP, MAX_STEP);
        double dy = Mth.clamp((targetYaw - appliedYaw) * SMOOTH, -MAX_STEP, MAX_STEP);
        if (Math.abs(dp) > EPS || Math.abs(dy) > EPS) {
            player.setXRot(Mth.clamp((float) (x - dp), -90f, 90f)); // xRot 正为向下 → 抬升取减
            player.setYRot((float) (y + dy));
            appliedPitch += dp;
            appliedYaw += dy;
        }

        prevXRot = player.getXRot();
        prevYRot = player.getYRot();
    }

    /**
     * 压枪补偿：只允许把剩余后坐力「削减到 0」，不允许反向放大。
     * 玩家向上抬视角（与后坐力同向）不加到 applied 上，否则停火回落会把他抬的量全部拉回去。
     */
    private static double counterCompensate(double applied, double playerDelta) {
        if (applied > 0) {
            return Math.max(0.0, applied - Math.max(0.0, playerDelta));
        }
        if (applied < 0) {
            return Math.min(0.0, applied - Math.min(0.0, playerDelta));
        }
        return 0.0;
    }

    /** 切枪 / 退出世界时清空状态。 */
    public static void reset() {
        targetPitch = appliedPitch = targetYaw = appliedYaw = 0;
        prevXRot = prevYRot = Float.NaN;
        streak = 0;
        lastShotTick = Long.MIN_VALUE / 4;
    }
}
