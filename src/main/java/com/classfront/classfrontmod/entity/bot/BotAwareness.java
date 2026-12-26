package com.classfront.classfrontmod.entity.bot;

import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.NotNull;

/**
 * 对<b>某一个</b>目标的感知值（BlockFront 的 {@code nV.a}，即 {@code nK.J} 表里的条目）。
 *
 * <p>这是「先发现、再锁定」的载体：Bot 看见一个敌人时不是立刻开枪，而是每 10 tick
 * 给这条记录加一点分；分数攒到 {@value #LOCK_VALUE} 才算<b>发现</b>，此时
 * {@link BotAwarenessTarget} 才会把它设成 {@code getTarget()}。</p>
 *
 * <p>数值：看得见 +{@value #RAISE}（约 6 次扫描 ≈ 60 tick 才能锁），看不见 −{@value #LOWER}
 * （约 170 tick 忘干净）。上限 {@value #LOCK_VALUE} 既是锁定阈值，也是归一化分母 ——
 * {@code value() / LOCK_VALUE} 就是 0..1 的「察觉进度」，可以直接喂给 HUD。</p>
 */
public final class BotAwareness {

    /** 锁定阈值：达到这个值才算「发现了」。 */
    public static final float LOCK_VALUE = 2.0F;
    /** 每次扫描（10 tick）看得见的增量。 */
    private static final float RAISE = 0.34F;
    /** 每次扫描看不见的衰减。 */
    private static final float LOWER = 0.12F;

    @NotNull
    private final LivingEntity target;
    private float value;
    /** 连续看不见的 tick 数（用于「记仇窗口」）。 */
    private int ticksUnseen;

    public BotAwareness(@NotNull LivingEntity target) {
        this.target = target;
    }

    @NotNull
    public LivingEntity target() {
        return target;
    }

    /** 一次扫描（{@code RecruitEntity#tickAwareness} 每 10 tick 调一次）。 */
    public void scan(boolean visible) {
        if (visible) {
            value = Math.min(LOCK_VALUE, value + RAISE);
            ticksUnseen = 0;
        } else {
            value = Math.max(0.0F, value - LOWER);
            ticksUnseen += 10;
        }
    }

    /** 感知值 0..{@value #LOCK_VALUE}（BF 的 {@code be()}）。 */
    public float value() {
        return value;
    }

    /** 是否已「发现」（BF 的 {@code be() >= 2}）。 */
    public boolean locked() {
        return value >= LOCK_VALUE;
    }

    /** 0..1 的察觉进度，给 HUD 用。 */
    public float progress() {
        return Math.min(1.0F, value / LOCK_VALUE);
    }

    /**
     * 这条记录是否该从感知表里删掉。
     *
     * <p>窗口（BF：距离 &lt;16 给 120 tick，否则 90 tick）决定「记仇时长」：
     * 目标脱离视线后不会立刻忘掉，还能凭 {@link BotTargetMemory} 里的最后已知位置包抄一会儿。</p>
     */
    public boolean expired(int windowTicks) {
        return ticksUnseen >= windowTicks;
    }
}
