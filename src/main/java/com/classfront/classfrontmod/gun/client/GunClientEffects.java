package com.classfront.classfrontmod.gun.client;

import com.classfront.classfrontmod.client.audio.SpatialAudio;
import com.classfront.classfrontmod.client.audio.SpatialSoundInstance;
import com.classfront.classfrontmod.gun.GunBallistics;
import com.classfront.classfrontmod.gun.ShotSeeds;
import com.classfront.classfrontmod.gun.ballistic.BallisticPath;
import com.classfront.classfrontmod.gun.ballistic.BallisticSink;
import com.classfront.classfrontmod.gun.ballistic.BlockImpact;
import com.classfront.classfrontmod.gun.ballistic.EntityHit;
import com.classfront.classfrontmod.gun.ballistic.PelletResult;
import com.classfront.classfrontmod.gun.item.GunItem;
import com.classfront.classfrontmod.gun.network.ServerboundShotPacket;
import com.classfront.classfrontmod.gun.sound.GunSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 客户端本地表现：枪口火焰、后坐力、枪声（射击零延迟手感） + 发送射击包给服务端。
 * 仅客户端加载（被 GunClientInput / GunKeyBindings 引用）。
 */
public final class GunClientEffects {
    private GunClientEffects() {
    }

    /**
     * 本地开火表现 + 上报服务端。
     *
     * @return 是否真的打出了一发（false = 换弹中 / 无弹 / 哑火，此时不该占满整个射速间隔）
     */
    public static boolean fire(LocalPlayer player, ClientLevel level, GunItem gun, ItemStack stack,
                               long clientTick, float spreadScale) {
        // 本地预测：无弹 / 换弹中 / 哑火则不表现，改成空仓击发声（BF 的 dryfire）
        if (!gun.tryFire(player, stack)) {
            if (gun.getReloadFinish(stack) == 0) {
                playDryFire(player, level, gun, clientTick);
            }
            return false;
        }
        Vec3 eye = player.getEyePosition();
        long seed = ShotSeeds.of(player.getUUID(), clientTick);
        List<Vec3> dirs = GunBallistics.pelletDirections(player.getXRot(), player.getYRot(),
                gun, seed, spreadScale);

        BallisticPath sim = new BallisticPath(level, player, new ClientBallisticSink(level));
        List<PelletResult> results = new ArrayList<>();
        for (Vec3 d : dirs) {
            results.add(sim.simulatePellet(eye, d, gun.getMaxDistance(), gun.getPenetrationLimit()));
        }

        // 立即本地表现：后坐力 + 枪声（枪口火焰改由 GunItemRenderer 画在枪械模型的 muzzleflash 骨骼上）
        // 后坐力改为渐进施加 + 停火回落（GunRecoil），不再一帧硬跳 1.5°
        GunRecoil.onFire(gun, clientTick);
        playFireSounds(player, level, gun, clientTick);

        // 发送射击包给服务端（服务端将同种子重放校验）
        List<ServerboundShotPacket.PelletReport> reports = new ArrayList<>();
        for (PelletResult r : results) {
            reports.add(new ServerboundShotPacket.PelletReport(reports.size(), r.entityHits(), r.blockImpacts()));
        }
        ServerboundShotPacket packet = new ServerboundShotPacket(eye, player.getXRot(), player.getYRot(),
                spreadScale, 0f, clientTick, reports);
        if (Minecraft.getInstance().getConnection() != null) {
            Minecraft.getInstance().getConnection().send(new ServerboundCustomPayloadPacket(packet));
        }
        return true;
    }

    /**
     * 枪声 = fire（爆响）+ pre（击锤/枪机机械音，BF 两声叠加出层次）。
     * 栓动枪额外延迟一拍补拉栓音（BF 的 fire 动画在 ~0.33 处拉栓）。
     */
    private static void playFireSounds(LocalPlayer player, ClientLevel level, GunItem gun, long clientTick) {
        String gunId = gun.getGunId();
        float pitch = 1.0f + (player.getRandom().nextFloat() * 2 - 1) * 0.02f;
        SoundEvent shot = GunSounds.fire(gunId);
        checkSoundLoaded(shot);
        level.playSound(player, player.blockPosition(), shot,
                SoundSource.MASTER, 1.0f, pitch);
        SoundEvent pre = GunSounds.pre(gunId);
        if (pre != null) {
            level.playSound(player, player.blockPosition(), pre, SoundSource.MASTER, 0.7f, pitch);
        }
        if (GunSounds.bolt(gunId) != null) {
            pendingBoltGun = gunId;
            pendingBoltTick = clientTick + BOLT_DELAY_TICKS;
        }
    }

