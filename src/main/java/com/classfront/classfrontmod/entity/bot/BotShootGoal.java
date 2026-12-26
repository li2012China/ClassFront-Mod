package com.classfront.classfrontmod.entity.bot;

import com.classfront.classfrontmod.entity.RecruitEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import com.classfront.classfrontmod.entity.ai.gun.RecruitFriendlyFire;
import com.classfront.classfrontmod.entity.ai.gun.RecruitGunProfile;
import com.classfront.classfrontmod.gun.GunFire;
import com.classfront.classfrontmod.gun.item.GunItem;
import com.classfront.classfrontmod.gun.network.MobShotSync;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;

import java.util.EnumSet;

/**
 * 射击 Goal（BlockFront 的 {@code nR}）：瞄准 → 压枪走位 → 扣扳机。
 *
 * <p><b>最重要的一条：开火必须走玩家的枪械管线</b>（{@link GunFire#fire}），
 * 也就是 BF 里「调 {@code vN.a(...)}」那条铁律。另写一套开火逻辑会绕过反作弊，
 * 而且伤害 / 散布 / 爆头判定会和真人不一致 —— BF 明确强调过，照做。</p>
 *
 * <p>瞄准点取自 {@link BotTargetMemory}（BF 的 {@code bot.a() → Pair<Vec3, Double>}）：
 * 看得见就瞄眼睛，看不见就瞄「最后看见他的位置」—— 于是敌人进掩体后 Bot 会朝那个点
 * 压制射击并压上去，而不是原地发呆。</p>
 *
 * <p>每一拍做的事：</p>
 * <ol>
 *   <li><b>走位</b>：远了推进、近了后撤、带内左右侧移（每 ~5 tick 有 30% 概率翻向，
 *       照 BF 的 {@code fG/fH}）；贴脸站定速射。</li>
 *   <li><b>瞄准</b>：{@code aimQuality} 每 tick 向目标值插值，速率随距离衰减；
 *       目标移动、自己移动、每发后坐力都会把它往下拽。</li>
 *   <li><b>开火</b>：瞄准质量过阈值才<b>起手</b>一次点射；点射中阈值降低（续发容易、
 *       起手难）；打完进入恢复期。失去视线 / 误伤风险 / 枪口没指向目标都会打断点射。</li>
 *   <li><b>打空停顿</b>：每次击发后 5% 概率进入 0~20 tick 的停顿（照 BF，模拟换弹手感）。</li>
 * </ol>
 */
public class BotShootGoal extends BotGoalBase {

    /** 平滑转向的速率上限（度/tick），跟 BF 的 {@code 30.0F} 一致。 */
    private static final float TURN_RATE = 30.0F;
    /** 枪口必须大致指向目标才能开火的夹角上限（度）。 */
    private static final double MAX_AIM_ERROR_DEG = 8.0D;
    /** 打空停顿的概率（BF 的 0.05）。 */
    private static final float DRY_PAUSE_CHANCE = 0.05F;

    // —— 移动速度系数（乘上 MOVEMENT_SPEED 属性 0.35 才是有效速度）——
    // 相对玩家倍速 = (系数 × 0.35)² / 0.1，见 RecruitEntity#createAttributes 的注解。
    /** 压上去 / 脱离射程时追上去：1.22 倍玩家（≈ 玩家疾跑）。 */
    private static final double PUSH_SPEED = 1.0D;
    /** 太近后撤：1.10 倍玩家。 */
    private static final double BACK_SPEED = 0.95D;
    /** 带内侧移：0.78 倍玩家（左右晃动比正面推进慢才自然）。 */
    private static final double STRAFE_SPEED = 0.8D;

    private RecruitGunProfile profile;
    private GunItem gun;
    private ItemStack gunStack = ItemStack.EMPTY;

    /** 点射剩余发数；0 = 当前没有点射。 */
    private int burstLeft;
    /** 点射之间的恢复倒计时。 */
    private int recoveryTicks;
    /** 射击间隔倒计时（枪械射速）。 */
    private int cooldown;
    /** 瞄准质量 0..1。 */
    private float aimQuality;
    /** BF 的打空停顿倒计时。 */
    private int dryPause;

