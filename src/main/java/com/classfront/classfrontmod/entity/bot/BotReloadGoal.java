package com.classfront.classfrontmod.entity.bot;

import com.classfront.classfrontmod.entity.RecruitEntity;
import com.classfront.classfrontmod.gun.item.GunItem;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;

/**
 * 换弹 Goal（BlockFront 的 {@code nT}）。
 *
 * <p>换弹要独立成一个 Goal，而不是塞在射击 Goal 里 —— 因为「换弹中」是一个
 * 需要被其它 Goal 感知的状态：射击 Goal 会因为弹匣为空而退出，换弹 Goal 接手，
 * 换完了射击 Goal 又能起来。三条规则各自简单，组合起来就是完整的交火节奏。</p>
 *
 * <ul>
 *   <li><b>打空强制换</b>：弹匣 0 且有备弹。</li>
 *   <li><b>战术换弹</b>：弹匣剩不到 40%、且暂时脱离接触（没目标 / 看不见 / 距离远），
 *       这时补满弹匣是划算的。BF 没有这条，是为了让 AI 的节奏更像真人。</li>
 * </ul>
 *
 * <p>注意换弹<b>进度</b>不是这里推进的：AI 的枪不在玩家背包里，
 * 由 {@code RecruitEntity#tick} 每 tick 调 {@link GunItem#tickReload} 推进（见项目记忆）。</p>
 */
public class BotReloadGoal extends BotGoalBase {

    /** 战术换弹的弹匣余量阈值（占弹匣容量比例）。 */
    private static final float TACTICAL_THRESHOLD = 0.4F;
    /** 判定「脱离接触」的距离（格）。 */
    private static final double SAFE_DISTANCE = 24.0D;

    public BotReloadGoal(@NotNull RecruitEntity bot) {
        super(bot);
    }

    @Override
    public boolean canUse() {
        if (bot.isAvoiding()) {
            return false;
        }
        ItemStack stack = bot.getItemInHand(InteractionHand.MAIN_HAND);
        if (!(stack.getItem() instanceof GunItem gun)) {
            return false;
        }
        // 已经在换弹：继续占用这个 Goal，别让射击 Goal 半途插进来
        if (gun.getReloadFinish(stack) > 0) {
            return true;
        }
        int ammo = gun.getAmmo(stack);
        if (gun.getReserve(stack) <= 0) {
            return false;                       // 没备弹，换也换不出来
        }
        if (ammo <= 0) {
            return true;                        // 打空：强制换
        }
        LivingEntity target = bot.getTarget();
        boolean disengaged = target == null || !bot.customLineOfSight(target)
                || bot.distanceTo(target) > SAFE_DISTANCE;
        return disengaged && ammo <= gun.getMagSize() * TACTICAL_THRESHOLD;
    }

    @Override
    public boolean canContinueToUse() {
        ItemStack stack = bot.getItemInHand(InteractionHand.MAIN_HAND);
        return stack.getItem() instanceof GunItem gun && gun.getReloadFinish(stack) > 0;
    }

    @Override
    public void start() {
        ItemStack stack = bot.getItemInHand(InteractionHand.MAIN_HAND);
        if (stack.getItem() instanceof GunItem gun && gun.getReloadFinish(stack) <= 0) {
            gun.startReload(bot, stack);
            // 开始换弹 → 喊一声（BF 0.9 定义了但没接线，这里补上）
            bot.onReloadingVoice();
        }
    }

    @Override
    public void stop() {
        // 换弹被中断（比如忽然遇敌）：不做任何补偿，弹匣保持原样，下一 tick 重新判定
    }
}
