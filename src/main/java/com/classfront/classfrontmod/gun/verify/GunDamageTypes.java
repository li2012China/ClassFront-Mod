package com.classfront.classfrontmod.gun.verify;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageType;

/** 自定义伤害类型（普通 / 爆头 / 穿墙），用于死亡消息区分。 */
public final class GunDamageTypes {
    public static final ResourceKey<DamageType> BULLET = key("bullet");
    public static final ResourceKey<DamageType> BULLET_HEADSHOT = key("bullet_headshot");
    public static final ResourceKey<DamageType> BULLET_WALLBANG = key("bullet_wallbang");

    private static ResourceKey<DamageType> key(String n) {
        return ResourceKey.create(Registries.DAMAGE_TYPE,
                ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, n));
    }
}
