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
 * 每存档阵营名称/颜色设置的权威存储（服务端），同时把生效值写入 {@link MatchTeam} 的静态样式表。
 */
public final class TeamSettingsManager {

    private static final TeamSettingsManager INSTANCE = new TeamSettingsManager();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String FOLDER = "classfrontmod";
    private static final String FILE = "team_settings.json";

    @Nullable
    private MinecraftServer boundServer;
    private TeamSettings settings = TeamSettings.DEFAULT;

    private TeamSettingsManager() {
    }

    public static TeamSettingsManager get() {
        return INSTANCE;
    }

    public void load(MinecraftServer server) {
        this.boundServer = server;
        this.settings = readFromDisk(server);
        MatchTeam.applyStyles(settings.nameA(), settings.colorA(), settings.nameB(), settings.colorB());
        ClassFrontMod.LOGGER.info("[team] 已加载阵营设置：A[{} #{:06X}] B[{} #{:06X}]",
                settings.nameA(), settings.colorA(), settings.nameB(), settings.colorB());
    }

    public void unload() {
        this.boundServer = null;
        this.settings = TeamSettings.DEFAULT;
        MatchTeam.resetStyles();
    }

    private void ensureBound() {
        MinecraftServer current = ServerLifecycleHooks.getCurrentServer();
        if (current != null && current != boundServer) {
            load(current);
        }
    }

    public TeamSettings settings() {
        ensureBound();
        return settings;
    }

    public void update(TeamSettings requested) {
        ensureBound();
        this.settings = requested.sanitized();
        MatchTeam.applyStyles(settings.nameA(), settings.colorA(), settings.nameB(), settings.colorB());
        MinecraftServer server = this.boundServer;
        if (server != null) {
            writeToDisk(server, this.settings);
            broadcast(server);
        }
    }

    public void syncTo(ServerPlayer player) {
        ensureBound();
        MatchNetwork.sendTo(player, packet());
    }

    private ClientboundTeamSettingsPacket packet() {
        TeamSettings s = settings;
        return new ClientboundTeamSettingsPacket(s.nameA(), s.colorA(), s.nameB(), s.colorB());
    }

    private void broadcast(MinecraftServer server) {
        ClientboundTeamSettingsPacket pkt = packet();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            MatchNetwork.sendTo(player, pkt);
        }
    }

    // ------------------------------------------------------------------ 落盘

    public static Path settingsFile(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve(FOLDER).resolve(FILE);
    }

    private static TeamSettings readFromDisk(MinecraftServer server) {
        Path file = settingsFile(server);
        if (!Files.isRegularFile(file)) {
            return TeamSettings.DEFAULT;
        }
        try {
            JsonObject obj = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            String nameA = obj.has("nameA") ? obj.get("nameA").getAsString() : "";
            int colorA = parseColor(obj, "colorA", TeamSettings.DEFAULT_COLOR_A);
            String nameB = obj.has("nameB") ? obj.get("nameB").getAsString() : "";
            int colorB = parseColor(obj, "colorB", TeamSettings.DEFAULT_COLOR_B);
            return new TeamSettings(nameA, colorA, nameB, colorB).sanitized();
        } catch (Exception e) {
            ClassFrontMod.LOGGER.warn("[team] 读取阵营设置失败（使用默认值）：{}", e.toString());
            return TeamSettings.DEFAULT;
        }
    }

    private static int parseColor(JsonObject obj, String key, int fallback) {
        if (!obj.has(key)) {
            return fallback;
        }
        try {
            if (obj.get(key).isJsonPrimitive() && obj.get(key).getAsJsonPrimitive().isNumber()) {
                return obj.get(key).getAsInt() & 0xFFFFFF;
            }
            String raw = obj.get(key).getAsString().trim();
            if (raw.startsWith("#")) {
                raw = raw.substring(1);
            }
            return Integer.parseInt(raw, 16) & 0xFFFFFF;
        } catch (Exception e) {
            return fallback;
        }
    }

    private static String hex(int rgb) {
        return String.format("#%06X", rgb & 0xFFFFFF);
    }

    private static void writeToDisk(MinecraftServer server, TeamSettings s) {
        Path file = settingsFile(server);
        try {
            Files.createDirectories(file.getParent());
            JsonObject obj = new JsonObject();
            obj.addProperty("nameA", s.nameA());
            obj.addProperty("colorA", hex(s.colorA()));
            obj.addProperty("nameB", s.nameB());
            obj.addProperty("colorB", hex(s.colorB()));
            Files.writeString(file, GSON.toJson(obj), StandardCharsets.UTF_8);
        } catch (IOException e) {
            ClassFrontMod.LOGGER.warn("[team] 写入阵营设置失败：{}", e.toString());
        }
    }
}
