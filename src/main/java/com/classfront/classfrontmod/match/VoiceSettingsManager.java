package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 每存档语音设置的权威存储（服务端）。
 *
 * <p>文件固定放在存档目录：{@code <存档>/classfrontmod/voice_settings.json}，
 * 和存档一起拷走/备份即可。切换存档时通过「当前 server 实例是否变化」自动重新加载，
 * 不会把上一个存档的设置带到下一个存档。</p>
 */
public final class VoiceSettingsManager {

    private static final VoiceSettingsManager INSTANCE = new VoiceSettingsManager();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String FOLDER = "classfrontmod";
    private static final String FILE = "voice_settings.json";

    @Nullable
    private MinecraftServer boundServer;
    private VoiceSettings settings = VoiceSettings.DEFAULT;

    private VoiceSettingsManager() {
    }

    public static VoiceSettingsManager get() {
        return INSTANCE;
    }

    /** 服务端启动时调用：绑定世界并读盘。 */
    public void load(MinecraftServer server) {
        this.boundServer = server;
        this.settings = readFromDisk(server);
        ClassFrontMod.LOGGER.info("[voice] 已加载存档语音设置：A[pack={} rally={} 字幕{}字] B[pack={} rally={} 字幕{}字] 音量[语音{}% 动员{}%]",
                settings.voicePackA(), settings.rallyAudioA(), settings.rallySubtitleA().length(),
                settings.voicePackB(), settings.rallyAudioB(), settings.rallySubtitleB().length(),
                Math.round(settings.voiceVolume() * 100), Math.round(settings.rallyVolume() * 100));
    }

    /** 服务端关闭时调用：清空，防止串存档。 */
    public void unload() {
        this.boundServer = null;
        this.settings = VoiceSettings.DEFAULT;
    }

    private void ensureBound() {
        MinecraftServer current = ServerLifecycleHooks.getCurrentServer();
        if (current != null && current != boundServer) {
            load(current);
        }
    }

    public VoiceSettings settings() {
        ensureBound();
        return settings;
    }

    /** 修改设置：校验 → 写盘 → 广播给所有在线玩家。 */
    public void update(VoiceSettings requested) {
        ensureBound();
        this.settings = requested.sanitized();
        MinecraftServer server = this.boundServer;
        if (server != null) {
            writeToDisk(server, this.settings);
            broadcast(server);
        }
    }

    /** 把当前设置发给某名玩家（登录 / 打开 GUI 时）。 */
    public void syncTo(ServerPlayer player) {
        ensureBound();
        VoiceSettings s = settings;
        MatchNetwork.sendTo(player, new ClientboundVoiceSettingsPacket(
                s.voicePackA(), s.rallyAudioA(), s.rallySubtitleA(),
                s.voicePackB(), s.rallyAudioB(), s.rallySubtitleB(),
                s.voiceVolume(), s.rallyVolume()));
    }

    private void broadcast(MinecraftServer server) {
        VoiceSettings s = settings;
        ClientboundVoiceSettingsPacket pkt = new ClientboundVoiceSettingsPacket(
                s.voicePackA(), s.rallyAudioA(), s.rallySubtitleA(),
                s.voicePackB(), s.rallyAudioB(), s.rallySubtitleB(),
                s.voiceVolume(), s.rallyVolume());
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            MatchNetwork.sendTo(player, pkt);
        }
    }

    /** 准备阶段开局：按该玩家所属阵营播战前动员语音 + 字幕（未配置音频则什么都不做）。 */
    public void playRally(ServerPlayer player) {
        ensureBound();
        String teamName = MatchTeam.TEAM_A;
        try {
            MatchTeam team = MatchManager.get().mode().players().getTeam(player.getUUID());
            if (team != null) {
                teamName = team.getName();
            }
        } catch (Throwable ignored) {
        }
        RallyAudio audio = RallyAudio.byKey(settings.rallyAudioFor(teamName));
        if (!audio.enabled()) {
            return;
        }
        int ticks = Math.max(40, audio.durationTicks() + 10);
        MatchNetwork.sendTo(player, new ClientboundRallyPacket(
                audio.key(), settings.rallySubtitleFor(teamName), ticks));
    }

    // ------------------------------------------------------------------ 落盘

    public static Path settingsFile(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve(FOLDER).resolve(FILE);
    }

    private static VoiceSettings readFromDisk(MinecraftServer server) {
        Path file = settingsFile(server);
        if (!Files.isRegularFile(file)) {
            return VoiceSettings.DEFAULT;
        }
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            JsonObject obj = JsonParser.parseString(text).getAsJsonObject();
            // 旧版（单份配置）字段作为 A 阵营的回退
            String legacyPack = str(obj, "voicePack", VoiceSettings.PACK_DEFAULT);
            String legacyRally = str(obj, "rallyAudio", VoiceSettings.DEFAULT.rallyAudioA());
            String legacySub = str(obj, "rallySubtitle", "");
            return new VoiceSettings(
                    str(obj, "voicePackA", legacyPack),
                    str(obj, "rallyAudioA", legacyRally),
                    str(obj, "rallySubtitleA", legacySub),
                    str(obj, "voicePackB", legacyPack),
                    str(obj, "rallyAudioB", legacyRally),
                    str(obj, "rallySubtitleB", legacySub),
                    num(obj, "voiceVolume", 1.0F),
                    num(obj, "rallyVolume", 1.0F)).sanitized();
        } catch (Exception e) {
            ClassFrontMod.LOGGER.warn("[voice] 读取语音设置失败（使用默认值）：{}", e.toString());
            return VoiceSettings.DEFAULT;
        }
    }

    private static String str(JsonObject obj, String key, String fallback) {
        try {
            return obj.has(key) && obj.get(key).isJsonPrimitive() ? obj.get(key).getAsString() : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    private static float num(JsonObject obj, String key, float fallback) {
        try {
            return obj.has(key) && obj.get(key).isJsonPrimitive() ? obj.get(key).getAsFloat() : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    private static void writeToDisk(MinecraftServer server, VoiceSettings s) {
        Path file = settingsFile(server);
        try {
            Files.createDirectories(file.getParent());
            JsonObject obj = new JsonObject();
            obj.addProperty("voicePackA", s.voicePackA());
            obj.addProperty("rallyAudioA", s.rallyAudioA());
            obj.addProperty("rallySubtitleA", s.rallySubtitleA());
            obj.addProperty("voicePackB", s.voicePackB());
            obj.addProperty("rallyAudioB", s.rallyAudioB());
            obj.addProperty("rallySubtitleB", s.rallySubtitleB());
            obj.addProperty("voiceVolume", s.voiceVolume());
            obj.addProperty("rallyVolume", s.rallyVolume());
            Files.writeString(file, GSON.toJson(obj), StandardCharsets.UTF_8);
        } catch (IOException e) {
            ClassFrontMod.LOGGER.warn("[voice] 写入语音设置失败：{}", e.toString());
        }
    }
}
