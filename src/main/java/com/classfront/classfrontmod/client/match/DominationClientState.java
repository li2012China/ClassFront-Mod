package com.classfront.classfrontmod.client.match;

import com.classfront.classfrontmod.match.AmmoPoint;
import com.classfront.classfrontmod.match.CapturePoint;
import com.classfront.classfrontmod.match.CapturePointBase;
import com.classfront.classfrontmod.match.ClientboundMatchEventPacket;
import com.classfront.classfrontmod.match.ClientboundMatchStatePacket;
import com.classfront.classfrontmod.match.MatchStage;
import com.classfront.classfrontmod.match.MatchTimer;
import com.classfront.classfrontmod.match.MatchTeam;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 客户端对局状态（HUD / 世界渲染共用一份）。
 *
 * <p>两个要点：</p>
 * <ol>
 *   <li><b>就地更新</b>：收到状态包时按序改写已有的 {@link CapturePoint} 对象，绝不重建列表 ——
 *       世界渲染持有这些引用，重建会让图标与进度环每 2 tick 闪一次。</li>
 *   <li><b>队伍对象也要固定</b>：{@code "TeamA"} 永远解析到同一个 {@link MatchTeam} 实例，
 *       渲染时可以直接比较引用。</li>
 * </ol>
 */
public final class DominationClientState {

    private static final MatchTeam TEAM_A = MatchTeam.teamA();
    private static final MatchTeam TEAM_B = MatchTeam.teamB();

    /** 热身「等待玩家」HUD 里显示的对局人数上限（照 BF 的 20）。 */
    public static final int MATCH_MAX_PLAYERS = 20;

    /** HUD 弹出提示的配色（照 BF：占领蓝、击杀黄、助攻青、爆头绿、守住据点金）。 */
    private static final int COLOR_CAPTURED = 0x55AAFF;
    private static final int COLOR_KILL = 0xFFFF55;
    private static final int COLOR_ASSIST = 0x55FFFF;
    private static final int COLOR_HEADSHOT = 0x55FF55;
    private static final int COLOR_DEFENDED = 0xFFAA00;

    private static final List<CapturePoint> POINTS = new ArrayList<>();
    private static final List<AmmoPoint> AMMO_POINTS = new ArrayList<>();
    private static final java.util.Map<java.util.UUID, MatchTeam> PLAYER_TEAMS = new java.util.HashMap<>();

    private static String stage = MatchStage.ID_NONE;
    private static int remainingTicks;
    private static int scoreA;
    private static int scoreB;
    @Nullable
    private static MatchTeam myTeam;

    private static String bannerLang = "";
    private static String bannerTeam = "";
    private static int bannerTicks;
    private static int bannerTotal;

    /** 顶部居中的「据点被夺 / 占领」通报（和准星旁的击杀提示分开，各占各的位置）。 */
    @Nullable
    private static Component announceText;
    private static int announceColor = 0xFFFFFF;
    private static int announceTicks;
    private static int announceTotal;

    private DominationClientState() {
    }

    // ---------------------------------------------------------------- 查询

    public static List<CapturePoint> points() {
        return POINTS;
    }

    public static List<AmmoPoint> ammoPoints() {
        return AMMO_POINTS;
    }

    public static boolean active() {
        return !MatchStage.ID_NONE.equals(stage);
    }

    /** 当前是否处于热身阶段（用于 HUD 显示「等待玩家」）。 */
    public static boolean isWarmup() {
        return MatchStage.ID_WARMUP.equals(stage);
    }

    /**
     * 热身阶段 HUD 用的「等待玩家」人数：已加入对局的人数。
     * 数据来自状态包里的 {@code playerTeams}（每次同步都刷新），所以热身期也实时准确。
     */
    public static int waitingPlayers() {
        return PLAYER_TEAMS.size();
    }

    public static String stage() {
        return stage;
    }

    public static int remainingTicks() {
        return remainingTicks;
    }

    public static int scoreA() {
        return scoreA;
    }

    public static int scoreB() {
        return scoreB;
    }

    @Nullable
    public static MatchTeam myTeam() {
        return myTeam;
    }

    public static MatchTeam teamA() {
        return TEAM_A;
    }

    public static MatchTeam teamB() {
        return TEAM_B;
    }

    public static int scoreLimit() {
        return Math.max(1, POINTS.size()) * 100;
    }

