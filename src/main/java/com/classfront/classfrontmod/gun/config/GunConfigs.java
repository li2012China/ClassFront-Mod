package com.classfront.classfrontmod.gun.config;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddReloadListenerEvent;

import java.util.HashMap;
import java.util.Map;

/**
 * 三类枪械数据驱动的全局注册表（热重载）。加载进静态 Map，便于运行时按 id 查询。
 */
public final class GunConfigs {
    public static final Map<ResourceLocation, DamageCurve> DAMAGE = new HashMap<>();
    public static final Map<ResourceLocation, SpreadConfig> SPREAD = new HashMap<>();
    public static final Map<ResourceLocation, PelletPattern> PATTERN = new HashMap<>();

    public static final GunConfigReloadListener<DamageCurve> DAMAGE_LISTENER =
            new GunConfigReloadListener<>("gun_damage_configs", DamageCurve.CODEC, DAMAGE);
    public static final GunConfigReloadListener<SpreadConfig> SPREAD_LISTENER =
            new GunConfigReloadListener<>("gun_spread/configs", SpreadConfig.CODEC, SPREAD);
    public static final GunConfigReloadListener<PelletPattern> PATTERN_LISTENER =
            new GunConfigReloadListener<>("gun_spread/patterns", PelletPattern.CODEC, PATTERN);

    private GunConfigs() {
    }

    @EventBusSubscriber(modid = ClassFrontMod.MODID, bus = EventBusSubscriber.Bus.MOD)
    public static final class Registrar {
        @SubscribeEvent
        public static void onAddReloadListeners(AddReloadListenerEvent event) {
            event.addListener(DAMAGE_LISTENER);
            event.addListener(SPREAD_LISTENER);
            event.addListener(PATTERN_LISTENER);
            event.addListener(GunAnimConfigs.LISTENER);
        }
    }

    public static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, path);
    }
}
