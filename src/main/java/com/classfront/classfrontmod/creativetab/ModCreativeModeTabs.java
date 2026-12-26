package com.classfront.classfrontmod.creativetab;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.block.ModBlocks;
import com.classfront.classfrontmod.item.ModGuns;
import com.classfront.classfrontmod.item.ModItems;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public class ModCreativeModeTabs {
    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, ClassFrontMod.MODID);

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> CLASSFRONT_TAB =
            CREATIVE_MODE_TABS.register("classfront", () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.classfrontmod"))
                    .icon(() -> new ItemStack(ModItems.CROWBAR.get()))
                    .displayItems((displayParameters, output) -> {
                        output.accept(ModItems.FENGYOUJING.get());
                        output.accept(ModItems.CROWBAR.get());
                        output.accept(ModItems.RECRUIT_SPAWN_EGG.get());
                        output.accept(ModBlocks.RADIO_ITEM.get());
                        output.accept(ModBlocks.BROADCAST_BELL_ITEM.get());
                        output.accept(ModBlocks.CLASSROOM_DOOR_ITEM.get());
                        output.accept(ModBlocks.DIAMOND_GLASS_DOOR_ITEM.get());
                        output.accept(ModBlocks.WOOD_WINDOW_DOOR_ITEM.get());
                        output.accept(ModBlocks.SWITCHROOM_DOOR_ITEM.get());
                        output.accept(ModBlocks.CAMPUS_GLASS_DOOR_ITEM.get());
                        output.accept(ModBlocks.DOORBELL_ITEM.get());
                        output.accept(ModBlocks.CANTEEN_CHAIR_ITEM.get());
                        output.accept(ModBlocks.CANTEEN_TABLE_ITEM.get());
                        output.accept(ModBlocks.BLOWOO_SCREEN_ITEM.get());
                    })
                    .build());

    /**
     * 从 BlockFront 移植过来的 96 把枪械单独占一个标签页（{@code classfrontmod:blockfront}），
     * 紧跟在 {@link #CLASSFRONT_TAB} 后面 —— 注册顺序就是创造栏的顺序。
     * 枪械不再塞进主标签页和原版「战斗」页，避免 96 把枪把栏位淹没。
     */
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> BLOCKFRONT_TAB =
            CREATIVE_MODE_TABS.register("blockfront", () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.classfrontmod.blockfront"))
                    .icon(() -> new ItemStack(gunIcon()))
                    .displayItems((displayParameters, output) -> {
                        for (var gun : ModGuns.GUN_LIST) {
                            output.accept(gun.get());
                        }
                    })
                    .build());

    /** 图标优先取一把有代表性的枪，取不到时回落到撬棍（例如枪械注册被裁掉时）。 */
    private static ItemLike gunIcon() {
        var preferred = ModGuns.GUNS.get("gun_ak74");
        if (preferred != null) {
            return preferred.get();
        }
        return ModGuns.GUN_LIST.isEmpty() ? ModItems.CROWBAR.get() : ModGuns.GUN_LIST.get(0).get();
    }
}
