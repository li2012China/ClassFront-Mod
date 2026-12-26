package com.classfront.classfrontmod.client.corpse.physics;

import com.classfront.classfrontmod.ClassFrontMod;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * 尸体物理子系统的日志出口。单独拆出来是因为 {@code RigidBodyHandle} 是 {@code record}，
 * 直接引 LogManager 会把 record 弄得很难看。
 */
public final class ClassFrontCorpseLog {
    private static final Logger LOGGER = LogManager.getLogger(ClassFrontMod.MODID + "/corpse");

    private ClassFrontCorpseLog() {
    }

    public static Logger logger() {
        return LOGGER;
    }

    public static void warn(String message, Throwable t) {
        LOGGER.warn(message, t);
    }
}
