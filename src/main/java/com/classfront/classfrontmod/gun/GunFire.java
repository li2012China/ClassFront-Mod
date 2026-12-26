package com.classfront.classfrontmod.gun;

import com.classfront.classfrontmod.gun.ballistic.BallisticPath;
import com.classfront.classfrontmod.gun.ballistic.EntityHit;
import com.classfront.classfrontmod.gun.ballistic.PelletResult;
import com.classfront.classfrontmod.gun.config.DamageCurve;
import com.classfront.classfrontmod.gun.config.GunConfigs;
import com.classfront.classfrontmod.gun.item.GunItem;
import com.classfront.classfrontmod.gun.network.ClientboundDamagePacket;
import com.classfront.classfrontmod.match.MatchManager;
import com.classfront.classfrontmod.match.MatchStats;
import com.classfront.classfrontmod.gun.network.TracerSync;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import com.classfront.classfrontmod.gun.sound.GunSounds;
import com.classfront.classfrontmod.gun.verify.GunDamageTypes;
import com.classfront.classfrontmod.particle.ModParticleTypes;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * 服务端开火服务：给定射手与散布角，完整模拟一次射击并施加结果。
 *
 * <p>玩家走 {@code ShotVerifier}（先比对客户端上报的命中，反作弊），
 * AI 士兵直接调用 {@link #fire(LivingEntity, ItemStack, float, RandomSource)}。
 * 两者共用这里的弹道模拟与伤害结算，保证玩家与 AI 用的是同一套枪械数值。
 */
public final class GunFire {
    private GunFire() {
    }

    /** 曳光颜色（暖黄白），RGB。 */
    public static final int TRACER_COLOR = 0xFFE08A;

    /**
     * 开一枪（服务端权威）。
     *
     * @param shooter   射手（玩家或 AI）
     * @param stack     枪械物品（会被扣弹）
     * @param spreadDeg 散布半角（度），已包含姿态 / 瞄准质量的影响
     * @return 是否真的打出了一发（换弹中 / 空仓 / 哑火返回 false）
     */
    public static boolean fire(LivingEntity shooter, ItemStack stack, float spreadDeg, RandomSource rng) {
        if (!(stack.getItem() instanceof GunItem gun)) {
            return false;
        }
        if (gun.getReloadFinish(stack) > 0) {
            return false;
        }
        if (!gun.tryFire(shooter, stack)) {
            return false;
        }

        Level level = shooter.level();
        long seed = rng.nextLong();
        List<Vec3> dirs = GunBallistics.pelletDirections(
                shooter.getXRot(), shooter.getYRot(), gun, seed, spreadDeg);
        Vec3 eye = shooter.getEyePosition();
        List<Vec3> origins = new ArrayList<>();
        List<Vec3> ends = new ArrayList<>();
        for (Vec3 dir : dirs) {
            BallisticPath sim = new BallisticPath(level, shooter, null);
            PelletResult res = sim.simulatePellet(eye, dir,
                    gun.getMaxDistance(), gun.getPenetrationLimit());
            applyHits(shooter, level, gun, res);
            if (!res.path().isEmpty()) {
                origins.add(res.path().get(0));
                ends.add(res.path().get(res.path().size() - 1));
            }
        }
        broadcastShot(shooter, level, gun);
        TracerSync.send(shooter, origins, ends, TRACER_COLOR);
        // 统计：仅记真人在「进行中的对局」里打出的子弹（AI 不进个人面板）。
        // 用复合键 GUN_USE_PREFIX 记每把枪的射速，配合 GUN_KILL_PREFIX 在总结屏挑出
        // 「击杀数最多的那把枪」。
        if (shooter instanceof net.minecraft.server.level.ServerPlayer sp) {
            MatchManager mm = MatchManager.get();
            if (mm.isRunning()) {
                mm.mode().players().addPlayerStat(sp.getUUID(), MatchStats.BULLETS, 1);
                mm.mode().players().addPlayerStat(sp.getUUID(), MatchStats.GUN_USE_PREFIX + gun.getGunId(), 1);
            }
        }
        return true;
    }

    /** 把一次射击的命中结算成伤害（穿墙衰减 + 爆头伤害曲线）。 */
    public static void applyHits(LivingEntity shooter, Level level, GunItem gun, PelletResult res) {
        for (EntityHit h : res.entityHits()) {
            applyHit(shooter, level, gun, h, res.traveled());
        }
    }

    /**
     * 结算单条命中。
     *
     * @param traveled 弹丸飞到该命中点时的行程（格）—— 决定伤害曲线取值。
     *                 服务端重放用自己的行程；联机补判客户端上报的命中时，
     *                 用「射眼 → 客户端上报命中点」的距离，与客户端屏幕表现一致。
     */
    public static void applyHit(LivingEntity shooter, Level level, GunItem gun,
                                EntityHit hit, double traveled) {
        DamageCurve curve = GunConfigs.DAMAGE.get(gun.getDamageId());
        if (curve == null) {
            return;
        }
        Entity e = level.getEntity(hit.entityId());
        if (!(e instanceof LivingEntity le) || e == shooter) {
            return;
        }
        double dmg = curve.damageAt(traveled, hit.headshot());
        dmg *= Math.max(0.1, 1.0 - 0.15 * hit.penetration()); // 穿墙衰减
        ResourceKey<DamageType> dt = hit.headshot() ? GunDamageTypes.BULLET_HEADSHOT
                : (hit.throughWall() ? GunDamageTypes.BULLET_WALLBANG : GunDamageTypes.BULLET);
        DamageSource src = level.damageSources().source(dt, shooter);
        le.hurt(src, (float) dmg);
        if (shooter instanceof ServerPlayer sp) {
            sp.connection.send(new ClientboundCustomPayloadPacket(
                    new com.classfront.classfrontmod.gun.network.ClientboundHitmarkerPacket(
                            hit.entityId(), hit.headshot())));
        }
        // 受击方向提示：告诉受害者这一下从哪个方向来（仅真人受害者）
        if (le instanceof ServerPlayer victim) {
            Vec3 vpos = victim.position();
            Vec3 apos = shooter.getEyePosition();
            double dx = apos.x - vpos.x;
            double dy = apos.y - vpos.y;
            double dz = apos.z - vpos.z;
            // 注意：前向向量 forward(yaw) = (-sin yaw, cos yaw)，故「指向攻击者」的 yaw
            // = atan2(-dx, dz)；relYaw 取相对受害者视角的偏航（正值 = 受害者右侧）。
            // 原写法 atan2(-dx, -dz) 把前后/左右都反了，导致受击箭头指向相反方向。
            float absYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            float relYaw = Mth.wrapDegrees(absYaw - victim.getYRot());
            float pitch = (float) Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
            victim.connection.send(new ClientboundCustomPayloadPacket(
                    new ClientboundDamagePacket(relYaw, pitch)));
        }
    }

    /**
     * 枪声广播给附近所有玩家（含射手本人 —— AI 开火时客户端本地没有预测，
     * 声音必须由服务端统一发）。
     */
    public static void broadcastShot(LivingEntity shooter, Level level, GunItem gun) {
        Vec3 at = shooter.getEyePosition();
        level.playSeededSound(null, at.x, at.y, at.z,
                Holder.direct(GunSounds.fire(gun.getGunId())), SoundSource.PLAYERS, 1.0f, 1.0f,
                level.getRandom().nextLong());
        SoundEvent pre = GunSounds.pre(gun.getGunId());
        if (pre != null) {
            level.playSeededSound(null, at.x, at.y, at.z,
                    Holder.direct(pre), SoundSource.PLAYERS, 0.7f, 1.0f, level.getRandom().nextLong());
        }

        // 枪口烟火（仅服务端：发给附近玩家的粒子）
        if (level instanceof ServerLevel sl) {
            Vec3 look = shooter.getLookAngle();
            Vec3 muzzle = at.add(look.scale(0.6));
            sl.sendParticles(ParticleTypes.SMOKE, muzzle.x, muzzle.y, muzzle.z,
                    3, 0.05D, 0.05D, 0.05D, 0.02D);
            // muzzle_flash：寿命 1 tick（≈0.05s），原版 FLAME 太久
            sl.sendParticles(ModParticleTypes.MUZZLE_FLASH.get(), muzzle.x, muzzle.y, muzzle.z,
                    1, 0.02D, 0.02D, 0.02D, 0.01D);
        }
    }
}
