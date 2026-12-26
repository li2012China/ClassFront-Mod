package com.classfront.classfrontmod.client;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.client.menu.ClassFrontMainMenuScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

/**
 * Replaces the vanilla title screen with the BlockFront-style ClassFront main
 * menu (ScreenEvent.Opening hook, same approach as BlockFront).
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public class TitleScreenHandler {

    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        if (event.getNewScreen() instanceof TitleScreen) {
            event.setNewScreen(new ClassFrontMainMenuScreen());
        }
    }
}
