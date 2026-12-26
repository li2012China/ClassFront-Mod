package com.classfront.classfrontmod.entity.bot;

import com.classfront.classfrontmod.entity.RecruitEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * 投弹 Goal（对应「面对顽固目标投掷」的行为）：当目标<b>躲进掩体 / 看不见但有记忆位置</b>
 * （即「顽固目标」）且距离在可投范围内时，从武器库取出最前面那颗投掷物，
 * 让 {@link RecruitEntity#throwStoredAt} 用弹道反解算出正确角度与力度投出去。
 *
 * <p>设计要点：</p>
 * <ul>
 *   <li>只在<b>看不见目标</b>时投（目标在掩体里）—— 看得见就交给枪去压制，
 *       不浪费投掷物；若手里是风油精，照样能糊到记忆位置制造致盲雾。</li>
 *   <li>距离太近（≤5 格）不投，直接压上去；太远（&gt;30 格）投不到。</li>
 *   <li>投弹走 {@link RecruitEntity#throwStoredAt} 内部冷却，本 Goal 一次性触发后即停，
 *       不与射击 Goal 抢 {@code LOOK} 标志，两者可并存（压制 + 投弹）。</li>
 * </ul>
 */
public class BotThrowGoal extends BotGoalBase {

    /** 目标「躲掩体」（看不见但记得位置）时投弹；距离太近直接压上去、太远够不着。 */
    private static final double THROW_MIN_DIST = 5.0D;
    private static final double THROW_MAX_DIST = 30.0D;

    public BotThrowGoal(@NotNull RecruitEntity bot) {
        super(bot);
        // 不设任何 Flag：和射击 / 换弹 Goal 互不抢标志，可同时跑。
    }

    @Override
    public boolean canUse() {
        if (bot.isAvoiding() || bot.throwCooldown() > 0 || !bot.hasThrowable()) {
            return false;
        }
        Vec3 aim = aimPoint();
        if (aim == null) {
            return false;
        }
        double dist = bot.position().distanceTo(aim);
        if (dist < THROW_MIN_DIST || dist > THROW_MAX_DIST) {
            return false;
        }
        // 只在「目标顽固（躲掩体 / 看不见但有记忆）」时投；看得见就交给枪压制。
        // 注意：这里不区分手雷 / 风油精 —— 队列里是啥就投啥，类型效果由实体自己决定。
        LivingEntity target = bot.getTarget();
        boolean visible = target != null && target.isAlive() && bot.customLineOfSight(target);
        boolean stubborn = !visible && (target != null || bot.targetMemory().has());
        return stubborn;
    }

    @Override
    public boolean canContinueToUse() {
        return false;   // 一次性投弹：start() 里投完即停
    }

    @Override
    public void start() {
        Vec3 aim = aimPoint();
        if (aim != null) {
            bot.throwStoredAt(aim);
        }
    }

    /**
     * 瞄准点：看得见瞄身体中心（脚 + 0.5），看不见瞄最后记忆位置（同样抬 0.5）。
     * 抬 0.5 是让投掷物落在目标身体附近而不是脚底正下方。
     */
    @Nullable
    private Vec3 aimPoint() {
        LivingEntity target = bot.getTarget();
        if (target != null && target.isAlive()) {
            return target.position().add(0.0D, 0.5D, 0.0D);
        }
        if (bot.targetMemory().has()) {
            return bot.targetMemory().position().add(0.0D, 0.5D, 0.0D);
        }
        return null;
    }
}