    /** 剩余<b>实际秒数</b>：{@code remainingTicks} 的单位是 ST，1 ST ≈ 1.05 秒。 */
    public static int remainingSeconds() {
        return MatchTimer.stToSeconds(remainingTicks);
    }

    public static String timerText() {
        int secs = remainingSeconds();
        return String.format("%d:%02d", secs / 60, secs % 60);
    }

    @Nullable
    public static MatchTeam teamByName(String name) {
        if (MatchTeam.TEAM_A.equals(name)) {
            return TEAM_A;
        }
        return MatchTeam.TEAM_B.equals(name) ? TEAM_B : null;
    }

    /** 队伍显示色：中立灰、否则队伍色。 */
    public static int colorOf(@Nullable MatchTeam team) {
        return team == null ? 0x9A9A9A : team.getColor();
    }

    // ---------------------------------------------------------------- 横幅

    @Nullable
    public static Component bannerComponent() {
        if (bannerTicks <= 0 || bannerLang.isEmpty()) {
            return null;
        }
        if (bannerTeam.isEmpty()) {
            return Component.translatable(bannerLang);
        }
        MatchTeam team = teamByName(bannerTeam);
        return Component.translatable(bannerLang, team == null
                ? Component.literal(bannerTeam) : team.display());
    }

    public static int bannerTicks() {
        return bannerTicks;
    }

    public static float bannerAlpha() {
        if (bannerTicks <= 0 || bannerTotal <= 0) {
            return 0.0F;
        }
        int fade = Math.min(10, bannerTotal / 4);
        int elapsed = bannerTotal - bannerTicks;
        return Math.min(1.0F, Math.min(elapsed, bannerTicks) / (float) Math.max(1, fade));
    }

    // ---------------------------------------------------------------- 据点通报（顶部居中）

    /**
     * 打一条「据点被夺 / 占领」通报。
     *
     * <p>位置固定在屏幕顶部居中（{@code DominationHud#renderAnnounce}）—— 那块地方是<b>结果性通报</b>专用的，
     * 击杀 / 爆头这类瞬时反馈走准星旁的 {@link MatchPopups}，两者互不抢位置。</p>
     */
    private static void announce(@NotNull Component text, int color, int ticks) {
        announceText = text;
        announceColor = color & 0xFFFFFF;
        announceTicks = ticks > 0 ? ticks : 60;
        announceTotal = announceTicks;
    }

    @Nullable
    public static Component announceComponent() {
        return announceTicks > 0 ? announceText : null;
    }

    public static int announceColor() {
        return announceColor;
    }

    public static float announceAlpha() {
        if (announceTicks <= 0 || announceTotal <= 0) {
            return 0.0F;
        }
        int fade = Math.min(10, announceTotal / 4);
        int elapsed = announceTotal - announceTicks;
        return Math.min(1.0F, Math.min(elapsed, announceTicks) / (float) Math.max(1, fade));
    }

    // ---------------------------------------------------------------- 收包

    public static void apply(ClientboundMatchStatePacket packet) {
        stage = packet.stage();
        remainingTicks = packet.remainingTicks();
        scoreA = packet.scoreA();
        scoreB = packet.scoreB();
        myTeam = switch (packet.myTeam()) {
            case ClientboundMatchStatePacket.TEAM_A -> TEAM_A;
            case ClientboundMatchStatePacket.TEAM_B -> TEAM_B;
            default -> null;
        };

        List<ClientboundMatchStatePacket.PointState> states = packet.points();
        // 数量变化才能增删（命令改动点位时）；其余情况全部就地更新
        while (POINTS.size() > states.size()) {
            POINTS.remove(POINTS.size() - 1);
        }
        while (POINTS.size() < states.size()) {
            POINTS.add(new CapturePoint(Vec3.ZERO, "?"));
        }
        for (int i = 0; i < states.size(); i++) {
            ClientboundMatchStatePacket.PointState s = states.get(i);
            CapturePoint point = POINTS.get(i);
            MatchTeam previous = point.getOwner();
            point.title = s.title();
            point.setCenter(new Vec3(s.x(), s.y(), s.z()));
            point.customBox = s.box();
            point.applyState(teamByName(s.owner()), teamByName(s.capturing()),
                    teamByName(s.lastProgress()), s.progress(), s.contested());
            if (previous != point.getOwner()) {
                // 归属翻转：进度动画直接从新值开始，别从旧值插过来
                point.snapAnimation();
            }
        }

        List<ClientboundMatchStatePacket.AmmoState> ammo = packet.ammoPoints();
        while (AMMO_POINTS.size() > ammo.size()) {
            AMMO_POINTS.remove(AMMO_POINTS.size() - 1);
        }
        while (AMMO_POINTS.size() < ammo.size()) {
            AMMO_POINTS.add(new AmmoPoint(Vec3.ZERO));
        }
        for (int i = 0; i < ammo.size(); i++) {
            ClientboundMatchStatePacket.AmmoState s = ammo.get(i);
            AMMO_POINTS.get(i).setCenter(new Vec3(s.x(), s.y(), s.z()));
        }

        PLAYER_TEAMS.clear();
        for (ClientboundMatchStatePacket.PlayerTeam t : packet.playerTeams()) {
            MatchTeam team = switch (t.team()) {
                case ClientboundMatchStatePacket.TEAM_A -> TEAM_A;
                case ClientboundMatchStatePacket.TEAM_B -> TEAM_B;
                default -> null;
            };
            if (team != null) {
                PLAYER_TEAMS.put(t.uuid(), team);
            }
        }
    }