    private static boolean soundChecked = false;

    /**
     * 自检：第一次开火时确认该音效真的被 sounds.json 收录。
     * 没收录就在聊天栏提示一次，省得“开枪没声”时无从下手。
     */
    private static void checkSoundLoaded(@Nullable SoundEvent event) {
        if (soundChecked || event == null) {
            return;
        }
        soundChecked = true;
        Minecraft mc = Minecraft.getInstance();
        if (mc.getSoundManager() == null || mc.player == null) {
            return;
        }
        if (!mc.getSoundManager().getAvailableSounds().contains(event.getLocation())) {
            mc.player.displayClientMessage(Component.literal(
                    "[ClassFront] 音效未加载：" + event.getLocation()), false);
        }
    }

    /** 空仓击发（dryfire）最小间隔 tick，避免按住左键时每 tick 咔哒一声。 */
    private static final long DRY_FIRE_COOLDOWN = 12L;
    private static long lastDryFireTick = Long.MIN_VALUE / 4;

    /** 空仓 / 哑火时播的击发声，按散布类别挑 BF 的变体（rifle/smg/pistol...）。 */
    private static void playDryFire(LocalPlayer player, ClientLevel level, GunItem gun, long clientTick) {
        if (clientTick - lastDryFireTick < DRY_FIRE_COOLDOWN) {
            return;
        }
        lastDryFireTick = clientTick;
        String cat = gun.getSpreadId().getPath();
        String variant = switch (cat) {
            case "smg", "smg_rapid" -> "smg";
            case "lmg" -> "lmg";
            case "mg", "mg_rapid", "mg_type_92" -> "mg";
            case "pistol" -> "pistol";
            case "revolver" -> "revolver";
            case "shotgun" -> "shotgun";
            case "carbine", "m1_carbine" -> "carbine";
            case "at" -> "at";
            default -> "rifle";
        };
        SoundEvent dry = GunSounds.shared("dryfire/" + variant);
        if (dry != null) {
            level.playSound(player, player.blockPosition(), dry, SoundSource.MASTER, 0.8f, 1.0f);
        }
    }

    /** 栓动枪拉栓音延迟（tick）。 */
    private static final long BOLT_DELAY_TICKS = 8L;
    private static String pendingBoltGun = null;
    private static long pendingBoltTick = Long.MIN_VALUE;

