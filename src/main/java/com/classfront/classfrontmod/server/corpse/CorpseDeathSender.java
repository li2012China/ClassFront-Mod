package com.classfront.classfrontmod.server.corpse;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.client.corpse.ClientboundRagdollPacket;
import com.classfront.classfrontmod.client.corpse.RagdollSetup;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;
import org.joml.Vector3f;

/**
 * 服务端唯一需要为尸体系统做的事：在实体死亡的那一刻，向看得见它的玩家发一个几十字节的参数包。
 *
 * <p>这里<b>不</b>做任何模拟：既不算姿势也不算位移，只是把「死因」翻译成客户端需要的几个开关
 * 和一条击杀冲量。冲量按「伤害来源 → 死者」的方向给，所以尸体总是顺着中弹的方向飞出去；
 * 距离越近推力越大，爆炸则额外放大。</p>
 *
 * <p>之所以每个客户端自己算：物理状态随时间连续变化，要同步就得每 tick 给所有观众发几十个刚体的
 * 位姿（每具尸体 ~50 个 float），那流量会直接把服务器打死。而客户端独立模拟的结果即使有细微差异，
 * 玩家也察觉不到 —— 尸体本来就是不完全确定的东西。</p>
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID)
public final class CorpseDeathSender {
    /** 近距离击杀的最大推力（格/秒），按 1/距离 衰减。 */
    private static final double BASE_STRENGTH = 4.0;
    private static final double MAX_STRENGTH = 8.0;
    private static final double EXPLOSION_MULTIPLIER = 2.5;

    private CorpseDeathSender() {
    }

    /**
     * ★ 优先级 LOWEST：必须排在 {@code MatchEvents.onLivingDeath}（HIGHEST，决定「进入倒地」还是「真死」）之后。
     * 否则单位首次被打到 0 血、进入倒地的那一瞬间就会先生成一具尸体，之后彻底死亡再留一具 → 两具卡在一起。
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(@NotNull LivingDeathEvent event) {
        // 死亡事件被取消（例如进入「倒地」而不是真死）：不生成任何尸体
        if (event.isCanceled()) {
            return;
        }
        LivingEntity dead = event.getEntity();
        if (!(dead.level() instanceof ServerLevel serverLevel) || dead.level().isClientSide) {
            return;
        }
        // 兜底：仍处于倒地状态的单位（正在切倒地 / 被处决前）绝不生成尸体
        if (com.classfront.classfrontmod.match.DownedManager.get().isDowned(dead)) {
            return;
        }
        // 倒地彻底死亡时，布娃娃已经由 SableDownedRagdoll.detach 转成无人尸体，别再生成第二具
        if (SableCorpseSpawner.consumeSkip(dead.getUUID())) {
            return;
        }
        DamageSource source = event.getSource();
        Holder<DamageType> type = source.typeHolder();
        // Burns, explosions, falls — 死因决定了布娃娃外观上的两个开关
        boolean explosive = type.is(DamageTypeTags.IS_EXPLOSION);
        boolean burned = type.is(DamageTypeTags.IS_FIRE) || dead.isOnFire();
        boolean bleeding = !burned && !explosive;
        Vector3f impulse = impulse(source, dead, explosive);
        // 优先交给 Sable: Ragdolls 的服务端物理布娃娃（玩家与 AI 士兵都支持）。
        // 装上 Sable 之后旧的「客户端各自模拟」尸体包不再发送，避免出现两具尸体。
        if (SableCorpseSpawner.spawnCorpse(dead,
                new Vec3(impulse.x, impulse.y, impulse.z).add(dead.getDeltaMovement()))) {
            return;
        }
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(dead,
                new ClientboundRagdollPacket(dead.getId(),
                        new RagdollSetup(bleeding, burned, explosive, impulse)));
    }

    /** 从伤害来源推算击杀方向上的冲量。 */
    @NotNull
    private static Vector3f impulse(@NotNull DamageSource source, @NotNull LivingEntity dead, boolean explosive) {
        Vec3 origin = source.getSourcePosition();
        if (origin == null) {
            return new Vector3f();
        }
        Vec3 delta = dead.position().subtract(origin);
        double length = delta.length();
        if (length < 1.0E-3) {
            return new Vector3f();
        }
        double strength = Mth.clamp(BASE_STRENGTH / length, 0.0, MAX_STRENGTH);
        if (explosive) {
            strength *= EXPLOSION_MULTIPLIER;
        }
        return new Vector3f((float) (delta.x / length * strength),
                (float) (delta.y / length * strength),
                (float) (delta.z / length * strength));
    }
}
