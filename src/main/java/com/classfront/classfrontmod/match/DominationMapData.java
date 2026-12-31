package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 征服模式地图数据（占领点 / 弹药点 / 出生点）的世界存档持久化。
 *
 * <p>存到存档根目录的 {@code classfront_domination.json}。读取时对未知键和缺字段一律容错：
 * 规格书里的 {@code flagPosition / flagHeight / flagHasBase} 等旗杆字段我们并不生成，
 * 但旧文件里如果带着它们也不会导致加载失败。</p>
 */
public final class DominationMapData {

    public static final String FILE_NAME = "classfront_domination.json";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private DominationMapData() {
    }

    public static Path path(ServerLevel level) {
        return level.getServer().getWorldPath(LevelResource.ROOT).resolve(FILE_NAME);
    }

    // ---------------------------------------------------------------- 保存

    public static boolean save(ServerLevel level, DominationGameMode mode) {
        JsonObject root = new JsonObject();

        JsonArray points = new JsonArray();
        for (CapturePoint point : mode.getCapturePoints()) {
            JsonObject o = new JsonObject();
            o.addProperty("title", point.title);
            Vec3 c = point.getCenter();
            o.addProperty("x", c.x);
            o.addProperty("y", c.y);
            o.addProperty("z", c.z);
            AABB box = point.customBox;
            if (box != null) {
                JsonArray b = new JsonArray();
                b.add(box.minX);
                b.add(box.minY);
                b.add(box.minZ);
                b.add(box.maxX);
                b.add(box.maxY);
                b.add(box.maxZ);
                o.add("captureBox", b);
            }
            points.add(o);
        }
        root.add("capturePoints", points);

        JsonArray ammo = new JsonArray();
        for (AmmoPoint ap : mode.getAmmoPoints()) {
            JsonObject o = new JsonObject();
            o.addProperty("x", ap.getCenter().x);
            o.addProperty("y", ap.getCenter().y);
            o.addProperty("z", ap.getCenter().z);
            ammo.add(o);
        }
        root.add("ammoPoints", ammo);

        JsonObject spawns = new JsonObject();
        for (MatchTeam team : mode.players().teams()) {
            JsonArray arr = new JsonArray();
            for (BlockPos pos : team.getSpawns()) {
                JsonArray p = new JsonArray();
                p.add(pos.getX());
                p.add(pos.getY());
                p.add(pos.getZ());
                arr.add(p);
            }
            spawns.add(team.getName(), arr);
        }
        root.add("spawns", spawns);

        // 地图名（过场主标题；未设置时不写，读档后回退到存档世界名）
        if (mode.getMapName() != null && !mode.getMapName().isBlank()) {
            root.addProperty("mapName", mode.getMapName());
        }

        // 准备阶段过场运镜路径点（两两配对成一段运镜）
        JsonArray camera = new JsonArray();
        for (CinematicWaypoint w : mode.getCinematicPoints()) {
            JsonObject o = new JsonObject();
            o.addProperty("x", w.x());
            o.addProperty("y", w.y());
            o.addProperty("z", w.z());
            o.addProperty("yaw", w.yaw());
            o.addProperty("pitch", w.pitch());
            camera.add(o);
        }
        root.add("cinematicPoints", camera);

        try {
            Files.createDirectories(path(level).getParent());
            try (Writer writer = Files.newBufferedWriter(path(level), StandardCharsets.UTF_8)) {
                GSON.toJson(root, writer);
            }
            return true;
        } catch (IOException e) {
            ClassFrontMod.LOGGER.error("[match] 保存征服模式地图数据失败", e);
            return false;
        }
    }

    // ---------------------------------------------------------------- 读取