    /** 某玩家所属队伍（名牌与友军标记用）。 */
    @Nullable
    public static MatchTeam playerTeam(java.util.UUID uuid) {
        return PLAYER_TEAMS.get(uuid);
    }

    public static void acceptEvent(ClientboundMatchEventPacket packet) {
        switch (packet.event()) {
            // 占领也是计分反馈，跟击杀一样走准星旁的 popup（蓝色 +3）
            case ClientboundMatchEventPacket.EVENT_CAPTURED -> MatchPopups.push(
                    Component.translatable("classfrontmod.match.popup.captured"),
                    COLOR_CAPTURED, packet.ticks());
            // 据点被夺是结果性通报：走屏幕顶部居中那块
            case ClientboundMatchEventPacket.EVENT_LOST -> announce(
                    Component.translatable("classfrontmod.match.notice.lost", packet.text()),
                    0xFF5555, packet.ticks() > 0 ? packet.ticks() : 60);
            // 击杀 / 助攻 / 爆头 / 守住据点都是打出来的瞬时反馈：
            // 照 BF 走 HUD 弹出提示（一次爆头击杀会连弹「击杀 +1」「爆头 +1」），不占通知卡片
            case ClientboundMatchEventPacket.EVENT_KILL -> MatchPopups.push(
                    Component.translatable("classfrontmod.match.popup.kill"),
                    COLOR_KILL, packet.ticks());
            case ClientboundMatchEventPacket.EVENT_ASSIST -> MatchPopups.push(
                    Component.translatable("classfrontmod.match.popup.assist"),
                    COLOR_ASSIST, packet.ticks());
            case ClientboundMatchEventPacket.EVENT_DEFENDED -> MatchPopups.push(
                    Component.translatable("classfrontmod.match.popup.defended"),
                    COLOR_DEFENDED, packet.ticks());
            case ClientboundMatchEventPacket.EVENT_HEADSHOT -> MatchPopups.push(
                    Component.translatable("classfrontmod.match.popup.headshot"),
                    COLOR_HEADSHOT, packet.ticks());
            case ClientboundMatchEventPacket.EVENT_BANNER -> {
                bannerLang = packet.text();
                bannerTeam = packet.teamName();
                bannerTicks = packet.ticks() > 0 ? packet.ticks() : 80;
                bannerTotal = bannerTicks;
            }
            default -> {
                // 未知类型：忽略（向前兼容）
            }
        }
    }

    // ---------------------------------------------------------------- 每 tick

    public static void clientTick() {
        if (bannerTicks > 0) {
            bannerTicks--;
        }
        if (announceTicks > 0) {
            announceTicks--;
        }
        MatchPopups.tick();
        for (CapturePoint point : POINTS) {
            point.clientTick();
        }
    }

    /** 退出世界时清空，免得下次进来先闪一下上一局的数据。 */
    public static void reset() {
        POINTS.clear();
        AMMO_POINTS.clear();
        PLAYER_TEAMS.clear();
        stage = MatchStage.ID_NONE;
        remainingTicks = 0;
        scoreA = 0;
        scoreB = 0;
        myTeam = null;
        bannerTicks = 0;
        bannerLang = "";
        bannerTeam = "";
        announceTicks = 0;
        announceText = null;
        MatchPopups.clear();
    }

    /** 该点当前应当显示的颜色。 */
    public static int ownerColor(CapturePointBase point) {
        return colorOf(point.getCurrentOwner());
    }
}
