package com.classfront.classfrontmod.blood;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.entity.RecruitEntity;
import com.classfront.classfrontmod.server.corpse.BotCorpseProfiles;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 服务端血渍追踪（玩家与 AI 士兵）。
 *
 * <ul>
 *   <li>中枪（{@link LivingDamageEvent.Post}）：按伤害占最大生命的比例增加血渍（0..1）；</li>
 *   <li>回血（生命值上升）：按回复量消减血渍；满血后还会继续缓慢消退（≈30 秒从满血渍淡完）；</li>
 *   <li>死亡：血渍保留不再消退，并继续同步给周围客户端，供 Sable 布娃娃渲染"带血的尸体"。</li>
 * </ul>
 *
 * <p>血渍量只保存在服务端，通过 {@link ClientboundBloodPacket} 按需推给追踪该实体的玩家。</p>
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID)
public final class BloodSync {

    private static final Map<UUID, Float> BLOOD = new HashMap<>();
    /** 上次记录的生命值，用来检测"回血"。 */
    private static final Map<UUID, Float> LAST_HEALTH = new HashMap<>();

    /** 满血时每 tick 自然消退量：0.0015 × 20 tick ≈ 0.03/s → 满血渍约 33 秒淡完。 */
    private static final float FULL_HEALTH_DECAY = 0.0015F;
    /** 每回复 1 点最大生命比例的血量，消减多少血渍。 */
    private static final float HEAL_DECAY_FACTOR = 0.9F;

    private BloodSync() {
    }

    private static boolean tracked(LivingEntity e) {
        return e instanceof ServerPlayer || e instanceof RecruitEntity;
    }

    /** 该实体在客户端/布娃娃档案里使用的键。 */
    public static UUID profileKey(LivingEntity e) {
        if (e instanceof RecruitEntity) {
            return BotCorpseProfiles.profileIdFor(e.getUUID());
        }
        return e.getUUID();
    }

    public static float bloodOf(LivingEntity e) {
        return BLOOD.getOrDefault(e.getUUID(), 0.0F);
    }

    @SubscribeEvent
    public static void onDamage(LivingDamageEvent.Post event) {
        LivingEntity e = event.getEntity();
        if (!(e.level() instanceof ServerLevel) || !tracked(e)) {
            return;
        }
        float max = Math.max(1.0F, e.getMaxHealth());
        float dmg = Math.max(0.0F, event.getNewDamage());
        float gain = 0.12F + 0.80F * (dmg / max);
        float cur = Math.min(1.0F, bloodOf(e) + gain);
        BLOOD.put(e.getUUID(), cur);
        LAST_HEALTH.put(e.getUUID(), e.getHealth());
        send(e, cur);
    }

    @SubscribeEvent
    public static void onEntityTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof LivingEntity e)) {
            return;
        }
        if (e.level().isClientSide() || !tracked(e)) {
            return;
        }
        float health = e.getHealth();
        float last = LAST_HEALTH.getOrDefault(e.getUUID(), health);
        LAST_HEALTH.put(e.getUUID(), health);

        float cur = bloodOf(e);
        if (e.isDeadOrDying()) {
            return; // 死亡保留血渍，不消退也不再变化
        }
        boolean changed = false;
        if (health > last + 1.0E-4F) {
            float healed = health - last;
            cur = Math.max(0.0F, cur - (healed / Math.max(1.0F, e.getMaxHealth())) * HEAL_DECAY_FACTOR);
            changed = true;
        }
        if (cur > 0.0F && health >= e.getMaxHealth() - 0.01F) {
            cur = Math.max(0.0F, cur - FULL_HEALTH_DECAY);
            changed = true;
        }
        if (!changed) {
            return;
        }
        if (cur <= 0.0F) {
            BLOOD.remove(e.getUUID());
        } else {
            BLOOD.put(e.getUUID(), cur);
        }
        // 消退时每 4 tick 同步一次；刚清空立刻同步
        if (cur <= 0.0F || (e.tickCount & 3) == 0) {
            send(e, cur);
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        BLOOD.clear();
        LAST_HEALTH.clear();
    }

    private static void send(LivingEntity e, float blood) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(e,
                new ClientboundBloodPacket(e.getId(), profileKey(e), blood));
    }
}
