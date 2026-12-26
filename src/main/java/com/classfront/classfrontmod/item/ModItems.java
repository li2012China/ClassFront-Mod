package com.classfront.classfrontmod.item;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.entity.ModEntities;
import net.minecraft.core.Holder;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;

public class ModItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ClassFrontMod.MODID);

    public static final DeferredItem<FengyoujingItem> FENGYOUJING =
            ITEMS.registerItem("fengyoujing", FengyoujingItem::new, new Item.Properties().stacksTo(16));

    public static final DeferredItem<CrowbarItem> CROWBAR =
            ITEMS.registerItem("crowbar", CrowbarItem::new, CrowbarItem.createProperties());

    // ---- 战斗物品栏（BF 固定槽位）：近战 + 8 种投掷物 ----

    /** 近战：战斗刀 → 热键栏 2（按键 3）。 */
    public static final DeferredItem<MeleeItem> COMBAT_KNIFE =
            ITEMS.registerItem("combat_knife", props -> new MeleeItem("combat_knife", MeleeItem.createProperties()));

    /** 破片手雷（可烹饪）。 */
    public static final DeferredItem<GrenadeItem> GRENADE_FRAG =
            ITEMS.registerItem("grenade_frag",
                    props -> new GrenadeItem("grenade_frag", GrenadeType.FRAG, props.stacksTo(8)));
    /** 烟雾弹（可烹饪）。 */
    public static final DeferredItem<GrenadeItem> GRENADE_SMOKE =
            ITEMS.registerItem("grenade_smoke",
                    props -> new GrenadeItem("grenade_smoke", GrenadeType.SMOKE, props.stacksTo(8)));
    /** 燃烧瓶（可烹饪）。 */
    public static final DeferredItem<GrenadeItem> GRENADE_FIRE =
            ITEMS.registerItem("grenade_fire",
                    props -> new GrenadeItem("grenade_fire", GrenadeType.FIRE, props.stacksTo(8)));
    /** 诱饵弹（可烹饪）：落地后定时放假枪声。 */
    public static final DeferredItem<GrenadeItem> GRENADE_DECOY =
            ITEMS.registerItem("grenade_decoy",
                    props -> new GrenadeItem("grenade_decoy", GrenadeType.DECOY, props.stacksTo(8)));
    /** 闪光弹（可烹饪）。 */
    public static final DeferredItem<GrenadeItem> GRENADE_FLASH =
            ITEMS.registerItem("grenade_flash",
                    props -> new GrenadeItem("grenade_flash", GrenadeType.FLASH, props.stacksTo(8)));
    /** 医疗绷带（不可烹饪）：扔在地上奶周围队友。 */
    public static final DeferredItem<GrenadeItem> MEDICAL_BAG =
            ITEMS.registerItem("medical_bag",
                    props -> new GrenadeItem("medical_bag", GrenadeType.MEDICAL_BAG, props.stacksTo(8)));
    /** 弹药箱（不可烹饪）：扔在地上补满范围内所有人的弹药。 */
    public static final DeferredItem<GrenadeItem> AMMO_BOX =
            ITEMS.registerItem("ammo_box",
                    props -> new GrenadeItem("ammo_box", GrenadeType.AMMO_BOX, props.stacksTo(4)));
    /** 地雷（不可烹饪）：落地布设，敌人靠近才炸。 */
    public static final DeferredItem<GrenadeItem> LANDMINE =
            ITEMS.registerItem("landmine",
                    props -> new GrenadeItem("landmine", GrenadeType.LANDMINE, props.stacksTo(4)));

    // ---- 阵营护甲套装：TeamA 西装（Suit） / TeamB 蓝白校服（School uniform）----
    // 四件一套（头/胸/腿/脚），由 DominationGameMode#giveLoadout 按队伍发。
    // 贴图在 textures/models/armor/{suit,school_uniform}_layer_{1,2}.png，图标在 textures/item/*。

    public static final DeferredItem<ArmorItem> SUIT_HELMET =
            armor("suit_helmet", ModArmorMaterials.SUIT, ArmorItem.Type.HELMET);
    public static final DeferredItem<ArmorItem> SUIT_CHESTPLATE =
            armor("suit_chestplate", ModArmorMaterials.SUIT, ArmorItem.Type.CHESTPLATE);
    public static final DeferredItem<ArmorItem> SUIT_LEGGINGS =
            armor("suit_leggings", ModArmorMaterials.SUIT, ArmorItem.Type.LEGGINGS);
    public static final DeferredItem<ArmorItem> SUIT_BOOTS =
            armor("suit_boots", ModArmorMaterials.SUIT, ArmorItem.Type.BOOTS);

    public static final DeferredItem<ArmorItem> SCHOOL_HELMET =
            armor("school_helmet", ModArmorMaterials.SCHOOL_UNIFORM, ArmorItem.Type.HELMET);
    public static final DeferredItem<ArmorItem> SCHOOL_CHESTPLATE =
            armor("school_chestplate", ModArmorMaterials.SCHOOL_UNIFORM, ArmorItem.Type.CHESTPLATE);
    public static final DeferredItem<ArmorItem> SCHOOL_LEGGINGS =
            armor("school_leggings", ModArmorMaterials.SCHOOL_UNIFORM, ArmorItem.Type.LEGGINGS);
    public static final DeferredItem<ArmorItem> SCHOOL_BOOTS =
            armor("school_boots", ModArmorMaterials.SCHOOL_UNIFORM, ArmorItem.Type.BOOTS);

    /** 西装套装，按 头→胸→腿→脚 排列。 */
    public static final List<DeferredItem<ArmorItem>> SUIT_SET =
            List.of(SUIT_HELMET, SUIT_CHESTPLATE, SUIT_LEGGINGS, SUIT_BOOTS);
    /** 蓝白校服套装，按 头→胸→腿→脚 排列。 */
    public static final List<DeferredItem<ArmorItem>> SCHOOL_SET =
            List.of(SCHOOL_HELMET, SCHOOL_CHESTPLATE, SCHOOL_LEGGINGS, SCHOOL_BOOTS);
    /** 两套套装全部物品（注册创造栏用）。 */
    public static final List<DeferredItem<ArmorItem>> ARMOR_ITEMS =
            List.of(SUIT_HELMET, SUIT_CHESTPLATE, SUIT_LEGGINGS, SUIT_BOOTS,
                    SCHOOL_HELMET, SCHOOL_CHESTPLATE, SCHOOL_LEGGINGS, SCHOOL_BOOTS);

    private static DeferredItem<ArmorItem> armor(String name, ArmorMaterial material, ArmorItem.Type type) {
        return ITEMS.registerItem(name,
                props -> new ArmorItem(Holder.direct(material), type, props),
                new Item.Properties());
    }

    // 枪械（BlockFront 全部 96 把）由 ModGuns 注册到同一个 DeferredRegister。
    // 注意：枪械不再有单独的 rifle/shotgun，全部改用 BF 枪械。

    /** 全部投掷物（注册「已拉栓」模型谓词与创造模式标签页时用）。 */
    public static final java.util.List<DeferredItem<GrenadeItem>> GRENADES = java.util.List.of(
            GRENADE_FRAG, GRENADE_SMOKE, GRENADE_FIRE, GRENADE_DECOY,
            GRENADE_FLASH, MEDICAL_BAG, AMMO_BOX, LANDMINE);

    // Tint colours are WHITE on purpose: DeferredSpawnEggItem only registers a colour handler that
    // multiplies the icon by these two colours. Keeping them white means the custom egg texture in
    // textures/item/recruit_spawn_egg.png is drawn exactly as authored (school blue + white spots).
    public static final DeferredItem<DeferredSpawnEggItem> RECRUIT_SPAWN_EGG =
            ITEMS.registerItem("recruit_spawn_egg",
                    properties -> new DeferredSpawnEggItem(ModEntities.RECRUIT, 0xFFFFFF, 0xFFFFFF, properties),
                    new Item.Properties());
}
