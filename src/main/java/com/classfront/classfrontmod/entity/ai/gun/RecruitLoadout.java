package com.classfront.classfrontmod.entity.ai.gun;

import com.classfront.classfrontmod.gun.config.DamageCurve;
import com.classfront.classfrontmod.gun.config.GunConfigs;
import com.classfront.classfrontmod.gun.item.GunItem;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

import java.util.Locale;

/**
 * 新兵的「配枪规则」：一把主武器 + 一把手枪，遇到更好的就换掉差的。
 *
 * <p>槽位约定（和玩家一致，直接复用原版两只手）：
 * <ul>
 *   <li><b>主武器</b>（步枪 / 冲锋枪 / 机枪 / 霰弹…）→ {@link InteractionHand#MAIN_HAND}</li>
 *   <li><b>手枪</b>（pistol / revolver / welrod）→ {@link InteractionHand#OFF_HAND}</li>
 * </ul>
 * 主武器打空且没有备弹时，实体会把副手的手枪换到主手继续打（见
 * {@code RecruitEntity#swapForUsableWeapon}），所以「主手 = 正在用的那把」是软约定。
 *
 * <p>价值比较分两级：<b>先看枪械档次</b>（差距 5% 以内视为同档），<b>同档再比弹药</b>——
 * 于是「捡起地上那把同型号但装满弹的枪」是合理的，而「用满弹的步枪换空枪」不会发生。
 */
public final class RecruitLoadout {

    public enum Slot {
        PRIMARY, PISTOL;

        public InteractionHand hand() {
            return this == PISTOL ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        }
    }

    /** 手枪类（副手武器）；其余一律算主武器。 */
    public static boolean isPistol(GunItem gun) {
        String c = gun.category() == null ? "" : gun.category().toLowerCase(Locale.ROOT);
        return c.contains("pistol") || c.contains("revolver") || c.contains("welrod");
    }

    public static Slot slotOf(GunItem gun) {
        return isPistol(gun) ? Slot.PISTOL : Slot.PRIMARY;
    }

    // ---- 槽位读写 --------------------------------------------------------

    public static ItemStack stackIn(LivingEntity mob, Slot slot) {
        return mob.getItemInHand(slot.hand());
    }

    public static void setIn(LivingEntity mob, Slot slot, ItemStack stack) {
        mob.setItemInHand(slot.hand(), stack);
    }

    // ---- 价值评估 --------------------------------------------------------

    /** 单发伤害（取 12 格处的曲线值作为典型交战距离）。 */
    private static double damageOf(GunItem gun) {
        DamageCurve curve = gun.getDamageId() == null ? null : GunConfigs.DAMAGE.get(gun.getDamageId());
        double dmg = curve == null ? 0D : curve.damageAt(12.0D, false);
        if (dmg <= 0D) {
            // 配置缺失时按类别给个兜底，保证排序仍然有意义
            dmg = isPistol(gun) ? 14D : 26D;
        }
        return dmg;
    }

    /**
     * 枪械本身的档次分（不含弹药）：伤害 × 弹丸数 × √(射速) × 精度 × 射程 × 弹匣 × 换弹。
     * 射速开根号是为了不让高射速冲锋枪压过步枪——AI 的主战距离在 14~28 格，单发质量更值钱。
     */
    public static float weaponScore(GunItem gun) {
        double dmg = damageOf(gun) * Math.max(1, gun.getPelletCount());
        double rate = Math.sqrt(20.0D / Math.max(1, gun.getFireIntervalTicks()));
        double acc = 20.0D / (20.0D + Math.max(0D, gun.getMaxSpreadDeg()));
        double reach = Mth.clamp(gun.getMaxDistance() / 48.0D, 0.40D, 1.40D);
        double mag = 1.0D + Math.min(gun.getMagSize(), 60) / 120.0D;
        double reload = 1.0D / (1.0D + gun.getReloadTicks() / 200.0D);
        return (float) (dmg * rate * acc * reach * mag * reload);
    }

    /** 弹匣 + 备弹的总量（0 表示彻底打空）。 */
    public static int ammoCount(ItemStack stack) {
        if (!(stack.getItem() instanceof GunItem gun)) {
            return 0;
        }
        return gun.getAmmo(stack) + gun.getReserve(stack);
    }

    /**
     * 候选枪是否比当前同槽的枪更好。
     * 档次差距超过 5% 直接按档次定；同档则比弹药（带弹的比空枪好）。
     */
    public static boolean better(ItemStack candidate, ItemStack current) {
        if (candidate.isEmpty() || !(candidate.getItem() instanceof GunItem cg)) {
            return false;
        }
        if (current.isEmpty() || !(current.getItem() instanceof GunItem ug)) {
            return true;
        }
        float a = weaponScore(cg);
        float b = weaponScore(ug);
        float span = Math.max(a, b) * 0.05F;
        if (Math.abs(a - b) > span) {
            return a > b;
        }
        return ammoCount(candidate) > ammoCount(current);
    }

    /** 这把枪值得让新兵捡起来吗（比它当前同槽的那把好）。 */
    public static boolean worthTaking(LivingEntity mob, ItemStack candidate) {
        if (candidate.isEmpty() || !(candidate.getItem() instanceof GunItem g)) {
            return false;
        }
        return better(candidate, stackIn(mob, slotOf(g)));
    }

    private RecruitLoadout() {
    }
}
