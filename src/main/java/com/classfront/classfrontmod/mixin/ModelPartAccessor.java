package com.classfront.classfrontmod.mixin;

import java.util.List;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.ModelPart.Cube;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 暴露 {@link ModelPart} 私有字段 {@code cubes}。
 *
 * <p>布娃娃渲染必须自己逐个 Cube 编译顶点（不能复用 {@code ModelPart#render}，
 * 因为那些几何是相对 ModelPart 原点的，而刚体位姿在世界坐标），
 * 所以非读这个列表不可。</p>
 */
@Mixin(ModelPart.class)
public interface ModelPartAccessor {
    @Accessor("cubes")
    List<Cube> classfront$cubes();
}
