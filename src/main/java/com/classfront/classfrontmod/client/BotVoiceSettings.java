package com.classfront.classfrontmod.client;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.fml.loading.FMLPaths;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * AI 语音总开关（照 BF 的 {@code Settings_iI.AUDIO_BOTS}）。默认 true；关闭后 Bot 完全静音。
 * 持久化到 {@code config/classfrontmod/voice.properties}。
 */
@OnlyIn(Dist.CLIENT)
public final class BotVoiceSettings {

    private static final Logger LOGGER = LogManager.getLogger(BotVoiceSettings.class);
    private static final Path FILE = FMLPaths.CONFIGDIR.get().resolve("classfrontmod/voice.properties");
    private static boolean audioBots = true;

    static {
        load();
    }

    private BotVoiceSettings() {
    }

    public static boolean audioBots() {
        return audioBots;
    }

    public static void toggle() {
        audioBots = !audioBots;
        save();
    }

    private static void load() {
        try {
            if (!Files.exists(FILE)) {
                return;
            }
            Properties props = new Properties();
            try (var in = Files.newInputStream(FILE)) {
                props.load(in);
            }
            audioBots = Boolean.parseBoolean(props.getProperty("audioBots", "true"));
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("读取 AI 语音开关失败，使用默认 true", e);
        }
    }

    private static void save() {
        try {
            Files.createDirectories(FILE.getParent());
            Properties props = new Properties();
            props.setProperty("audioBots", Boolean.toString(audioBots));
            try (var out = Files.newOutputStream(FILE)) {
                props.store(out, "ClassFrontMod AI voice settings");
            }
        } catch (IOException e) {
            LOGGER.warn("保存 AI 语音开关失败", e);
        }
    }
}