    /**
     * @return 是否真的读到了文件（false = 文件不存在/解析失败）。
     *         <b>注意：无论返回什么都已把内存数据清空</b> —— 见下面的说明。
     */
    public static boolean load(ServerLevel level, DominationGameMode mode) {
        Path file = path(level);

        // ★ 清空必须无条件发生在最前面，不能放在「文件存在」分支里。
        //   MatchManager 是 JVM 静态单例，跨世界存活；若只在读到文件时才清，
        //   换到一个没有配置的新存档时上一个存档的点位会原样残留，
        //   再被 ServerStoppingEvent 的 saveMap() 写进新存档 —— 表现为「不同存档数据混在一起」。
        mode.getCapturePoints().clear();
        mode.getAmmoPoints().clear();
        mode.getCinematicPoints().clear();
        mode.setMapName("");
        mode.players().teams().forEach(MatchTeam::clearSpawns);

        if (!Files.isRegularFile(file)) {
            return false;
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonElement parsed = JsonParser.parseReader(reader);
            if (!parsed.isJsonObject()) {
                return false;
            }
            JsonObject root = parsed.getAsJsonObject();

            if (root.has("capturePoints") && root.get("capturePoints").isJsonArray()) {
                for (JsonElement el : root.getAsJsonArray("capturePoints")) {
                    if (!el.isJsonObject()) {
                        continue;
                    }
                    JsonObject o = el.getAsJsonObject();
                    Vec3 center = new Vec3(num(o, "x", 0.0), num(o, "y", 64.0), num(o, "z", 0.0));
                    String title = o.has("title") ? o.get("title").getAsString() : "A";
                    CapturePoint point = new CapturePoint(center, title);
                    if (o.has("captureBox") && o.get("captureBox").isJsonArray()) {
                        JsonArray b = o.getAsJsonArray("captureBox");
                        if (b.size() >= 6) {
                            point.customBox = new AABB(b.get(0).getAsDouble(), b.get(1).getAsDouble(),
                                    b.get(2).getAsDouble(), b.get(3).getAsDouble(),
                                    b.get(4).getAsDouble(), b.get(5).getAsDouble());
                        }
                    }
                    mode.getCapturePoints().add(point);
                }
            }

            if (root.has("ammoPoints") && root.get("ammoPoints").isJsonArray()) {
                for (JsonElement el : root.getAsJsonArray("ammoPoints")) {
                    if (!el.isJsonObject()) {
                        continue;
                    }
                    JsonObject o = el.getAsJsonObject();
                    mode.getAmmoPoints().add(new AmmoPoint(
                            new Vec3(num(o, "x", 0.0), num(o, "y", 64.0), num(o, "z", 0.0))));
                }
            }

            if (root.has("spawns") && root.get("spawns").isJsonObject()) {
                JsonObject spawns = root.getAsJsonObject("spawns");
                for (MatchTeam team : mode.players().teams()) {
                    if (!spawns.has(team.getName()) || !spawns.get(team.getName()).isJsonArray()) {
                        continue;
                    }
                    for (JsonElement el : spawns.getAsJsonArray(team.getName())) {
                        if (!el.isJsonArray() || el.getAsJsonArray().size() < 3) {
                            continue;
                        }
                        JsonArray p = el.getAsJsonArray();
                        team.addSpawn(new BlockPos(p.get(0).getAsInt(), p.get(1).getAsInt(), p.get(2).getAsInt()));
                    }
                }
            }
            if (root.has("mapName") && root.get("mapName").isJsonPrimitive()) {
                mode.setMapName(root.get("mapName").getAsString());
            }

            if (root.has("cinematicPoints") && root.get("cinematicPoints").isJsonArray()) {
                for (JsonElement el : root.getAsJsonArray("cinematicPoints")) {
                    if (!el.isJsonObject()) {
                        continue;
                    }
                    JsonObject o = el.getAsJsonObject();
                    mode.getCinematicPoints().add(new CinematicWaypoint(
                            num(o, "x", 0.0), num(o, "y", 64.0), num(o, "z", 0.0),
                            (float) num(o, "yaw", 0.0), (float) num(o, "pitch", 0.0)));
                }
            }

            ClassFrontMod.LOGGER.info("[match] 已载入征服模式地图：{} 个占领点 / {} 个弹药点",
                    mode.getCapturePoints().size(), mode.getAmmoPoints().size());
            return true;
        } catch (Exception e) {
            ClassFrontMod.LOGGER.error("[match] 读取征服模式地图数据失败（已忽略，沿用内存数据）", e);
            return false;
        }
    }

    private static double num(JsonObject o, String key, double fallback) {
        if (o.has(key) && o.get(key).isJsonPrimitive()) {
            try {
                return o.get(key).getAsDouble();
            } catch (NumberFormatException ignored) {
                // 容错：字段值不是数字时退回默认
            }
        }
        return fallback;
    }
}
