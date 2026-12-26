package com.classfront.classfrontmod.entity.bot;

import com.classfront.classfrontmod.entity.RecruitEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.NotNull;

/**
 * 感知型目标选择器（BlockFront 的 {@code nV}）。
 *
 * <p>和原版 {@link NearestAttackableTargetGoal} 的区别：<b>它不直接把最近的敌人设成目标</b>，
 * 而是先把「看得见 + 能打」的实体登记进 Bot 的感知表（BF 的 {@code nK.J}），
 * 然后<b>只接受感知值已经攒满（{@link BotAwareness#locked()}）的</b>。</p>
 *
 * <p>这就是「先发现、再锁定」：Bot 不会在敌人露头的第一帧就开枪，要盯上大约 60 tick 才反应。
 * 感知值由 {@code RecruitEntity#tickAwareness} 每 10 tick 推进一次。</p>
 *
 * <p>失去目标也不是立刻放弃：只要感知值还没跌到 {@value #KEEP_ENGAGED} 以下就继续打，
 * 配合 {@link BotTargetMemory} 的最后已知位置，表现成「朝掩体压制并包抄」。</p>
 */
public class BotAwarenessTarget extends NearestAttackableTargetGoal<LivingEntity> {

    /** 感知值跌破这个值就放弃当前目标。 */
    private static final float KEEP_ENGAGED = 0.5F;
    /** 搜索框的纵向额外膨胀（BF：{@code inflate(d, 16, d)}）。 */
    private static final double VERTICAL_EXPAND = 16.0D;
    /** 扫描节流：{@code canUse()} 每 tick 都会被问一次，实体查询没必要也每 tick 做。 */
    private static final int SCAN_INTERVAL = 5;

    @NotNull
    private final RecruitEntity bot;
    private int scanTimer = 1;

    public BotAwarenessTarget(@NotNull RecruitEntity bot) {
        // mustSee=false：视线判定改用 Bot 自己的（能透过玻璃），不走原版 Sensing
        super(bot, LivingEntity.class, 10, false, false, entity -> true);
        this.bot = bot;
    }

    @NotNull
    @Override
    protected AABB getTargetSearchArea(double distance) {
        return this.mob.getBoundingBox().inflate(distance, VERTICAL_EXPAND, distance);
    }

    /** 只登记，不设目标 —— 设目标由 {@link #canUse} 在感知攒满后做。 */
    @Override
    protected void findTarget() {
        for (LivingEntity candidate : this.mob.level().getEntitiesOfClass(LivingEntity.class,
                this.getTargetSearchArea(this.getFollowDistance()),
                entity -> entity != this.mob && bot.canAttack(entity) && bot.customLineOfSight(entity))) {
            bot.awareness().computeIfAbsent(candidate, BotAwareness::new);
        }
    }

    @Override
    public boolean canUse() {
        if (--scanTimer <= 0) {
            scanTimer = SCAN_INTERVAL;
            this.findTarget();
        }
        this.target = null;
        for (BotAwareness awareness : bot.awareness().values()) {
            if (awareness.locked() && awareness.target().isAlive() && bot.canAttack(awareness.target())) {
                this.target = awareness.target();
                break;
            }
        }
        return this.target != null;
    }

    @Override
    public boolean canContinueToUse() {
        LivingEntity current = this.target;
        if (current == null || !current.isAlive() || !bot.canAttack(current)) {
            return false;
        }
        BotAwareness awareness = bot.awareness().get(current);
        // 感知还没跌回去就继续咬着（记仇），跌回去才放手
        return awareness != null && awareness.value() >= KEEP_ENGAGED;
    }

    @Override
    public void stop() {
        super.stop();
        this.target = null;
    }
}