    private int strafeDir;
    private int strafeTimer;
    private int repathTimer;

    public BotShootGoal(@NotNull RecruitEntity bot) {
        super(bot);
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (bot.isAvoiding()) {
            return false;
        }
        if (!refreshGun() || gun.getAmmo(gunStack) <= 0) {
            return false;      // 弹匣空了交给 BotReloadGoal
        }
        return bot.getTarget() != null || bot.targetMemory().has();
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void start() {
        aimQuality = 0F;
        burstLeft = 0;
        recoveryTicks = 0;
        cooldown = 0;
        dryPause = 0;
        strafeTimer = 0;
        repathTimer = 0;
        strafeDir = bot.getRandom().nextBoolean() ? 1 : -1;
        // 开始射击 = 发现敌人 → 喊一声
        if (bot.getTarget() != null) {
            bot.onSpotted(bot.getTarget().position());
        }
    }

    @Override
    public void stop() {
        burstLeft = 0;
        recoveryTicks = 0;
        cooldown = 0;
        bot.getNavigation().stop();
    }

    /**
     * 取当前手里的枪与它的战术画像；换枪 / 丢枪都能自动跟上。
     *
     * <p>注意：只在<b>枪械物品本身变化</b>时才重置点射状态。每开一枪都会改写
     * ItemStack 的弹药组件，拿 stack 做 equals 比较会把冷却一起清掉，
     * 结果就是每 tick 都能开火（射速完全失效）。</p>
     */
    private boolean refreshGun() {
        ItemStack stack = bot.getItemInHand(InteractionHand.MAIN_HAND);
        if (!(stack.getItem() instanceof GunItem g)) {
            return false;
        }
        if (gun != g) {
            gun = g;
            profile = RecruitGunProfile.of(g);
            burstLeft = 0;
            cooldown = 0;
        }
        this.gunStack = stack;
        return true;
    }

    @Override
    public void tick() {
        if (!refreshGun()) {
            return;
        }
        LivingEntity target = bot.getTarget();
        boolean visible = target != null && target.isAlive() && bot.customLineOfSight(target);
        BotTargetMemory memory = bot.targetMemory();

        // ---- 瞄准点：看得见瞄眼睛，看不见瞄「最后已知位置」（BF 的 Pair<Vec3, Double>）----
        Vec3 aimAt;
        double aimEyeY;
        if (visible && target != null) {
            aimAt = target.position();
            aimEyeY = target.getEyeY();
        } else if (memory.has()) {
            aimAt = memory.position();
            aimEyeY = memory.eyeY();
        } else {
            return;
        }
        faceTowards(aimAt, aimEyeY);

        // ---- 换弹中：不开火，保持距离 ----
        if (gun.getReloadFinish(gunStack) > 0) {
            resetBurst();
            aimQuality = 0F;
            keepDistance(aimAt);
            return;
        }

        int ammo = gun.getAmmo(gunStack);
        if (ammo <= 0) {
            resetBurst();
            keepDistance(aimAt);
            return;
        }

        double dist = bot.position().distanceTo(aimAt);

        // ---- 走位 ----
        move(aimAt, dist, visible);

        // ---- 瞄准质量 ----
        updateAim(target, dist, visible);

        // ---- 开火 ----
        if (cooldown > 0) {
            cooldown--;
        }
        if (dryPause > 0) {
            dryPause--;
            return;
        }
        if (recoveryTicks > 0) {
            recoveryTicks--;
            return;
        }
        if (!visible || dist > profile.engageRange || dist > gun.getMaxDistance()) {
            resetBurst();
            return;
        }
        // 枪口必须大致指向目标，否则视觉与弹道不一致（等于「还在举枪」）
        if (angleTo(aimAt, aimEyeY) > MAX_AIM_ERROR_DEG) {
            resetBurst();
            return;
        }
        float threshold = burstLeft > 0 ? profile.fireThreshold * 0.6F : profile.fireThreshold;
        if (aimQuality < threshold) {
            if (burstLeft > 0) {
                resetBurst();
            }
            return;
        }
        if (burstLeft == 0) {
            burstLeft = profile.burstShots(bot.getRandom());
        }
        if (cooldown > 0) {
            return;
        }
        if (target != null && RecruitFriendlyFire.blocked(bot, target, spreadDeg())) {
            resetBurst();
            return;
        }
        shoot();
    }

    // ---- 转向 ------------------------------------------------------------

    /** 朝某个世界坐标 + 眼睛高度平滑转过去（BF 的 {@code nK.a(Vec3, double, float, float)}）。 */
    private void faceTowards(@NotNull Vec3 at, double eyeY) {
        bot.getLookControl().setLookAt(at.x, eyeY, at.z, TURN_RATE, TURN_RATE);
        double dx = at.x - bot.getX();
        double dz = at.z - bot.getZ();
        double dy = eyeY - bot.getEyeY();
        double flat = Math.sqrt(dx * dx + dz * dz);
        float wantYaw = (float) (Mth.atan2(dz, dx) * 180.0 / Math.PI) - 90.0F;
        float wantPitch = (float) (-(Mth.atan2(dy, flat) * 180.0 / Math.PI));
        bot.setYRot(approach(bot.getYRot(), wantYaw, TURN_RATE));
        bot.setXRot(approach(bot.getXRot(), wantPitch, TURN_RATE));
    }

    private static float approach(float current, float want, float maxStep) {
        float delta = Mth.wrapDegrees(want - current);
        if (delta > maxStep) {
            delta = maxStep;
        }
        if (delta < -maxStep) {
            delta = -maxStep;
        }
        return current + delta;
    }

    /** 视线与「指向瞄点」的夹角（度）。 */
    private double angleTo(@NotNull Vec3 at, double eyeY) {
        Vec3 look = bot.getLookAngle().normalize();
        Vec3 want = new Vec3(at.x - bot.getX(), eyeY - bot.getEyeY(), at.z - bot.getZ()).normalize();
        return Math.toDegrees(Math.acos(Mth.clamp(look.dot(want), -1D, 1D)));
    }

    // ---- 走位 ------------------------------------------------------------

    private void move(@NotNull Vec3 at, double dist, boolean visible) {
        if (!visible) {
            // 看不见就压上去（掩体后的目标也能逼出来）
            repath(at, PUSH_SPEED);
            return;
        }
        if (dist <= RecruitGunProfile.CQB_RANGE) {
            // 贴脸：站定速射，不再走位
            bot.getNavigation().stop();
            return;
        }
        if (dist > profile.maxRange) {
            repath(at, PUSH_SPEED);
            return;
        }
        if (--strafeTimer <= 0) {
            strafeTimer = 5 + bot.getRandom().nextInt(10);
            // 每 ~5 tick 有 30% 概率翻向（BF 的 fG/fH 翻转）
            if (bot.getRandom().nextFloat() < 0.3F) {
                strafeDir = -strafeDir;
            }
        }
        if (dist < profile.minRange) {
            // 太近：后撤（速度系数见类注释：0.95 ≈ 1.1 倍玩家）
            Vec3 away = bot.position().subtract(at).normalize().scale(2.5D);
            if (--repathTimer <= 0) {
                repathTimer = 12;
                bot.getNavigation().moveTo(bot.getX() + away.x, bot.getY(), bot.getZ() + away.z, BACK_SPEED);
            }
            return;
        }
        // 距离带内：左右侧移，让 AI 看起来在作战而不是站桩
        Vec3 look = new Vec3(at.x - bot.getX(), 0D, at.z - bot.getZ()).normalize();
        Vec3 side = new Vec3(-look.z, 0D, look.x).scale(strafeDir * 2.0D);
        if (--repathTimer <= 0) {
            repathTimer = 10;
            bot.getNavigation().moveTo(bot.getX() + side.x, bot.getY(), bot.getZ() + side.z, STRAFE_SPEED);
        }
    }

    private void keepDistance(@NotNull Vec3 at) {
        double dist = bot.position().distanceTo(at);
        if (dist < profile.minRange * 0.7F) {
            Vec3 away = bot.position().subtract(at).normalize().scale(2.5D);
            if (--repathTimer <= 0) {
                repathTimer = 20;
                bot.getNavigation().moveTo(bot.getX() + away.x, bot.getY(), bot.getZ() + away.z, BACK_SPEED);
            }
        } else {
            bot.getNavigation().stop();
        }
    }

    private void repath(@NotNull Vec3 at, double speed) {
        if (--repathTimer <= 0) {
            repathTimer = 10;
            bot.getNavigation().moveTo(at.x, at.y, at.z, speed);
        }
    }

    // ---- 瞄准 ------------------------------------------------------------

    private void updateAim(@org.jetbrains.annotations.Nullable LivingEntity target, double dist, boolean visible) {
        float goal = 0F;
        if (visible && target != null) {
            // 目标跑得越快越难瞄
            double speed = target.getDeltaMovement().horizontalDistance();
            float penalty = speed > 0.25D ? (speed > 0.4D ? 0.70F : 0.88F) : 1.0F;
            if (target.isSprinting()) {
                penalty = Math.min(penalty, 0.70F);
            }
            if (target.isCrouching()) {
                penalty *= 0.95F;
            }
            goal = penalty;
        }
        double eff = Math.max(1.0D, profile.engageRange);
        double distanceFactor = dist <= 8.0D ? 1.6D
                : (dist <= eff ? Mth.lerp(dist / eff, 1.6D, 0.75D) : Math.max(0.35D, eff / dist));
        float rate = Mth.clamp((float) (profile.aimRate * distanceFactor), 0.01F, 0.35F);
        aimQuality = Mth.lerp(rate, aimQuality, goal);
        if (bot.getDeltaMovement().horizontalDistance() > 0.12D) {
            aimQuality = Math.max(0F, aimQuality - 0.008F);
        }
        aimQuality = Mth.clamp(aimQuality, 0F, 1F);
    }

    /** 当前散布半角（度）：枪械基础散布 × 瞄准质量决定的精度系数。 */
    private double spreadDeg() {
        double base = Math.max(0.5D, gun.getMaxSpreadDeg());
        double factor = Mth.lerp(aimQuality, 2.6D, 0.55D);
        if (bot.getDeltaMovement().horizontalDistance() > 0.12D) {
            factor *= 1.25D;
        }
        return base * factor;
    }

    // ---- 开火 ------------------------------------------------------------

    private void shoot() {
        boolean fired = GunFire.fire(bot, gunStack, (float) spreadDeg(), bot.getRandom());
        burstLeft--;
        cooldown = Math.max(1, gun.getFireIntervalTicks());
        if (fired) {
            MobShotSync.send(bot);
            float shotsInBurst = Math.max(1F, profile.burstShots - burstLeft);
            float recoil = (Math.abs(gun.getRecoilPitchDeg()) + Math.abs(gun.getRecoilYawDeg())) * 0.05F;
            aimQuality = Math.max(0F, aimQuality - recoil * (0.6F + shotsInBurst * 0.25F));
        }
        if (burstLeft <= 0) {
            recoveryTicks = profile.recoveryTicks
                    + (profile.suppressive ? bot.getRandom().nextInt(10) : bot.getRandom().nextInt(6));
            burstLeft = 0;
        }
        // 打空停顿（BF：模拟换弹的节奏感）
        if (bot.getRandom().nextFloat() < DRY_PAUSE_CHANCE) {
            dryPause = bot.getRandom().nextInt(20);
        }
        if (gun.getAmmo(gunStack) <= 0) {
            resetBurst();
        }
    }

    private void resetBurst() {
        burstLeft = 0;
        recoveryTicks = Math.max(recoveryTicks, profile == null ? 0 : Math.max(2, profile.recoveryTicks / 2));
    }

    /** 供 HUD / 调试：当前瞄准进度。 */
    public float aimQuality() {
        return aimQuality;
    }
}
