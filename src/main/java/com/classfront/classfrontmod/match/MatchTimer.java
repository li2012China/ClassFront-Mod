package com.classfront.classfrontmod.match;

/**
 * 对局倒计时。<b>单位是阶段 tick（ST），不是服务端 tick。</b>
 *
 * <p>换算（BlockFront 原口径，{@code StageManager} 每 21 次服务端 tick 才推进一次阶段）：</p>
 * <pre>
 *   1 ST = 21 服务端 tick ≈ 1.05 秒
 *   60 ST = 1 分钟（名义），实际 ≈ 63 秒
 * </pre>
 *
 * <p>所以 {@code new MatchTimer(20, 0)} = 名义 20 分钟 = <b>1200 ST</b>，实际约 21 分钟。
 * 构造参数里的「分/秒」是<b>名义秒数</b>，直接当 ST 数用 —— 这是 BF 的写法，
 * 不要「修正」成 20 分钟整，否则整张数值表都要跟着改。</p>
 *
 * <p>{@code remaining} 是服务端权威值，客户端只从网络包里读同一个数（不本地递减，
 * 免得进度漂移导致「两边倒计时不一样」）。</p>
 */
public final class MatchTimer {

    /** 1 ST = 21 服务端 tick。 */
    public static final int SERVER_TICKS_PER_ST = 21;
    /** 1 ST 折合多少实际秒。 */
    public static final float SECONDS_PER_ST = SERVER_TICKS_PER_ST / 20.0F;

    /** 进入最后 20 秒时计时器变红（已换算成 ST）。 */
    public static final int DEFAULT_WARNING_ST = secondsToSt(20);

    private final int totalSt;
    private int remaining;
    private final int warningSt;

    /** 秒 → ST（名义秒数直接当 ST 用；这里只用于「20 秒警告」这类真实时间阈值）。 */
    public static int secondsToSt(int seconds) {
        return Math.max(1, Math.round(seconds / SECONDS_PER_ST));
    }

    /** ST → 实际秒数。 */
    public static int stToSeconds(int st) {
        return Math.round(st * SECONDS_PER_ST);
    }

    public MatchTimer(int minutes, int seconds) {
        this(minutes, seconds, DEFAULT_WARNING_ST);
    }

    public MatchTimer(int minutes, int seconds, int warningSt) {
        this.totalSt = minutes * 60 + seconds;
        this.remaining = this.totalSt;
        this.warningSt = warningSt;
    }

    /** 每个阶段 tick 调一次（不是每服务端 tick）。 */
    public void tick() {
        if (remaining > 0) {
            remaining--;
        }
    }

    public boolean hasElapsed() {
        return remaining <= 0;
    }

    /** 剩余 ST。 */
    public int remainingTicks() {
        return Math.max(0, remaining);
    }

    /** 剩余<b>实际秒数</b>（ST × 1.05）。 */
    public int remainingSeconds() {
        return stToSeconds(remaining);
    }

    public int totalTicks() {
        return totalSt;
    }

    /** 进入警告区间（最后 20 秒）。 */
    public boolean warning() {
        return remaining > 0 && remaining <= warningSt;
    }

    /** mm:ss（按实际秒数显示，不是名义秒）。 */
    public String text() {
        int secs = remainingSeconds();
        return String.format("%d:%02d", secs / 60, secs % 60);
    }

    /** 从网络包还原：客户端不需要 total/warning，只读 ST 数用于显示。 */
    public static MatchTimer fromRemaining(int remainingSt) {
        MatchTimer timer = new MatchTimer(0, 0);
        timer.remaining = remainingSt;
        return timer;
    }
}
