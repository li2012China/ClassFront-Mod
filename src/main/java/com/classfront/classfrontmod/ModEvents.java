package com.classfront.classfrontmod;

import com.classfront.classfrontmod.block.ModBlocks;
import com.classfront.classfrontmod.item.ModGuns;
import com.classfront.classfrontmod.item.ModItems;
import com.classfront.classfrontmod.update.UpdateManagerServer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

@EventBusSubscriber(modid = ClassFrontMod.MODID, bus = EventBusSubscriber.Bus.GAME)
public class ModEvents {

    /**
     * 服务端更新管理器：懒创建，每服务端 tick 驱动一次。
     *
     * <p>自动下载 + 重启默认是关的（系统属性 {@code -Dclassfront.autoUpdate=true} 才开）；
     * 关着的时候它照样每 5 分钟向 Modrinth 自检一次，只是不会自己动手装。</p>
     */
    @Nullable
    private static UpdateManagerServer serverUpdater;

    @SubscribeEvent
    public static void onBuildCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) {
            event.accept(ModItems.FENGYOUJING.get());
        }
        if (event.getTabKey() == CreativeModeTabs.COMBAT) {
            event.accept(ModItems.CROWBAR.get());
            event.accept(ModItems.COMBAT_KNIFE.get());
            for (var grenade : ModItems.GRENADES) {
                event.accept(grenade.get());
            }
            // 阵营护甲套装（西装 / 蓝白校服）
            for (var armor : ModItems.ARMOR_ITEMS) {
                event.accept(armor.get());
            }
            // BlockFront 枪械不再进「战斗」页 —— 单独在 itemGroup.classfrontmod.blockfront 里
        }
        if (event.getTabKey() == CreativeModeTabs.SPAWN_EGGS) {
            event.accept(ModItems.RECRUIT_SPAWN_EGG.get());
        }
        if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
            event.accept(ModBlocks.RADIO_ITEM.get());
        }
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (serverUpdater == null) {
            serverUpdater = new UpdateManagerServer(server, UpdateManagerServer.AUTO_UPDATE);
        }
        try {
            serverUpdater.onUpdate();
        } catch (Exception e) {
            // 更新检查绝不能把服务器搞崩
            ClassFrontMod.LOGGER.warn("[Update] Server update tick failed: {}", e.getMessage());
        }
    }
}
