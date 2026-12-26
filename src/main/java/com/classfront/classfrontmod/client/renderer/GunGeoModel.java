package com.classfront.classfrontmod.client.renderer;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.gun.item.GunItem;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

/**
 * 枪械 Geo 模型。所有枪共用一个实例：资源路径由 {@link GunItem#getGunId()} 动态决定，
 * 走 BlockFront 的目录约定（geo/item、animations/item、textures/item）。
 */
public final class GunGeoModel extends GeoModel<GunItem> {

    @Override
    public ResourceLocation getModelResource(GunItem gun) {
        return ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID,
                "geo/item/" + gun.getGunId() + ".geo.json");
    }

    @Override
    public ResourceLocation getTextureResource(GunItem gun) {
        return ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID,
                "textures/item/" + gun.getGunId() + ".png");
    }

    @Override
    public ResourceLocation getAnimationResource(GunItem gun) {
        return ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID,
                "animations/item/" + gun.getGunId() + ".animation.json");
    }
}