    /** 每 tick 由 GunClientInput 驱动：到点补播拉栓音。 */
    public static void tickClient(long clientTick) {
        if (pendingBoltGun == null || clientTick < pendingBoltTick) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) {
            SoundEvent bolt = GunSounds.bolt(pendingBoltGun);
            if (bolt != null) {
                player.level().playSound(player, player.blockPosition(), bolt,
                        SoundSource.MASTER, 0.9f, 1.0f);
            }
        }
        pendingBoltGun = null;
    }

    /** 命中反馈剩余时间（毫秒），HUD 用它切换红色准星。 */
    private static long hitmarkerUntil = 0L;
    private static boolean hitmarkerHeadshot = false;
    private static final long HITMARKER_MS = 220L;

    public static void onHitmarker(int entityId, boolean headshot) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getSoundManager() != null) {
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f));
        }
        hitmarkerHeadshot = headshot;
        hitmarkerUntil = System.currentTimeMillis() + (headshot ? HITMARKER_MS * 2 : HITMARKER_MS);
    }

    public static boolean isHitmarkerActive() {
        return System.currentTimeMillis() < hitmarkerUntil;
    }

    public static boolean isHitmarkerHeadshot() {
        return isHitmarkerActive() && hitmarkerHeadshot;
    }

    /**
     * 服务端权威弹匣状态回写：本弹匣剩余发数 + 换弹剩余 tick。
     * 客户端本地预测可能与服务端不一致（射击被拒、哑火、换弹），这里以服务端为准覆盖。
     */
    public static void onAmmoState(int ammo, int reserve, int reloadRemaining) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) {
            return;
        }
        ItemStack stack = player.getMainHandItem();
        if (!(stack.getItem() instanceof GunItem gun)) {
            return;
        }
        int ammoBefore = gun.getAmmo(stack);
        gun.setAmmo(stack, ammo);
        gun.setReserve(stack, reserve);
        // 换弹时间戳用客户端自己的 gameTime 换算，避免客户端/服务端时间轴差异。
        // 同时重建 reloadStart/reloadTotal：动画序列以 reloadStart 为锚点、HUD 进度条按 reloadTotal 算。
        long now = mc.level == null ? 0 : mc.level.getGameTime();
        if (reloadRemaining > 0) {
            int total = Math.max(gun.reloadDurationTicks(stack, ammoBefore), reloadRemaining);
            gun.setReloadTiming(stack, now, now + reloadRemaining, total);
        } else {
            gun.setReloadTiming(stack, 0L, 0L, 0);
        }
    }

    /**
     * AI 士兵开火：让客户端手里那把枪播一次 fire 动画。
     * 枪械动画由 {@code GunItem#animPredicate} 读 ItemStack 上的 lastFire 驱动，
     * 而 AI 的弹药状态不会同步到客户端，所以这里在本地打一次时间戳即可
     * （只影响本客户端的动画表现，不影响任何权威状态）。
     */
    public static void onMobShot(int entityId) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        if (!(mc.level.getEntity(entityId) instanceof LivingEntity mob)) {
            return;
        }
        ItemStack stack = mob.getItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND);
        if (stack.getItem() instanceof GunItem gun) {
            gun.setLastFire(stack, mc.level.getGameTime());
            playDistantTail(mc, mob, gun);
        }
    }

    /** 超过这个距离才补远距离尾音 —— 近处本来就有正常的那声，别叠成双响。 */
    private static final double DISTANT_TAIL_RANGE = 40.0D;
    private static final float DISTANT_TAIL_VOLUME = 0.3F;
    /** 尾音最小间隔（tick）：机枪连发时不至于糊成一片。 */
    private static final long DISTANT_TAIL_COOLDOWN = 5L;
    private static long lastDistantTailTick = Long.MIN_VALUE;

    /**
     * 远处 AI 开枪时的补充尾音。
     *
     * <p>服务端广播用的是线性衰减，超过 72 格基本听不见；这里用
     * {@link SpatialSoundInstance}（{@code Attenuation.NONE}）再补一层：多远都听得见，
     * 但保留左右方位感，且越远音调越低（高频先被空气吃掉）。
     * 这一层还会吃到 {@link SpatialAudio} 的遮挡低通，所以隔着一栋楼就是闷响。</p>
     */
    private static void playDistantTail(Minecraft mc, LivingEntity shooter, GunItem gun) {
        LocalPlayer self = mc.player;
        if (self == null || self == shooter) {
            return;
        }
        double distance = self.distanceTo(shooter);
        if (distance < DISTANT_TAIL_RANGE) {
            return;
        }
        long now = mc.level == null ? 0 : mc.level.getGameTime();
        if (now - lastDistantTailTick < DISTANT_TAIL_COOLDOWN) {
            return;
        }
        lastDistantTailTick = now;
        SoundEvent shot = GunSounds.fire(gun.getGunId());
        if (shot == null) {
            return;
        }
        float falloff = (float) Mth.clamp(1.0D - (distance - DISTANT_TAIL_RANGE) / 120.0D, 0.2D, 1.0D);
        Vec3 at = shooter.position().add(0.0D, shooter.getEyeHeight() * 0.7D, 0.0D);
        SpatialSoundInstance.playAt(shot, SoundSource.MASTER, at, DISTANT_TAIL_VOLUME * falloff, 0.62F + 0.2F * falloff);
    }

    /** 弹道命中时的本地粒子特效。 */
    private static final class ClientBallisticSink implements BallisticSink {
        private final ClientLevel level;

        ClientBallisticSink(ClientLevel level) {
            this.level = level;
        }

        @Override
        public void onEntityHit(EntityHit hit) {
            if (level != null) {
                level.addParticle(ParticleTypes.CRIT, hit.hitPos().x, hit.hitPos().y, hit.hitPos().z, 0, 0, 0);
            }
        }

        @Override
        public void onBlockImpact(BlockImpact impact) {
            if (level != null) {
                level.addParticle(ParticleTypes.SMOKE, impact.hitPos().x, impact.hitPos().y, impact.hitPos().z, 0, 0, 0);
            }
        }
    }
}
