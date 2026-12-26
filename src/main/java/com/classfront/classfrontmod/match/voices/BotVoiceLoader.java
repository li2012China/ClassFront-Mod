package com.classfront.classfrontmod.match.voices;

import com.classfront.classfrontmod.ClassFrontMod;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.EventBusSubscriber.Bus;
import net.neoforged.neoforge.event.AddReloadListenerEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 加载语音包 + 阵营→语音包绑定（BlockFront 的 {@code BotVoiceLoader} + 国家类型里的 {@code botVoices}）。
 *
 * <p>本模组没有「国家（NationType）」概念，阵营只有 TeamA / TeamB，所以把 BF 里写在国家类型里的
 * {@code botVoices} 抽出来，单独用一个 {@code game/team_voices.json} 映射：</p>
 *
 * <pre>
 * {
 *   "TeamA": ["team_a_male"],
 *   "TeamB": ["team_b_male"]
 * }
 * </pre>
 *
 * <p>两个目录各一个监听器，都在数据包重载时重建静态表。</p>
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID, bus = Bus.GAME)
public final class BotVoiceLoader {

    private static final String VOICE_DIR = "game/bot_voices";
    private static final String BINDING_DIR = "game/team_voices";

    /** 阵营名 → 候选语音包 key 列表。 */
    private static final Map<String, List<String>> TEAM_BINDINGS = new HashMap<>();

    private BotVoiceLoader() {
    }

    @SubscribeEvent
    public static void onAddReloadListeners(AddReloadListenerEvent event) {
        event.addListener(new VoicePackListener());
        event.addListener(new TeamBindingListener());
    }

    /** 取某阵营随机一个语音包（无候选返回 null）。 */
    public static VoicePack voicePackForTeam(String teamName) {
        List<String> keys = TEAM_BINDINGS.get(teamName);
        if (keys == null || keys.isEmpty()) {
            return null;
        }
        String key = keys.get((int) (Math.random() * keys.size()));
        return VoicePack.byKey(key);
    }

    /** 语音包目录监听器。 */
    private static final class VoicePackListener extends SimpleJsonResourceReloadListener {
        private static final Gson GSON = new Gson();

        private VoicePackListener() {
            super(GSON, VOICE_DIR);
        }

        @Override
        protected void apply(Map<ResourceLocation, JsonElement> map, ResourceManager resourceManager,
                             ProfilerFiller profiler) {
            VoicePack.clearAll();
            int count = 0;
            for (Map.Entry<ResourceLocation, JsonElement> entry : map.entrySet()) {
                VoicePackConfig cfg = VoicePackConfig.CODEC
                        .parse(JsonOps.INSTANCE, entry.getValue())
                        .resultOrPartial(msg -> ClassFrontMod.LOGGER.error(
                                "[bot_voices] 语音包 {} 解析失败: {}", entry.getKey(), msg))
                        .orElse(null);
                if (cfg == null) {
                    continue;
                }
                VoicePack.add(new VoicePack(
                        cfg.key(), cfg.goSound(), cfg.grenadeSound(), cfg.hurtSound(),
                        cfg.reloadingSound(), cfg.spottedSound(), cfg.tauntSound(), cfg.introSound()));
                count++;
            }
            ClassFrontMod.LOGGER.info("Created {} bot voice(s) from data", count);
        }
    }

    /** 阵营绑定目录监听器（单个 JSON 文件即可，也支持多文件合并）。 */
    private static final class TeamBindingListener extends SimpleJsonResourceReloadListener {
        private static final Gson GSON = new Gson();

        private TeamBindingListener() {
            super(GSON, BINDING_DIR);
        }

        @Override
        protected void apply(Map<ResourceLocation, JsonElement> map, ResourceManager resourceManager,
                             ProfilerFiller profiler) {
            TEAM_BINDINGS.clear();
            for (JsonElement element : map.values()) {
                if (!(element instanceof JsonObject root)) {
                    continue;
                }
                for (Map.Entry<String, JsonElement> teamEntry : root.entrySet()) {
                    List<String> keys = new ArrayList<>();
                    if (teamEntry.getValue().isJsonArray()) {
                        for (JsonElement a : teamEntry.getValue().getAsJsonArray()) {
                            keys.add(a.getAsString());
                        }
                    }
                    TEAM_BINDINGS.put(teamEntry.getKey(), keys);
                }
            }
            ClassFrontMod.LOGGER.info("Loaded bot voice bindings for {} team(s)", TEAM_BINDINGS.size());
        }
    }
}
