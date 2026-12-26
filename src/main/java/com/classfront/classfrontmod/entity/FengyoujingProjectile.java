package com.classfront.classfrontmod.entity;

import com.classfront.classfrontmod.item.ModItems;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ItemSupplier;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;

public class FengyoujingProjectile extends ThrowableItemProjectile implements ItemSupplier {

    private static final int CLOUD_DURATION = 200;        // 10 秒
    private static final float CLOUD_RADIUS = 3.0F;
    private static final int CLOUD_WAIT_TIME = 10;        // 落地后短暂的"引信"时间
    private static final float CLOUD_RADIUS_ON_USE = -0.15F;

    private static final int BLINDNESS_ON_IMPACT = 140;   // 直接砸中：保留原来那份猛的
    private static final int BLINDNESS_IN_CLOUD = 60;     // 站在雾里会被反复续上

    public FengyoujingProjectile(EntityType<? extends ThrowableItemProjectile> type, Level level) {
        super(type, level);
    }

    public FengyoujingProjectile(LivingEntity shooter, Level level) {
        super(ModEntities.FENGYOUJING_PROJECTILE.get(), shooter, level);
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        super.onHitEntity(result);
        if (level().isClientSide) {
            return;
        }
        if (result.getEntity() instanceof LivingEntity living) {
            living.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, BLINDNESS_ON_IMPACT, 0), getOwner());
        }
        spawnCloud();
        discard();
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        super.onHitBlock(result);
        if (level().isClientSide) {
            return;
        }
        spawnCloud();
        discard();
    }

    /** 砸到东西就炸开一团持续的刺激性药雾。 */
    private void spawnCloud() {
        AreaEffectCloud cloud = new AreaEffectCloud(level(), getX(), getY(), getZ());
        if (getOwner() instanceof LivingEntity owner) {
            cloud.setOwner(owner);
        }
        cloud.setRadius(CLOUD_RADIUS);
        cloud.setRadiusOnUse(CLOUD_RADIUS_ON_USE);
        cloud.setWaitTime(CLOUD_WAIT_TIME);
        cloud.setDuration(CLOUD_DURATION);
        // 半径随时间线性收缩，duration 结束时正好归零，和原版滞留药水一个套路
        cloud.setRadiusPerTick(-CLOUD_RADIUS / (float) CLOUD_DURATION);
        cloud.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, BLINDNESS_IN_CLOUD, 0));
        level().addFreshEntity(cloud);
    }

    @Override
    public Item getDefaultItem() {
        return ModItems.FENGYOUJING.get();
    }
}
