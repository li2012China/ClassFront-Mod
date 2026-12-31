package com.classfront.classfrontmod.client.blood;

import com.classfront.classfrontmod.ClassFrontMod;
import com.mojang.authlib.GameProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 客户端血渍缓存：由 {@code ClientboundBloodPacket} 更新。
 *
 * <p>两张表：按实体 id（活体渲染层用）与按档案 UUID（Sable 布娃娃部件用）。</p>
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class ClientBlood {

    private static final Map<Integer, Float> BY_ENTITY = new ConcurrentHashMap<>();
    private static final Map<UUID, Float> BY_PROFILE = new ConcurrentHashMap<>();
    private static ClientLevel lastLevel;

    private ClientBlood() {
    }

    public static void onPacket(int entityId, UUID profileId, float blood) {
        float v = Math.max(0.0F, Math.min(1.0F, blood));
        BY_ENTITY.put(entityId, v);
        if (profileId != null) {
            BY_PROFILE.put(profileId, v);
        }
    }

    /** 活体（玩家 / AI 士兵）当前血渍量 0..1。 */
    public static float get(LivingEntity entity) {
        return BY_ENTITY.getOrDefault(entity.getId(), 0.0F);
    }

    /** 按档案 UUID 取血渍（Sable 布娃娃部件）。 */
    public static float bloodOfProfile(GameProfile profile) {
        if (profile == null) {
            return 0.0F;
        }
        return BY_PROFILE.getOrDefault(profile.getId(), 0.0F);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != lastLevel) {
            lastLevel = level;
            BY_ENTITY.clear();
            BY_PROFILE.clear();
        }
    }
}
