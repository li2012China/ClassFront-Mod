package com.classfront.classfrontmod.item;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tiers;

/**
 * 撬棍 —— 重型近战武器。
 * <p>
 * 面板攻击伤害 8（玩家基础 1 + 7），攻速比剑更慢，打起来更"沉"。
 * 材质沿用铁级：耐久 250、可用铁锭修复、可附魔（锋利/击退等按剑的规则生效）。
 */
public class CrowbarItem extends SwordItem {

    /** 攻速修饰值：4.0 - 2.8 = 1.2 次/秒（铁剑是 -2.4，斧头是 -3.2）。 */
    public static final float ATTACK_SPEED = -2.8F;

    /** 伤害修饰值：5 + 铁级加成 2 = 7，加上玩家基础 1 即为面板 8。 */
    private static final int ATTACK_DAMAGE = 5;

    public CrowbarItem(Item.Properties properties) {
        super(Tiers.IRON, properties);
    }

    /** 物品属性：只改伤害与攻速，其余沿用铁剑。 */
    public static Item.Properties createProperties() {
        return new Item.Properties()
                .attributes(SwordItem.createAttributes(Tiers.IRON, ATTACK_DAMAGE, ATTACK_SPEED));
    }
}
