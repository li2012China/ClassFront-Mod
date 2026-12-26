package com.classfront.classfrontmod.entity.bot;

import com.classfront.classfrontmod.entity.RecruitEntity;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * 目标记忆（BlockFront 的 {@code nL}）：记住目标<b>最后已知位置</b>与<b>眼睛高度</b>。
 *
 * <p>为什么需要它：{@code getTarget()} 一旦失去视线就会被清空，若只认当前目标，Bot 会在
 * 敌人躲进掩体的瞬间变成傻子 —— 站在原地不动。有了记忆，射击 Goal 仍能朝「最后看见他的
 * 那个点」开火（压制）并压上去包抄，表现才像真人。</p>
 *
 * <p>遗忘：失去视线后随机 {@code 0 ~ 140} tick（BF 是 {@code nextInt(7) * 20} = 0~120，
 * 这里按规格放宽到 0~140）清空记忆。</p>
 */
public final class BotTargetMemory {

    @NotNull
    private final RecruitEntity bot;
    @Nullable
    private Vec3 lastKnownPos;
    private double eyeY;
    /** &lt;0 表示「目标可见、无需倒计时」；≥0 是遗忘倒计时。 */
    private int forgetTicks = -1;

    public BotTargetMemory(@NotNull RecruitEntity bot) {
        this.bot = bot;
    }

    /** 每 tick 由实体调用（只在服务端有意义）。 */
    public void update(@NotNull RandomSource rng) {
        LivingEntity target = bot.getTarget();
        boolean visible = target != null && target.isAlive()
                && (bot.getSensing().hasLineOfSight(target) || bot.customLineOfSight(target));
        if (!visible) {
            if (forgetTicks < 0) {
                forgetTicks = rng.nextInt(8) * 20;      // 0 ~ 140 tick
            }
            if (forgetTicks-- <= 0) {
                clear();
            }
            return;
        }
        // 仍然看得见：刷新最后已知位置与眼睛高度
        lastKnownPos = target.position();
        eyeY = target.getEyeY();
        forgetTicks = -1;
    }

    public void clear() {
        lastKnownPos = null;
        forgetTicks = -1;
    }

    /** 最后已知位置；没记住就是 null。 */
    @Nullable
    public Vec3 position() {
        return lastKnownPos;
    }

    /** 记忆中目标的眼睛高度（射击时瞄这里，而不是脚底）。 */
    public double eyeY() {
        return eyeY;
    }

    public boolean has() {
        return lastKnownPos != null;
    }
}
