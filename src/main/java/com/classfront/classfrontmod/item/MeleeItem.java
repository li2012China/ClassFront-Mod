package com.classfront.classfrontmod.item;

import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * 近战武器，对应 BlockFront 的 {@code uS}。
 *
 * <p>面板数值照 BF：主手 {@code +9 攻击伤害 / -1.4 攻击速度}（玩家基础 1 + 9 = 10 点伤害）。
 * 战斗物品栏里它固定占<b>热键栏 2（按键 3）</b>。</p>
 *
 * <p>不能挖方块（{@code canAttackBlock} 返回 false）—— 对局里一刀下去把地图刨个洞就毁了。</p>
 */
public class MeleeItem extends BFItem {

    /** 主手伤害修饰值（玩家基础 1 + 9 = 面板 10）。 */
    public static final double ATTACK_DAMAGE = 9.0D;
    /** 主手攻速修饰值。 */
    public static final float ATTACK_SPEED = -1.4F;

    public MeleeItem(String name, Properties props) {
        super(name, props);
    }

    /** 攻击属性：只改伤害与攻速。 */
    public static Item.Properties createProperties() {
        return new Item.Properties().attributes(ItemAttributeModifiers.builder()
                .add(Attributes.ATTACK_DAMAGE, new AttributeModifier(
                        Item.BASE_ATTACK_DAMAGE_ID, ATTACK_DAMAGE, AttributeModifier.Operation.ADD_VALUE),
                        EquipmentSlotGroup.MAINHAND)
                .add(Attributes.ATTACK_SPEED, new AttributeModifier(
                        Item.BASE_ATTACK_SPEED_ID, ATTACK_SPEED, AttributeModifier.Operation.ADD_VALUE),
                        EquipmentSlotGroup.MAINHAND)
                .build());
    }

    /** 近战刀不用来挖方块（对局里破坏地形是灾难）。 */
    @Override
    public boolean canAttackBlock(BlockState state, Level level, BlockPos pos, Player player) {
        return false;
    }
}
