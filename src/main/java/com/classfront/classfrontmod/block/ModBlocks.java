package com.classfront.classfrontmod.block;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.item.ModItems;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DoubleHighBlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public class ModBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ClassFrontMod.MODID);

    public static final DeferredBlock<RadioBlock> RADIO = BLOCKS.registerBlock("radio", RadioBlock::new,
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(1.5F)
                    .sound(SoundType.WOOD)
                    .noOcclusion()
                    .lightLevel(RadioBlock::lightEmission));

    public static final DeferredItem<BlockItem> RADIO_ITEM = ModItems.ITEMS.registerSimpleBlockItem("radio", RADIO);

    public static final DeferredBlock<BroadcastBellBlock> BROADCAST_BELL = BLOCKS.registerBlock("broadcast_bell",
            BroadcastBellBlock::new,
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(1.5F)
                    .sound(SoundType.METAL)
                    .noOcclusion());

    public static final DeferredItem<BlockItem> BROADCAST_BELL_ITEM =
            ModItems.ITEMS.registerSimpleBlockItem("broadcast_bell", BROADCAST_BELL);

    // ---- 门（占两格的 DoorBlock，必须配 DoubleHighBlockItem 才能正确放置上下两半）----
    // 复用原版的 BlockSetType 而不是自建：铜＝金属声但能手开（正合适教室钢门），
    // 橡木/深色橡木＝木门（可手开、可被风弹吹开）。
    private static BlockBehaviour.Properties doorProps(MapColor color) {
        return BlockBehaviour.Properties.of()
                .mapColor(color)
                .strength(3.0F)
                .noOcclusion()
                .pushReaction(PushReaction.DESTROY);
    }

    public static final DeferredBlock<DoorBlock> CLASSROOM_DOOR =
            BLOCKS.registerBlock("classroom_door", p -> new DoorBlock(BlockSetType.COPPER, p), doorProps(MapColor.METAL));

    public static final DeferredBlock<DoorBlock> DIAMOND_GLASS_DOOR =
            BLOCKS.registerBlock("diamond_glass_door", p -> new DoorBlock(BlockSetType.OAK, p), doorProps(MapColor.WOOD));

    public static final DeferredBlock<DoorBlock> WOOD_WINDOW_DOOR =
            BLOCKS.registerBlock("wood_window_door", p -> new DoorBlock(BlockSetType.DARK_OAK, p), doorProps(MapColor.WOOD));

    public static final DeferredItem<DoubleHighBlockItem> CLASSROOM_DOOR_ITEM =
            ModItems.ITEMS.registerItem("classroom_door",
                    p -> new DoubleHighBlockItem(CLASSROOM_DOOR.get(), p), new Item.Properties());

    public static final DeferredItem<DoubleHighBlockItem> DIAMOND_GLASS_DOOR_ITEM =
            ModItems.ITEMS.registerItem("diamond_glass_door",
                    p -> new DoubleHighBlockItem(DIAMOND_GLASS_DOOR.get(), p), new Item.Properties());

    public static final DeferredItem<DoubleHighBlockItem> WOOD_WINDOW_DOOR_ITEM =
            ModItems.ITEMS.registerItem("wood_window_door",
                    p -> new DoubleHighBlockItem(WOOD_WINDOW_DOOR.get(), p), new Item.Properties());

    // ---- 配电室门（警示斜纹 + 红把手，铜质手开门，复用原版门模板）----
    public static final DeferredBlock<DoorBlock> SWITCHROOM_DOOR =
            BLOCKS.registerBlock("switchroom_door", p -> new DoorBlock(BlockSetType.COPPER, p), doorProps(MapColor.METAL));

    public static final DeferredItem<DoubleHighBlockItem> SWITCHROOM_DOOR_ITEM =
            ModItems.ITEMS.registerItem("switchroom_door",
                    p -> new DoubleHighBlockItem(SWITCHROOM_DOOR.get(), p), new Item.Properties());

    // ---- 电铃（壁挂小铃盒，吸附墙面，右键响铃）----
    // ---- 校门玻璃门（深灰边框 + 整面玻璃 + 蓝色校牌横条 + 通高银把手）----
    public static final DeferredBlock<DoorBlock> CAMPUS_GLASS_DOOR =
            BLOCKS.registerBlock("campus_glass_door", p -> new DoorBlock(BlockSetType.OAK, p), doorProps(MapColor.METAL));

    public static final DeferredItem<DoubleHighBlockItem> CAMPUS_GLASS_DOOR_ITEM =
            ModItems.ITEMS.registerItem("campus_glass_door",
                    p -> new DoubleHighBlockItem(CAMPUS_GLASS_DOOR.get(), p), new Item.Properties());

    // ---- Blowoo 屏（壁挂教学一体机，3宽×2高共6块，bl 为锚点）----
    public static final DeferredBlock<BlowooScreenBlock> BLOWOO_SCREEN =
            BLOCKS.registerBlock("blowoo_screen", BlowooScreenBlock::new,
                    BlockBehaviour.Properties.of()
                            .mapColor(MapColor.METAL)
                            .strength(1.5F)
                            .sound(SoundType.METAL)
                            .noOcclusion());

    public static final DeferredItem<BlockItem> BLOWOO_SCREEN_ITEM =
            ModItems.ITEMS.registerSimpleBlockItem("blowoo_screen", BLOWOO_SCREEN);

    // ---- 电铃 ----
    public static final DeferredBlock<DoorbellBlock> DOORBELL = BLOCKS.registerBlock("doorbell", DoorbellBlock::new,
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(1.5F)
                    .sound(SoundType.METAL)
                    .noOcclusion());

    public static final DeferredItem<BlockItem> DOORBELL_ITEM =
            ModItems.ITEMS.registerSimpleBlockItem("doorbell", DOORBELL);

    // ---- 食堂椅（木坐板 + 木靠背 + 4 金属腿）----
    public static final DeferredBlock<CanteenChairBlock> CANTEEN_CHAIR = BLOCKS.registerBlock("canteen_chair",
            CanteenChairBlock::new,
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(1.0F)
                    .sound(SoundType.WOOD)
                    .noOcclusion());

    public static final DeferredItem<BlockItem> CANTEEN_CHAIR_ITEM =
            ModItems.ITEMS.registerSimpleBlockItem("canteen_chair", CANTEEN_CHAIR);

    // ---- 食堂桌（长 2 格，HEAD/FOOT 双格）----
    public static final DeferredBlock<CanteenTableBlock> CANTEEN_TABLE = BLOCKS.registerBlock("canteen_table",
            CanteenTableBlock::new,
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(1.5F)
                    .sound(SoundType.WOOD)
                    .noOcclusion());

    public static final DeferredItem<BlockItem> CANTEEN_TABLE_ITEM =
            ModItems.ITEMS.registerSimpleBlockItem("canteen_table", CANTEEN_TABLE);
}
