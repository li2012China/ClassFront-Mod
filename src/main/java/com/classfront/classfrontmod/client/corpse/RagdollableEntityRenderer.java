package com.classfront.classfrontmod.client.corpse;

import java.util.Collection;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.NotNull;

/**
 * 允许、并且指导把某个实体的模型拆成布娃娃部位的渲染器。
 *
 * <p>只有实现了这个接口的渲染器才能生成布娃娃 —— 因为「哪些 ModelPart 算一块刚体、走什么纹理、
 * 用什么形状」完全是模型私有的知识，外面猜不出来（也不可能写死在某个假想 aufbau 里）。</p>
 *
 * <p>实现者在 {@link #collectRagdollParts} 里用 {@link CorpseFactory#part} 依次登记部位，
 * 再用 {@link CorpsePart#connect} 把它们接成骨架。</p>
 *
 * @param <T> 实体类型
 */
public interface RagdollableEntityRenderer<T extends LivingEntity> {
    /**
     * @param factory  摆好在死亡姿势变换链里的工厂
     * @param setup    服务端下发的死亡参数（是否喷血 / 烧焦 / 随机自旋 + 击杀冲量）
     * @param entity   正在死亡的实体（客户端实例，此刻仍然在场）
     * @return 这具布娃娃的全部部位
     */
    @NotNull
    Collection<CorpsePart> collectRagdollParts(@NotNull CorpseFactory factory, @NotNull RagdollSetup setup,
                                               @NotNull T entity);
}
