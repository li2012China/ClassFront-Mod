package com.classfront.classfrontmod.entity;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public class ModEntities {
    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(Registries.ENTITY_TYPE, ClassFrontMod.MODID);

    public static final DeferredHolder<EntityType<?>, EntityType<FengyoujingProjectile>> FENGYOUJING_PROJECTILE =
            ENTITY_TYPES.register("fengyoujing_projectile", () ->
                    EntityType.Builder.<FengyoujingProjectile>of(FengyoujingProjectile::new, MobCategory.MISC)
                            .sized(0.25F, 0.25F)
                            .clientTrackingRange(4)
                            .updateInterval(20)
                            .build("fengyoujing_projectile"));

    /**
     * 被扔出去的投掷物（手雷 / 燃烧瓶 / 地雷 / 绷带 / 弹药箱）。
     *
     * <p>飞行中的实体需要高频同步，否则轨迹会一顿一顿的：{@code updateInterval(2)}（每 2 tick
     * 一包）+ 客户端插值已经够用，再密就是纯浪费带宽。</p>
     */
    public static final DeferredHolder<EntityType<?>, EntityType<ThrownGrenadeEntity>> THROWN_GRENADE =
            ENTITY_TYPES.register("thrown_grenade", () ->
                    EntityType.Builder.<ThrownGrenadeEntity>of(ThrownGrenadeEntity::new, MobCategory.MISC)
                            .sized(0.25F, 0.25F)
                            .clientTrackingRange(10)
                            .updateInterval(2)
                            .build("thrown_grenade"));

    public static final DeferredHolder<EntityType<?>, EntityType<RecruitEntity>> RECRUIT =
            ENTITY_TYPES.register("recruit", () ->
                    EntityType.Builder.<RecruitEntity>of(RecruitEntity::new, MobCategory.MISC)
                            .sized(0.6F, 1.8F)
                            .clientTrackingRange(8)
                            .build("recruit"));

    /**
     * 尸体视角用的锚点实体。
     *
     * <p>它是一个纯客户端对象：服务端从不产出它，也不会同步它，这里注册只是为了得到一个合法的
     * {@link EntityType}。因此尺寸为 0、不追踪、不保存 —— 尽量把副作用压到最小。</p>
     */
    public static final DeferredHolder<EntityType<?>, EntityType<CorpseCameraEntity>> CORPSE_CAMERA =
            ENTITY_TYPES.register("corpse_camera", () ->
                    EntityType.Builder.<CorpseCameraEntity>of(CorpseCameraEntity::new, MobCategory.MISC)
                            .sized(0.0F, 0.0F)
                            .noSummon()
                            .noSave()
                            .clientTrackingRange(0)
                            .updateInterval(Integer.MAX_VALUE)
                            .build("corpse_camera"));
}
