package com.classfront.classfrontmod.client.corpse;

import java.util.List;
import net.minecraft.client.model.geom.ModelPart.Cube;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * 部位上的一块几何：同纹理、同缩放、一组 {@link Cube}。
 *
 * <p>一个布娃娃部位常常由多个 {@code ModelPart} 合并而来 —— 比如头部要同时包含
 * {@code head}（皮肤底层）、{@code hat}（第二层）和两者各自的渲染图层。
 * 它们作用是不同的Draw call，故拆成 piece 分别登记，渲染时再按纹理合批。</p>
 *
 * <p>{@code scale} 是「模型像素 → 方块」的单位换算（原版固定 1/16），乘在部位自身的
 * 模型缩放之上。之所以让它跟着 piece 走而不是写死常量，是为了兼容 1/8 等非标准模型。</p>
 *
 * @param basic 是否参与碰撞体尺寸的累积（纯装饰层如第二层盔甲应设为 false）
 */
public record ModelPiece(
        @NotNull PieceKind kind,
        @NotNull ResourceLocation texture,
        @NotNull Vector3fc scale,
        @NotNull List<Cube> cubes) {
    /** 模型标准单位换算：1 模型像素 = 1/16 方块。 */
    public static final float UNIT = 0.0625F;
    public static final Vector3fc UNIT_SCALE = new Vector3f(UNIT, UNIT, UNIT);

    public static ModelPiece basic(ResourceLocation texture, List<Cube> cubes) {
        return new ModelPiece(PieceKind.BASIC, texture, UNIT_SCALE, cubes);
    }

    public static ModelPiece decor(ResourceLocation texture, List<Cube> cubes) {
        return new ModelPiece(PieceKind.DECOR, texture, UNIT_SCALE, cubes);
    }
}
