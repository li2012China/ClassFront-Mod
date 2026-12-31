package com.classfront.classfrontmod.gun.config;

import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * 枪械动画/换弹配置注册表（{@code data/classfrontmod/gun_anim/<gunId>.json}）。
 */
public final class GunAnimConfigs {

    public static final Map<ResourceLocation, GunAnimConfig> BY_ID = new HashMap<>();

    public static final GunConfigReloadListener<GunAnimConfig> LISTENER =
            new GunConfigReloadListener<>("gun_anim", GunAnimConfig.CODEC, BY_ID);

    private GunAnimConfigs() {
    }

    /** 按 gunId（如 {@code gun_kar98k}）取配置；没有配置返回 null（调用方退回默认行为）。 */
    @Nullable
    public static GunAnimConfig get(String gunId) {
        return BY_ID.get(GunConfigs.rl(gunId));
    }
}
