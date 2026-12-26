package com.classfront.classfrontmod.client.corpse;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.entity.LivingEntity;

/**
 * 让外部能调 {@code LivingEntityRenderer#setupRotations} 的后门。
 *
 * <p>那个方法是 {@code protected} 的，而客户端必须在「和原版渲染完全一致的变换链」下摆模型，
 * 否则布娃娃的出生位置会和死亡瞬间的模型差一大截。与其配 AccessTransformer，
 * 不如让渲染器的 mixin 实现类直接转发 —— 它继承 {@code LivingEntityRenderer}，
 * 天然拥有访问权，也不存在任何跨包 reflect。</p>
 */
public interface SetupRotationsInvoker {
    /**
     * @param entity      正在死亡的实体
     * @param poseStack   已经平移到实体渲染位置的 PoseStack
     * @param ticks       tickCount + partialTick
     * @param yaw         插值后的身体朝向
     * @param partialTick 帧插值系数
     * @param scale       实体缩放
     */
    void classfront$setupRotations(LivingEntity entity, PoseStack poseStack, float ticks, float yaw,
                                   float partialTick, float scale);
}
