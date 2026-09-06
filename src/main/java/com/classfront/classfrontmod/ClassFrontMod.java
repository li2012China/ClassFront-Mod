package com.classfront.classfrontmod;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod(ClassFrontMod.MODID)
public class ClassFrontMod {
    public static final String MODID = "classfrontmod";
    public static final Logger LOGGER = LoggerFactory.getLogger(MODID);

    public ClassFrontMod(IEventBus modEventBus) {
        LOGGER.info("ClassFrontMod initializing");
    }
}
