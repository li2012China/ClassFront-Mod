package com.classfront.classfrontmod.match;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 征服模式地图编辑命令：{@code /classfront dom ...}。
 *
 * <p>相对规格书删掉了 {@code cpoint flag} 子命令 —— 本模组没有旗杆方块，
 * 归属可视化走「区域染环 + 光柱 + 粒子」（附录 A 方案 A），不需要任何点位标记方块，
 * 因此也没有「先扫描缓存标记坐标」这一层。</p>
 */
public final class DominationCommand {

    private static final String[] POINT_TITLES = {"A", "B", "C", "D", "E", "F", "G", "H"};

    private DominationCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("classfront")
                .then(Commands.literal("dom")
                        .requires(source -> source.hasPermission(2))
                        .then(cpoint())
                        .then(apoint())
                        .then(spawn())
                        .then(camera())
                        .then(mapname())
                        .then(Commands.literal("start").executes(ctx -> start(ctx.getSource())))
                        .then(Commands.literal("stop").executes(ctx -> stop(ctx.getSource())))
                        .then(Commands.literal("save").executes(ctx -> save(ctx.getSource())))
                        .then(Commands.literal("load").executes(ctx -> load(ctx.getSource())))
                        .then(Commands.literal("info").executes(ctx -> info(ctx.getSource()))))
                // 语音设置界面只能通过指令打开，且要求 OP 等级大于 2（等级 3 及以上）
                .then(Commands.literal("voice")
                        .requires(source -> source.hasPermission(3))
                        .executes(ctx -> openVoice(ctx.getSource())))
                // 阵营名称 / 颜色设置界面（同样要求 OP 等级大于 2）
                .then(Commands.literal("teams")
                        .requires(source -> source.hasPermission(3))
                        .executes(ctx -> openTeams(ctx.getSource()))));
    }

    // ---------------------------------------------------------------- cpoint

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> cpoint() {
        return Commands.literal("cpoint")
                .then(Commands.literal("add")
                        .executes(ctx -> addPoint(ctx, null))
                        .then(Commands.argument("title", StringArgumentType.word())
                                .executes(ctx -> addPoint(ctx, StringArgumentType.getString(ctx, "title")))))
                .then(Commands.literal("clear").executes(ctx -> {
                    MatchManager manager = MatchManager.get();
                    int n = manager.mode().getCapturePoints().size();
                    manager.mode().getCapturePoints().clear();
                    manager.markDirty();
                    manager.saveMap();
                    ctx.getSource().sendSuccess(() -> Component.translatable("classfrontmod.match.command.cpoint.clear", n), true);
                    return n;
                }))
                .then(Commands.literal("move")
                        .then(Commands.argument("title", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(pointTitles(), builder))
                                .executes(ctx -> movePoint(ctx, StringArgumentType.getString(ctx, "title")))))
                .then(Commands.literal("box")
                        .then(Commands.argument("title", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(pointTitles(), builder))
                                .then(Commands.argument("radius", IntegerArgumentType.integer(1, 32))
                                        .executes(ctx -> setBox(ctx, StringArgumentType.getString(ctx, "title"),
                                                IntegerArgumentType.getInteger(ctx, "radius"))))
                                .then(Commands.literal("none")
                                        .executes(ctx -> setBox(ctx, StringArgumentType.getString(ctx, "title"), 0)))))
                .then(Commands.literal("list").executes(ctx -> {
                    MatchManager manager = MatchManager.get();
                    if (manager.mode().getCapturePoints().isEmpty()) {
                        ctx.getSource().sendSuccess(() -> Component.translatable("classfrontmod.match.command.cpoint.list.empty"), false);
                        return 0;
                    }
                    for (CapturePoint point : manager.mode().getCapturePoints()) {
                        ctx.getSource().sendSuccess(() -> Component.literal("  " + point.describe()), false);
                    }
                    return manager.mode().getCapturePoints().size();
                }));
    }

    private static int addPoint(CommandContext<CommandSourceStack> ctx, @Nullable String title) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            return fail(ctx.getSource(), "classfrontmod.match.command.need_player");
        }
        MatchManager manager = MatchManager.get();
        List<CapturePoint> points = manager.mode().getCapturePoints();
        String name = title != null ? title : nextTitle(points);
        Vec3 center = player.position();
        points.add(new CapturePoint(new Vec3(center.x, center.y, center.z), name));
        manager.markDirty();
        manager.saveMap();
        ctx.getSource().sendSuccess(() -> Component.translatable("classfrontmod.match.command.cpoint.add", name,
                String.format("%.1f %.1f %.1f", center.x, center.y, center.z)), true);
        return 1;
    }

    private static int movePoint(CommandContext<CommandSourceStack> ctx, String title) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            return fail(ctx.getSource(), "classfrontmod.match.command.need_player");
        }
        MatchManager manager = MatchManager.get();
        CapturePoint point = findPoint(manager, title);
        if (point == null) {
            return fail(ctx.getSource(), "classfrontmod.match.command.cpoint.not_found", title);
        }
        Vec3 center = player.position();
        point.setCenter(new Vec3(center.x, center.y, center.z));
        manager.markDirty();
        manager.saveMap();
        ctx.getSource().sendSuccess(() -> Component.translatable("classfrontmod.match.command.cpoint.move", title), true);
        return 1;
    }

    private static int setBox(CommandContext<CommandSourceStack> ctx, String title, int radius) {
        MatchManager manager = MatchManager.get();
        CapturePoint point = findPoint(manager, title);
        if (point == null) {
            return fail(ctx.getSource(), "classfrontmod.match.command.cpoint.not_found", title);
        }
        if (radius <= 0) {
            point.customBox = null;
            ctx.getSource().sendSuccess(() -> Component.translatable("classfrontmod.match.command.cpoint.box.none", title), true);
        } else {
            Vec3 c = point.getCenter();
            point.customBox = new AABB(c.x - radius, c.y - 1.0, c.z - radius,
                    c.x + radius, c.y + 4.0, c.z + radius);
            ctx.getSource().sendSuccess(() -> Component.translatable("classfrontmod.match.command.cpoint.box", title, radius), true);
        }
        manager.markDirty();
        manager.saveMap();
        return 1;
    }

    // ---------------------------------------------------------------- apoint

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> apoint() {
        return Commands.literal("apoint")
                .then(Commands.literal("add").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayer();
                    if (player == null) {
                        return fail(ctx.getSource(), "classfrontmod.match.command.need_player");
                    }
                    MatchManager manager = MatchManager.get();
                    manager.mode().getAmmoPoints().add(new AmmoPoint(player.position()));
                    manager.markDirty();
                    manager.saveMap();
                    ctx.getSource().sendSuccess(() -> Component.translatable("classfrontmod.match.command.apoint.add"), true);
                    return 1;
                }))
                .then(Commands.literal("clear").executes(ctx -> {
                    MatchManager manager = MatchManager.get();
                    int n = manager.mode().getAmmoPoints().size();
                    manager.mode().getAmmoPoints().clear();
                    manager.markDirty();
                    manager.saveMap();
                    ctx.getSource().sendSuccess(() -> Component.translatable("classfrontmod.match.command.apoint.clear", n), true);
                    return n;
                }));
    }

    // ---------------------------------------------------------------- spawn

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> spawn() {
        return Commands.literal("spawn")
                .then(Commands.literal("add")
                        .then(Commands.argument("team", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(teamNames(), builder))
                                .executes(ctx -> addSpawn(ctx, StringArgumentType.getString(ctx, "team")))))
                .then(Commands.literal("clear")
                        .then(Commands.argument("team", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(teamNames(), builder))
                                .executes(ctx -> clearSpawn(ctx, StringArgumentType.getString(ctx, "team")))));
    }

    private static int addSpawn(CommandContext<CommandSourceStack> ctx, String teamArg) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            return fail(ctx.getSource(), "classfrontmod.match.command.need_player");
        }
        MatchTeam team = resolveTeam(teamArg);
        if (team == null) {
            return fail(ctx.getSource(), "classfrontmod.match.command.team.unknown", teamArg);
        }
        team.addSpawn(player.blockPosition());
        MatchManager.get().markDirty();
        MatchManager.get().saveMap();
        ctx.getSource().sendSuccess(() -> Component.translatable("classfrontmod.match.command.spawn.add",
                team.getName(), team.getSpawns().size()), true);
        return 1;
    }

    private static int clearSpawn(CommandContext<CommandSourceStack> ctx, String teamArg) {
        MatchTeam team = resolveTeam(teamArg);
        if (team == null) {
            return fail(ctx.getSource(), "classfrontmod.match.command.team.unknown", teamArg);
        }
        int n = team.getSpawns().size();
        team.clearSpawns();
        MatchManager.get().markDirty();
        MatchManager.get().saveMap();
        ctx.getSource().sendSuccess(() -> Component.translatable("classfrontmod.match.command.spawn.clear",
                team.getName(), n), true);
        return n;
    }

    // ---------------------------------------------------------------- camera（过场运镜路径点）

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> camera() {
        return Commands.literal("camera")
                .then(Commands.literal("add").executes(ctx -> addCameraPoint(ctx.getSource())))
                .then(Commands.literal("remove").executes(ctx -> removeCameraPoint(ctx.getSource())))
                .then(Commands.literal("clear").executes(ctx -> clearCameraPoints(ctx.getSource())))
                .then(Commands.literal("list").executes(ctx -> listCameraPoints(ctx.getSource())));
    }

    /**
     * 在玩家当前眼睛位置 + 视角朝向添加一个过场运镜路径点。
     * 路径点两两配对成一段运镜；添加后数量为奇数时提醒用户还需要再添加下一个。
     */
    private static int addCameraPoint(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            return fail(source, "classfrontmod.match.command.need_player");
        }
        MatchManager manager = MatchManager.get();
        Vec3 eye = player.getEyePosition();
        List<CinematicWaypoint> points = manager.mode().getCinematicPoints();
        points.add(new CinematicWaypoint(eye.x, eye.y, eye.z, player.getYRot(), player.getXRot()));
        int n = points.size();
        manager.markDirty();
        manager.saveMap();
        if (n % 2 == 1) {
            source.sendSuccess(() -> Component.translatable("classfrontmod.match.command.camera.add.odd", n), true);
        } else {
            int pairs = n / 2;
            source.sendSuccess(() -> Component.translatable("classfrontmod.match.command.camera.add.even", n, pairs), true);
        }
        return n;
    }

    private static int removeCameraPoint(CommandSourceStack source) {
        List<CinematicWaypoint> points = MatchManager.get().mode().getCinematicPoints();
        if (points.isEmpty()) {
            return fail(source, "classfrontmod.match.command.camera.none");
        }
        points.remove(points.size() - 1);
        int n = points.size();
        MatchManager manager = MatchManager.get();
        manager.markDirty();
        manager.saveMap();
        source.sendSuccess(() -> Component.translatable("classfrontmod.match.command.camera.remove", n), true);
        if (n % 2 == 1) {
            source.sendSuccess(() -> Component.translatable("classfrontmod.match.command.camera.add.odd", n), false);
        }
        return n;
    }

    private static int clearCameraPoints(CommandSourceStack source) {
        List<CinematicWaypoint> points = MatchManager.get().mode().getCinematicPoints();
        int n = points.size();
        points.clear();
        MatchManager manager = MatchManager.get();
        manager.markDirty();
        manager.saveMap();
        source.sendSuccess(() -> Component.translatable("classfrontmod.match.command.camera.clear", n), true);
        return n;
    }

    private static int listCameraPoints(CommandSourceStack source) {
        List<CinematicWaypoint> points = MatchManager.get().mode().getCinematicPoints();
        if (points.isEmpty()) {
            return fail(source, "classfrontmod.match.command.camera.none");
        }
        for (int i = 0; i < points.size(); i++) {
            CinematicWaypoint w = points.get(i);
            int idx = i + 1;
            source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                    "  #%d  %.1f %.1f %.1f  (yaw %.1f pitch %.1f)", idx, w.x(), w.y(), w.z(), w.yaw(), w.pitch())), false);
        }
        if (points.size() % 2 == 1) {
            source.sendSuccess(() -> Component.translatable("classfrontmod.match.command.camera.add.odd", points.size()), false);
        }
        return points.size();
    }

    // ---------------------------------------------------------------- mapname（过场主标题）

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> mapname() {
        return Commands.literal("mapname")
                .then(Commands.argument("name", StringArgumentType.greedyString())
                        .executes(ctx -> setMapName(ctx.getSource(), StringArgumentType.getString(ctx, "name"))));
    }

    private static int setMapName(CommandSourceStack source, String rawName) {
        String name = rawName == null ? "" : rawName.trim();
        if (name.length() > 48) {
            name = name.substring(0, 48);
        }
        if (name.isEmpty()) {
            return fail(source, "classfrontmod.match.command.mapname.empty");
        }
        MatchManager manager = MatchManager.get();
        manager.mode().setMapName(name);
        manager.markDirty();
        manager.saveMap();
        String finalName = name;
        source.sendSuccess(() -> Component.translatable("classfrontmod.match.command.mapname.set", finalName), true);
        return 1;
    }

    // ---------------------------------------------------------------- 对局控制

    private static int start(CommandSourceStack source) {
        MatchManager manager = MatchManager.get();
        if (manager.level() == null) {
            return fail(source, "classfrontmod.match.command.no_level");
        }
        if (manager.mode().getCapturePoints().isEmpty()) {
            return fail(source, "classfrontmod.match.command.start.no_points");
        }
        manager.startMatch();
        source.sendSuccess(() -> Component.translatable("classfrontmod.match.command.start"), true);
        return 1;
    }

    private static int stop(CommandSourceStack source) {
        MatchManager.get().stopMatch();
        source.sendSuccess(() -> Component.translatable("classfrontmod.match.command.stop"), true);
        return 1;
    }

    private static int save(CommandSourceStack source) {
        boolean ok = MatchManager.get().saveMap(true);
        source.sendSuccess(() -> Component.translatable(ok
                ? "classfrontmod.match.command.save.ok" : "classfrontmod.match.command.save.fail"), true);
        return ok ? 1 : 0;
    }

    private static int load(CommandSourceStack source) {
        MatchManager manager = MatchManager.get();
        ServerLevel level = manager.level();
        if (level == null) {
            return fail(source, "classfrontmod.match.command.no_level");
        }
        boolean ok = DominationMapData.load(level, manager.mode());
        if (ok) {
            manager.markDirty();
        } else {
            // 文件不存在/解析失败时内存已被清空，必须把「空」同步给客户端；
            // 但不能置 dirty —— 否则会把空配置写进这个存档。
            manager.requestSync();
        }
        source.sendSuccess(() -> Component.translatable(ok
                ? "classfrontmod.match.command.load.ok" : "classfrontmod.match.command.load.fail"), true);
        return ok ? 1 : 0;
    }

    private static int info(CommandSourceStack source) {
        MatchManager manager = MatchManager.get();
        source.sendSuccess(() -> Component.translatable("classfrontmod.match.command.info",
                manager.mode().getCapturePoints().size(),
                manager.mode().getAmmoPoints().size(),
                manager.mode().getScoreLimit(),
                manager.isRunning() ? manager.mode().stageId() : MatchStage.ID_NONE), false);
        return 1;
    }

    // ---------------------------------------------------------------- 语音设置

    private static int openVoice(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            return fail(source, "classfrontmod.match.command.need_player");
        }
        com.classfront.classfrontmod.match.ClientboundOpenVoiceScreenPacket.open(player);
        source.sendSuccess(() -> Component.translatable("classfrontmod.match.command.voice.open"), false);
        return 1;
    }

    private static int openTeams(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            return fail(source, "classfrontmod.match.command.need_player");
        }
        ClientboundOpenTeamScreenPacket.open(player);
        source.sendSuccess(() -> Component.translatable("classfrontmod.match.command.teams.open"), false);
        return 1;
    }

    // ---------------------------------------------------------------- 工具

    private static int fail(CommandSourceStack source, String key, Object... args) {
        source.sendFailure(Component.translatable(key, args));
        return 0;
    }

    private static List<String> pointTitles() {
        List<String> out = new ArrayList<>(MatchManager.get().mode().getCapturePoints().size());
        for (CapturePoint point : MatchManager.get().mode().getCapturePoints()) {
            out.add(point.title);
        }
        return out;
    }

    private static List<String> teamNames() {
        return List.of("teamA", "teamB");
    }

    @Nullable
    private static MatchTeam resolveTeam(String arg) {
        if (arg == null) {
            return null;
        }
        return switch (arg.toLowerCase()) {
            case "teama", "a", "team_a" -> MatchManager.get().mode().players().teamA();
            case "teamb", "b", "team_b" -> MatchManager.get().mode().players().teamB();
            default -> null;
        };
    }

    @Nullable
    private static CapturePoint findPoint(MatchManager manager, String title) {
        for (CapturePoint point : manager.mode().getCapturePoints()) {
            if (point.title.equalsIgnoreCase(title)) {
                return point;
            }
        }
        return null;
    }

    private static String nextTitle(List<CapturePoint> points) {
        for (String candidate : POINT_TITLES) {
            boolean used = false;
            for (CapturePoint point : points) {
                if (point.title.equals(candidate)) {
                    used = true;
                    break;
                }
            }
            if (!used) {
                return candidate;
            }
        }
        return "P" + (points.size() + 1);
    }
}
