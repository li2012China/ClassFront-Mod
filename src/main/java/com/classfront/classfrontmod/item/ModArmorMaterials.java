package com.classfront.classfrontmod.item;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;

import java.util.List;
import java.util.Map;

/**
 * 本模组的护甲材质：阵营套装用。
 *
 * <p><b>不注册进任何注册表</b> —— 1.21.1 的 {@link ArmorItem} 只吃
 * {@code Holder<ArmorMaterial>}，用 {@link Holder#direct} 包一层静态实例即可，
 * 省掉一整套 datapack 化的护甲材质注册。</p>
 *
 * <p>贴图走原版护甲分层约定：{@code textures/models/armor/<id>_layer_1.png}
 * （头盔 / 胸甲 / 靴子）与 {@code _layer_2.png}（护腿）。防护值一律按皮革给，
 * <b>只换外观、不换数值</b>。</p>
 */
public final class ModArmorMaterials {

    private ModArmorMaterials() {
    }

    /** TeamA 的西装套装。 */
    public static final ArmorMaterial SUIT = create("suit");
    /** TeamB 的蓝白校服套装。 */
    public static final ArmorMaterial SCHOOL_UNIFORM = create("school_uniform");

    private static ArmorMaterial create(String name) {
        return new ArmorMaterial(
                // 与皮革一致：头盔 1 / 胸甲 3 / 护腿 2 / 靴子 1（BODY 是狼铠，一并给上）
                Map.of(
                        ArmorItem.Type.HELMET, 1,
                        ArmorItem.Type.CHESTPLATE, 3,
                        ArmorItem.Type.LEGGINGS, 2,
                        ArmorItem.Type.BOOTS, 1,
                        ArmorItem.Type.BODY, 3),
                15,
                SoundEvents.ARMOR_EQUIP_LEATHER,
                () -> Ingredient.of(Items.LEATHER),
                List.of(new ArmorMaterial.Layer(
                        ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, name))),
                0.0F,
                0.0F);
    }
}
