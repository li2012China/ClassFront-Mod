package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.entity.RecruitEntity;
import com.classfront.classfrontmod.entity.bot.BotObjectives;
import com.classfront.classfrontmod.entity.bot.BotSpawner;
import com.classfront.classfrontmod.match.loadout.Loadout;
import com.classfront.classfrontmod.match.loadout.SoldierClass;
import com.classfront.classfrontmod.gun.verify.GunDamageTypes;
import com.classfront.classfrontmod.gun.item.GunItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 征服模式主类，对应 BlockFront 的 {@code sJ}。
 *
 * <p>持有占领点/弹药点列表、队伍管理、以及整条阶段机。所有对外的「事情发生了」
 * （占领、击杀、AI 目标、胜负）都从这里出去。</p>
 *
 * <p>它实现 {@link BotObjectives}（= BF 的 {@code rU}）—— 这是人机系统的<b>唯一接入点</b>：
 * Bot 的生成器与行为 Goal 只认这个接口，不认征服模式本身。于是换一个模式只要再实现一次
 * 这几个方法，同一套 Bot 就能用。</p>
 *
 * <p>另外两个接口是玩家功能的开关：</p>
 * <ul>
 *   <li>{@link ClassSystem}（= BF 的 {@code rX}）：模式支持兵种系统 → 重生时弹兵种选择屏。</li>
 *   <li>{@link TeamSwitchable}（= BF 的 {@code sm}）：模式允许局内换队 → 暂停菜单出现按钮。</li>
 * </ul>
 */
public final class DominationGameMode implements BotObjectives, ClassSystem, TeamSwitchable {

    /** 换队冷却（服务端 tick）。BF 征服是 2400 tick = 2 分钟。 */
    public static final int TEAM_SWITCH_COOLDOWN = 2400;

    /** 每队维持的 Bot 数量（{@link BotObjectives#botsPerTeam}；BF 征服也是 8）。 */
    public static final int BOTS_PER_TEAM = 8;

    private final List<CapturePoint> points = new ArrayList<>();
    private final List<AmmoPoint> ammoPoints = new ArrayList<>();
    private final DominationPlayerManager players = new DominationPlayerManager();
    private final Set<UUID> playedIntro = new HashSet<>();
    /** 进局前的游戏模式，对局结束时还原（不然玩家会被永久留在冒险模式）。 */
    private final Map<UUID, GameType> savedGameModes = new HashMap<>();
    /** 死亡镜头锁定的本次重生点：镜头飞过去之后，真正的重生也用同一个点。 */
    private final Map<UUID, RespawnPoint> lockedRespawns = new HashMap<>();
    /** 准备阶段过场运镜的相机路径点（按顺序两两配对，每两个组成一段运镜）。 */
    private final List<CinematicWaypoint> cinematicPoints = new ArrayList<>();
    /** 地图名（过场主标题）；空串时退回存档世界名。 */
    private String mapName = "";

    /** 一次重生的落点（脚底世界坐标）与朝向。 */
    public record RespawnPoint(Vec3 pos, float yaw) {
    }

    @Nullable
    private MatchStage stage;

    /**
     * 助攻用的伤害账本：受害者 UUID →（攻击者 UUID → 累计伤害 + 最后一次命中的 tick）。
     *
     * <p>照 BF 的做法（玩家数据里那张 {@code Object2FloatOpenHashMap} 伤害表）：
     * 有人倒下时，除击杀者外伤害最高的<b>同队</b>成员记一次助攻。
     * 只在计分阶段记账，一名受害者结算完就删掉他的条目。</p>
     */
    private final Map<UUID, Map<UUID, DamageEntry>> damageLog = new HashMap<>();
    /** 助攻有效期（服务端 tick）：超过这个时间打出的伤害就不再算数（10 秒）。 */
    private static final int ASSIST_WINDOW = 20 * 10;
    /** 账本容量上限，超了就整本清一遍过期的 —— 免得长时间对局无限增长。 */
    private static final int DAMAGE_LOG_LIMIT = 256;

    // ---------------------------------------------------------------- 人机复活 / 回血

    /**
     * 每队<b>在场存活</b>的 Bot 计数（按队伍名索引）。
     *
     * <p>★ 为什么不用 {@link BotSpawner#count} 在死亡瞬间判断：{@code LivingDeathEvent}
     * 触发时实体还没被移除（{@code Entity#isAlive()} 仍返回 true），直接用实体遍历来数会
     * 把「正在死的那只」也算进去，导致 {@code count == 上限} 而永远不补员 —— 表现就是
     * 「人机死光了不再复活」。这里用「生成 +1 / 阵亡 −1」的显式计数，绕开死亡瞬间的竞态。</p>
     */
    private final Map<String, Integer> botAlive = new HashMap<>();

    /**
     * 每个参战实体「最后一次受到伤害的服务端 tick」。用于脱战回血：离开战斗一段时间后
     * 才开始慢慢回血（参考 BlockFront 的脱战回血机制）。
     */
    private final Map<UUID, Long> lastHurtTick = new HashMap<>();

    /** 脱战回血的宽限时间（服务端 tick，4 秒）：这段时间内挨过打就不回血。 */
    private static final long REGEN_GRACE_TICKS = 20 * 4L;
    /** 每个 ST（阶段 tick ≈ 1.05 秒）回血多少点（2 点/ST ≈ 约 2 点/秒）。 */
    private static final float REGEN_PER_ST = 2.0F;

    /**
     * ★ 阶段节流：每 {@value #STAGE_TICK_PERIOD} 个服务端 tick 才真正推进一次阶段。
     *
     * <p>BlockFront 的 {@code StageManager#tick} 末尾是
     * {@code if (tickCounter++ >= 20) { tickCounter = 0; stage.tick(); }} ——
     * 也就是每 21 次调用才 tick 一次。<b>整个征服模式的数值体系都建立在这个「阶段 tick」上</b>，
     * 占领推进、回退、计分、计时器、弹药点全部以它为时间单位。</p>
     *
     * <p>定义为 ST（stage tick）：<b>1 ST = 21 服务端 tick ≈ 1.05 秒；60 ST = 1 分钟（名义）</b>。</p>
     */
    public static final int STAGE_TICK_PERIOD = 21;
    /** 1 ST ≈ 1.05 秒。 */
    public static final float SECONDS_PER_ST = STAGE_TICK_PERIOD / 20.0F;
    /** 阶段节流计数器（单位：服务端 tick）。 */
    private int stageTickCounter;

    /** 开球清掉落物的搜索半径（格）—— 只扫战场，没必要满世界跑。 */
    private static final double DROP_CLEAR_RADIUS = 128.0;
    /** 单次查询的掉落物上限，防止在刷怪塔/自动农场里捞出上万件。 */
    private static final int DROP_CLEAR_LIMIT = 4096;

    // ---------------------------------------------------------------- 数据访问

    public List<CapturePoint> getCapturePoints() {
        return points;
    }

    public List<AmmoPoint> getAmmoPoints() {
        return ammoPoints;
    }

    /** 过场运镜路径点（按添加顺序；两两配对成一段运镜）。 */
    public List<CinematicWaypoint> getCinematicPoints() {
        return cinematicPoints;
    }

    public String getMapName() {
        return mapName;
    }

    public void setMapName(@Nullable String name) {
        this.mapName = name == null ? "" : name.trim();
    }

    /** 过场主标题：优先用地图名，未设置时退回存档世界名。 */
    public String mapNameOrDefault(@Nullable ServerLevel level) {
        if (mapName != null && !mapName.isBlank()) {
            return mapName;
        }
        if (level != null && level.getServer() != null) {
            String n = level.getServer().getWorldData().getLevelName();
            if (n != null && !n.isBlank()) {
                return n;
            }
        }
        return "MAP";
    }

    public DominationPlayerManager players() {
        return players;
    }

    @Nullable
    public MatchStage stage() {
        return stage;
    }

    /**
     * 分数上限 = 点数 × 100（3 点 = 300）。
     *
     * <p><b>没有持有得分</b>，分数只来自占领（+3）与击杀（+1~+3），所以 300 分基本打不满，
     * 对局几乎总是按 20 分钟（名义）时间判定胜负。要更快分出胜负就把这里的 100 调小。</p>
     */
    public int getScoreLimit() {
        return Math.max(1, points.size()) * 100;
    }

    /** 占领半径（格）。 */
    public int getCaptureRadius(CapturePointBase point) {
        return CapturePointBase.DEFAULT_RADIUS;
    }

    /** 选点时的「拥挤惩罚」：每个比我更靠近该点的队友，给这个点加这么多格的距离。 */
    private static final double CROWD_PENALTY = 14.0D;
    /** 选点时扫描队友的半径（格）。 */
    private static final double CROWD_SCAN = 40.0D;

    public boolean running() {
        return stage != null;
    }

    public boolean isScoring() {
        return stage != null && stage.scoring();
    }

    public String stageId() {
        return stage == null ? MatchStage.ID_NONE : stage.id();
    }

    @Nullable
    public MatchTimer timer() {
        return stage == null ? null : stage.timer();
    }

    /** 剩余时间，<b>单位 ST</b>（×1.05 得实际秒数）。 */
    public int remainingTicks() {
        MatchTimer t = timer();
        return t == null ? 0 : t.remainingTicks();
    }

    // ---------------------------------------------------------------- 对局生命周期

    public void startMatch(ServerLevel level) {
        players.reset();
        botAlive.clear();
        lastHurtTick.clear();
        playedIntro.clear();
        lockedRespawns.clear();
        for (MatchTeam t : players.teams()) {
            t.setStat(MatchStats.SCORE, 0);
        }
        damageLog.clear();
        stageTickCounter = 0;
        stage = new WarmupStage();
        stage.onEnter(this, level);
    }

    /**
     * 由 {@link MatchManager} <b>每服务端 tick</b> 调用；这里先按 ST 节流，
     * 每 21 次才真正推进一次阶段（1 ST ≈ 1.05 秒）。
     */
    public void tick(ServerLevel level) {
        MatchStage current = stage;
        if (current == null) {
            return;
        }
        // ★ 节流（单位：服务端 tick）—— 阶段内的一切计数都是 ST，不要绕过这里
        if (stageTickCounter++ < STAGE_TICK_PERIOD - 1) {
            return;
        }
        stageTickCounter = 0;
        current.tick(this, level);
        if (!current.isFinished(this, level)) {
            return;
        }
        MatchStage next = current.next(this);
        current.onExit(this, level);
        if (next == null) {
            stage = null;
            MatchManager.get().endMatch();
        } else {
            stage = next;
            next.onEnter(this, level);
        }
    }

    /**
     * 占领推进。<b>每个 ST 调用一次</b>（由 {@link GameStage#tick} 驱动）。
     *
     * <p><b>不提供任何「持有得分」</b>：占着点不会随时间自动加分（用户明确要求）。
     * 团队分数只来自两处 —— ① 占领 +3（{@link #onCaptured}）；② 击杀系列
     * （{@link #onKill}，基础 +1，爆头 +1，杀掉正在占点的敌人 +1）。</p>
     */
    public void tickScoring(ServerLevel level) {
        for (CapturePoint point : points) {
            point.tick(this, level);
        }
        // 补员保险：万一存活计数因实体卸载等极端情况漂移，这里按场上真实数量兜底补满。
        // 正常路径（死亡即补）已经即时补员，这层只在计数失准时触发，不会重复刷兵。
        BotSpawner.replenish(level, this);
        // 脱战回血（参考 BlockFront）：离开战斗一段时间后慢慢回血。
        tickRegen(level);
    }

    /**
     * 记录某实体「这一刻挨了打」—— 用于重置脱战回血计时。
     * 任何伤害（含环境）都算，保证战斗中不回血。
     */
    public void noteHurt(@NotNull LivingEntity entity, @NotNull ServerLevel level) {
        lastHurtTick.put(entity.getUUID(), level.getGameTime());
    }

    /** 每个 ST 推进一次：离上次受伤超过宽限期、且未满血的真人 / Bot 缓慢回血。 */
    private void tickRegen(@NotNull ServerLevel level) {
        long now = level.getGameTime();
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator() || players.getTeam(player.getUUID()) == null) {
                continue;
            }
            healIfReady(player, now);
        }
        for (var entity : level.getAllEntities()) {
            if (entity instanceof RecruitEntity bot && bot.isAlive()) {
                healIfReady(bot, now);
            }
        }
    }

    private void healIfReady(@NotNull LivingEntity entity, long now) {
        if (entity.getHealth() >= entity.getMaxHealth()) {
            return;
        }
        long last = lastHurtTick.getOrDefault(entity.getUUID(), 0L);
        if (now - last >= REGEN_GRACE_TICKS) {
            entity.heal(REGEN_PER_ST);
        }
    }

    /** 占领完成回调：奖励、通知、音效。 */
    public void onCaptured(ServerLevel level, CapturePointBase point, MatchTeam newTeam, @Nullable MatchTeam oldTeam) {
        int radius = getCaptureRadius(point);
        // 团队分数 +3：一次占领只给一次，不管点里站了几个人
        newTeam.addStat(MatchStats.SCORE, 3);
        // 点内全员各自记一次奖励（个人面板用）；这张表也是「谁参与了这次占领」的凭证
        Set<UUID> participants = new HashSet<>();
        for (ServerPlayer player : point.playersInside(level, radius)) {
            if (newTeam.equals(players.getTeam(player.getUUID()))) {
                participants.add(player.getUUID());
                newTeam.addStat(MatchStats.CPOINTS, 1);
                players.addPlayerStat(player.getUUID(), MatchStats.SCORE, 3);
                players.addPlayerStat(player.getUUID(), MatchStats.CPOINTS, 1);
            }
        }
        // 双方收到不同文案 + 不同音效
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator()) {
                continue;
            }
            MatchTeam team = players.getTeam(player.getUUID());
            if (newTeam.equals(team)) {
                // 只有<b>亲自参与</b>（占领完成那一刻站在点里）的人弹「占领据点 +3」；
                // 其余队友照样听到占领音效，但不冒加分的提示 —— 没参与就不该报功
                if (participants.contains(player.getUUID())) {
                    sendEvent(player, ClientboundMatchEventPacket.EVENT_CAPTURED, newTeam.getName(), point.title, 0);
                }
                playToPlayer(player, MatchSounds.CAPTURED.get(), SoundSource.MUSIC, 1.0F, 1.0F);
            } else if (team != null && team.equals(oldTeam)) {
                sendEvent(player, ClientboundMatchEventPacket.EVENT_LOST, team.getName(), point.title, 0);
                playToPlayer(player, MatchSounds.LOST.get(), SoundSource.MUSIC, 1.0F, 1.0F);
            }
        }
        // 世界音（2.0 音量 → 半径 32 格）
        level.playSound(null, point.getCenter().x, point.getCenter().y, point.getCenter().z,
                MatchSounds.CAPTURED.get(), SoundSource.NEUTRAL, 2.0F, 1.0F);
        MatchManager.get().markDirty();
    }

    public void resetPoints() {
        for (CapturePoint point : points) {
            point.reset();
        }
    }

    // ---------------------------------------------------------------- 玩家

    /**
     * 为即将死亡（彻底死亡）的玩家锁定本次重生点，供死亡镜头飞过去；死亡镜头抵达后
     * 玩家重生时 {@link #sendToSpawn} 会直接复用这个点，避免镜头落点和真正重生点不一致。
     *
     * @param corpse 尸体（布娃娃）世界坐标：出生朝向会面向战场（尸体方向）
     */
    @Nullable
    public RespawnPoint peekRespawn(ServerPlayer player, Vec3 corpse) {
        MatchTeam team = players.getTeam(player.getUUID());
        BlockPos pos = team == null ? null : team.randomSpawn(player.getRandom());
        if (pos == null) {
            pos = fallbackSpawn();
        }
        if (pos == null) {
            return null;
        }
        Vec3 spawn = new Vec3(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        float yaw = 0.0F;
        if (corpse != null) {
            double dx = corpse.x - spawn.x;
            double dz = corpse.z - spawn.z;
            if (dx * dx + dz * dz > 1.0E-4) {
                // MC yaw=0 面向 +Z；forward = (-sin yaw, cos yaw)
                yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            }
        }
        RespawnPoint point = new RespawnPoint(spawn, yaw);
        lockedRespawns.put(player.getUUID(), point);
        return point;
    }

    /** 把玩家送回己方出生点（没有配置则回到地图兜底点）。 */
    public void sendToSpawn(ServerPlayer player) {
        // 对局绑在主世界：从别的维度重生/进来时也要拉回主世界，否则会被丢在坐标相同但
        // 完全是另一个地方的位置上（表现为「没重生在阵营重生点」）。
        ServerLevel target = MatchManager.get().level();
        if (target == null) {
            target = player.serverLevel();
        }
        RespawnPoint locked = lockedRespawns.remove(player.getUUID());
        if (locked != null) {
            player.teleportTo(target, locked.pos().x, locked.pos().y, locked.pos().z,
                    locked.yaw(), 0.0F);
            player.fallDistance = 0.0F;
            return;
        }
        MatchTeam team = players.getTeam(player.getUUID());
        BlockPos pos = team == null ? null : team.randomSpawn(player.getRandom());
        if (pos == null) {
            pos = fallbackSpawn();
        }
        if (pos == null) {
            return;
        }
        player.teleportTo(target, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5,
                player.getYRot(), player.getXRot());
        player.fallDistance = 0.0F;
    }

    // ---------------------------------------------------------------- 玩家准备 / 恢复

    /**
     * 把一名玩家置入战斗状态：<b>冒险模式 + 满血 + 清效果 + 发一套武器 + 送回己方出生点</b>。
     *
     * <p>开局、中途加入、每次重生都走这里 —— 保证「死了回来还是一身装备站在自家出生点」，
     * 而不是赤手空拳出现在世界出生点。</p>
     */
    public void preparePlayer(ServerPlayer player) {
        // 重生 / 中途加入 / 结束恢复：先把倒地与「彻底死亡豁免」状态清干净
        DownedManager.get().resetPlayer(player);
        MatchTeam team = players.getTeam(player.getUUID());
        if (team == null) {
            team = players.ensureAssigned(player);
        }
        savedGameModes.putIfAbsent(player.getUUID(), player.gameMode.getGameModeForPlayer());
        if (player.gameMode.getGameModeForPlayer() != GameType.ADVENTURE) {
            player.setGameMode(GameType.ADVENTURE);
        }
        // ★ 清隐身 + 收回飞行能力（照 BlockFront 的 pZ.a(...)）。
        //   原版 ServerPlayer#updateInvisibilityStatus 在旁观模式下会 setInvisible(true)，
        //   而 setGameMode 只在「目标不是旁观」时才走 setCamera + onUpdateAbilities
        //   —— 玩家已经是冒险模式时（每次重生都是）这条路不执行，隐身标记就残留下来了。
        //   必须在 onUpdateAbilities 之后再清，否则会被它按「有无隐身效果」重新写回去。
        Abilities abilities = player.getAbilities();
        abilities.mayfly = false;
        abilities.flying = false;
        player.onUpdateAbilities();
        if (!player.isSpectator()) {
            player.setInvisible(false);
        }
        player.setHealth(player.getMaxHealth());
        player.getFoodData().setFoodLevel(20);
        player.getFoodData().setSaturation(20.0F);
        player.getFoodData().setExhaustion(0.0F);
        player.removeAllEffects();
        player.setAirSupply(player.getMaxAirSupply());
        player.clearFire();
        player.fallDistance = 0.0F;
        // 每局一套统一装备：先清背包，免得上一局的枪和杂物带进新一局
        player.getInventory().clearContent();
        giveLoadout(player, team);
        player.inventoryMenu.broadcastChanges();
        sendToSpawn(player);
        // 兵种选择屏：<b>只在玩家还没手动选过兵种时自动弹一次</b>（新人引导）；
        // 之后一律由玩家按 M 键自己开 —— 每次重生都强制弹屏既打断节奏，
        // 单人模式下还会因为开屏暂停而掐断对局音乐。
        if (players.getPlayerStat(player.getUUID(), MatchStats.CLASS_PICKED) <= 0) {
            openClassScreen(player, team);
        }
    }

    /** 当前是否处在热身阶段（热身里换兵种可以立刻生效，还没开打）。 */
    public boolean inWarmup() {
        return stage != null && stage.id().equals(MatchStage.ID_WARMUP);
    }

    /**
     * 发一套装备：<b>主武器按已选兵种发</b>，护甲按<b>阵营</b>发一整套
     * （TeamA 西装 / TeamB 蓝白校服）。
     *
     * <p>副手是<b>禁用</b>的（对局期间整条槽锁死，见 {@link #lockOffhand}）—— 枪械的输入、
     * 换弹、机瞄全都只认主手，给一把拿在副手的枪只会让玩家按了没反应。</p>
     */
    private void giveLoadout(ServerPlayer player, @Nullable MatchTeam team) {
        boolean teamA = team == null || team.isTeamA();
        Loadout loadout = selectedClass(player).loadout(teamA).build(teamA);
        // 固定槽位：热键栏 0/1/2 = 主武器/副武器/近战，3..6 = 投掷物（按键 4~7），
        // 头/胸/腿/脚 = 阵营套装 4 件。热键栏 7、8 是预留位，一律留空。
        Loadout.applyToPlayer(player.serverLevel(), player, loadout, false);
    }

    // ---------------------------------------------------------------- 兵种（ClassSystem / rX）

    /** 玩家当前兵种；没选过时给 {@link SoldierClass#RIFLEMAN} 兜底。 */
    public SoldierClass selectedClass(ServerPlayer player) {
        int id = players.getPlayerStat(player.getUUID(), MatchStats.CLASS);
        SoldierClass cls = id < 0 ? null : SoldierClass.byId(id);
        return cls == null ? SoldierClass.RIFLEMAN : cls;
    }

    @Override
    public boolean isClassAllowed(SoldierClass cls) {
        return cls != null && !lockedClasses().contains(cls);
    }

    @Override
    public java.util.Set<SoldierClass> lockedClasses() {
        return Collections.emptySet();
    }

    @Override
    public int classLimit(SoldierClass cls) {
        return cls == null ? -1 : cls.defaultLimit();
    }

    @Override
    public void changeClass(ServerPlayer player, ServerLevel level, SoldierClass cls, int index) {
        if (cls == null || !isClassAllowed(cls)) {
            ClassFrontMod.LOGGER.warn("[match] {} 试图选一个不允许的兵种", player.getName().getString());
            return;
        }
        MatchTeam team = players.getTeam(player.getUUID());
        String teamName = team == null ? MatchTeam.TEAM_A : team.getName();
        // 限额：把「自己已经占着的那个名额」排除掉，否则换到自己已选的兵种会被判超编
        int limit = classLimit(cls);
        if (limit >= 0) {
            int myId = players.getPlayerStat(player.getUUID(), MatchStats.CLASS);
            int used = MatchUtil.classCount(this, cls, teamName);
            if (myId == cls.id()) {
                used = Math.max(0, used - 1);
            }
            if (used >= limit) {
                player.sendSystemMessage(Component.translatable(
                        "classfrontmod.class.error.limit",
                        Component.translatable(cls.langName()), limit));
                return;
            }
        }
        players.setPlayerStat(player.getUUID(), MatchStats.CLASS, cls.id());
        players.setPlayerStat(player.getUUID(), MatchStats.CLASS_INDEX, Math.max(0, index));
        players.setPlayerStat(player.getUUID(), MatchStats.CLASS_PICKED, 1);
        if (inWarmup()) {
            // 还没开打：直接换掉身上的装备，免得玩家拿着上一套枪进场
            giveLoadout(player, team);
            player.setHealth(player.getMaxHealth());
            player.inventoryMenu.broadcastChanges();
            player.sendSystemMessage(Component.translatable(
                    "classfrontmod.class.changed", Component.translatable(cls.langName())));
        } else {
            // ★ 交战中一律「下次重生才生效」：站在点里突然换枪既破坏手感，
            //   也等于给了「残血秒换兵种」的白嫖补给。BlockFront 也是这个规则。
            player.sendSystemMessage(Component.translatable(
                    "classfrontmod.class.changed.pending", Component.translatable(cls.langName())));
        }
        ClassFrontMod.LOGGER.info("[match] {} 选择兵种 {}", player.getName().getString(), cls.langName());
    }

    /** 让客户端弹兵种选择屏（带本队各兵种人数快照）。 */
    public void openClassScreen(ServerPlayer player, @Nullable MatchTeam team) {
        if (!running() || team == null) {
            return;
        }
        int[] counts = MatchUtil.classCounts(this, team.getName());
        int current = players.getPlayerStat(player.getUUID(), MatchStats.CLASS);
        MatchNetwork.sendTo(player, new ClientboundOpenClassPacket(
                team.isTeamA() ? 0 : 1, current, counts));
    }

    // ---------------------------------------------------------------- 换队（TeamSwitchable / sm）

    @Override
    public int switchTeamCooldownTicks() {
        return TEAM_SWITCH_COOLDOWN;
    }

    @Override
    @Nullable
    public Component canSwitchTeam(ServerPlayer player) {
        if (!running()) {
            return Component.translatable("classfrontmod.switchteam.error.disabled");
        }
        // 终局（任一方分数超过上限 75%）锁死换队
        if (!players.canSwitchTeams(getScoreLimit())) {
            return Component.translatable("classfrontmod.switchteam.error.scores");
        }
        MatchTeam mine = players.getTeam(player.getUUID());
        if (mine == null) {
            return Component.translatable("classfrontmod.switchteam.error.disabled");
        }
        // 自动平衡：换过去之后人数差不能拉大到 1 以上
        MatchTeam other = players.getTeam(mine.enemyName());
        if (other == null) {
            return Component.translatable("classfrontmod.switchteam.error.disabled");
        }
        int mineSize = players.size(mine.getName());
        int otherSize = players.size(other.getName());
        if (otherSize + 1 - (mineSize - 1) > 1) {
            return Component.translatable("classfrontmod.switchteam.error.balance");
        }
        return null;
    }

    @Override
    public void switchTeam(ServerLevel level, ServerPlayer player) {
        MatchTeam mine = players.getTeam(player.getUUID());
        if (mine == null) {
            return;
        }
        MatchTeam other = players.getTeam(mine.enemyName());
        if (other == null) {
            return;
        }
        players.setTeam(player.getUUID(), other.getName());
        // ★ 换队清空已选兵种（BF 既定行为）：套装与阵营绑定，留着旧兵种会拿到错阵营的枪
        players.clearPlayerStat(player.getUUID(), MatchStats.CLASS);
        players.clearPlayerStat(player.getUUID(), MatchStats.CLASS_INDEX);
        // 连「已选过」的标记一起清：换队后要重新选一次，才会拿到新阵营的枪
        players.clearPlayerStat(player.getUUID(), MatchStats.CLASS_PICKED);
        preparePlayer(player);
        level.players().forEach(p -> p.sendSystemMessage(Component.translatable(
                "classfrontmod.switchteam.broadcast", player.getName(), other.display())));
        ClassFrontMod.LOGGER.info("[match] {} 切换到 {}", player.getName().getString(), other.getName());
    }

    /**
     * 锁死副手：对局期间玩家副手槽必须为空，有东西就<b>退回背包</b>。
     *
     * <p>这是服务端兜底 —— 客户端虽然拦了 F 键交换（{@code OffhandLock#onKey}），
     * 但物品栏拖拽、掉落物拾取、命令给物品这些路径客户端拦不住，一律在这里兜住。</p>
     */
    public static void lockOffhand(ServerPlayer player) {
        ItemStack offhand = player.getItemInHand(InteractionHand.OFF_HAND);
        if (offhand.isEmpty()) {
            return;
        }
        if (player.getItemInHand(InteractionHand.MAIN_HAND).isEmpty()) {
            // 典型场景：玩家按了 F 把主手的枪换到了副手 —— 直接换回去，把这次交换原样撤销，
            // 别让枪「消失到背包里」（那样按一下 F 就等于丢枪）
            player.setItemInHand(InteractionHand.MAIN_HAND, offhand);
        } else {
            // 别的路径塞进来的东西：优先塞回背包，塞不下就地丢掉，绝不允许它留在副手
            Inventory inv = player.getInventory();
            if (!inv.add(offhand)) {
                player.drop(offhand, false, false);
            }
            inv.setChanged();
        }
        player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        player.inventoryMenu.broadcastChanges();
    }

    /**
     * 锁死<b>热键栏 7、8</b>（第 8、9 格）：BF 只用 0..6，这两格是预留位。
     *
     * <p>服务端兜底：客户端虽然吞了按键 8/9 且滚轮绕开这两格，但物品栏拖拽、
     * 命令给物品、某些容器交互这些路径客户端拦不住 —— 一律在这里清空，
     * 并且把"当前选中槽"压回 0..6（不然玩家会举着一个空手打完整局）。</p>
     */
    public static void lockReservedHotbar(ServerPlayer player) {
        Inventory inv = player.getInventory();
        boolean dirty = false;
        for (int slot = Loadout.RESERVED_FIRST_SLOT; slot <= Loadout.HOTBAR_LAST_SLOT; slot++) {
            ItemStack stack = inv.getItem(slot);
            if (stack.isEmpty()) {
                continue;
            }
            // 先摘出来清空（不能先 add —— Inventory#add 会往空槽 7/8 里再塞一份）
            ItemStack moved = stack.copy();
            inv.setItem(slot, ItemStack.EMPTY);
            if (!addToBackpack(inv, moved)) {
                player.drop(moved, false, false);
            }
            dirty = true;
        }
        if (inv.selected > Loadout.THROWABLE_LAST_SLOT || inv.selected < 0) {
            inv.selected = 0;
            dirty = true;
        }
        if (dirty) {
            inv.setChanged();
            player.inventoryMenu.broadcastChanges();
        }
    }

    /**
     * 把物品塞进<b>主背包（槽 9..35）</b>：先试着叠进已有的同类堆叠，再找空位。
     *
     * <p>刻意不用 {@link Inventory#add} —— 它会从热键栏 0 开始找空位，
     * 7、8 正是空着的那两格，物品会被"从预留位挪回预留位"。</p>
     */
    private static boolean addToBackpack(Inventory inv, ItemStack stack) {
        for (int i = Inventory.INVENTORY_SIZE; i < inv.getContainerSize(); i++) {
            ItemStack cur = inv.getItem(i);
            if (!cur.isEmpty() && ItemStack.isSameItemSameComponents(cur, stack)
                    && cur.getCount() < cur.getMaxStackSize()) {
                int move = Math.min(stack.getCount(), cur.getMaxStackSize() - cur.getCount());
                cur.grow(move);
                stack.shrink(move);
                if (stack.isEmpty()) {
                    return true;
                }
            }
        }
        for (int i = Inventory.INVENTORY_SIZE; i < inv.getContainerSize(); i++) {
            if (inv.getItem(i).isEmpty()) {
                inv.setItem(i, stack.copy());
                return true;
            }
        }
        return false;
    }

    /**
     * 开球：热身结束的那一刻把场子清干净 —— 所有人重新拉回出生点、重发一套装备、
     * 场上的掉落物全部蒸发。
     *
     * <p>热身期玩家会乱跑、乱开枪、乱丢东西，不重置的话开局就是一地狼藉。</p>
     */
    public void kickoff(ServerLevel level) {
        for (ServerPlayer player : level.players()) {
            preparePlayer(player);
        }
        clearDrops(level);
    }

    /**
     * 清掉落物：扫玩家与占领点周围的 {@link ItemEntity} 并直接 discard。
     *
     * <p>只扫战场周围 —— {@code EntitySectionStorage} 是按区块 X 轴逐段遍历的，
     * 拿一个覆盖全世界的 AABB 去查会跑几百万次区间判断，绝不能那么写。</p>
     */
    public void clearDrops(ServerLevel level) {
        List<Vec3> centers = new ArrayList<>();
        for (ServerPlayer player : level.players()) {
            centers.add(player.position());
        }
        for (CapturePoint point : points) {
            centers.add(point.getCenter());
        }
        if (centers.isEmpty()) {
            return;
        }
        List<ItemEntity> drops = new ArrayList<>();
        int removed = 0;
        for (Vec3 center : centers) {
            drops.clear();
            AABB box = new AABB(
                    center.x - DROP_CLEAR_RADIUS, center.y - DROP_CLEAR_RADIUS, center.z - DROP_CLEAR_RADIUS,
                    center.x + DROP_CLEAR_RADIUS, center.y + DROP_CLEAR_RADIUS, center.z + DROP_CLEAR_RADIUS);
            level.getEntities(EntityTypeTest.forClass(ItemEntity.class), box,
                    drop -> !drop.isRemoved(), drops, DROP_CLEAR_LIMIT);
            for (ItemEntity drop : drops) {
                if (drop.isRemoved()) {
                    continue;
                }
                drop.discard();
                removed++;
            }
        }
        if (removed > 0) {
            ClassFrontMod.LOGGER.info("[match] 开球清掉了 {} 个掉落物", removed);
        }
    }

    /** 单人还原（下线时调用）：把游戏模式还回去，免得下次进服还是冒险模式。 */
    public void restorePlayer(ServerPlayer player) {
        GameType original = savedGameModes.remove(player.getUUID());
        if (original != null && player.gameMode.getGameModeForPlayer() != original) {
            player.setGameMode(original);
        }
    }

    /** 对局结束：还原所有玩家的游戏模式，并清掉这一身的装备。 */
    public void restorePlayers(@Nullable ServerLevel level) {
        if (level != null) {
            for (ServerPlayer player : level.players()) {
                GameType original = savedGameModes.remove(player.getUUID());
                player.getInventory().clearContent();
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                player.removeAllEffects();
                player.setHealth(player.getMaxHealth());
                player.inventoryMenu.broadcastChanges();
                if (original != null && player.gameMode.getGameModeForPlayer() != original) {
                    player.setGameMode(original);
                }
            }
        }
        savedGameModes.clear();
    }

    /** 没有队伍出生点时的兜底落点：第一个占领点上方，再兜到世界出生点。 */
    @Nullable
    public BlockPos fallbackSpawn() {
        if (!points.isEmpty()) {
            BlockPos p = points.get(0).getBlockPos();
            return p.above(2);
        }
        return null;
    }

    /**
     * 给某名玩家下发准备阶段过场运镜（路径点数量不足一对 / 不在热身阶段时什么都不做）。
     * 客户端收到即开始运镜；战前动员语音由随后的 {@link #playIntro} 播放（与运镜同时开始）。
     */
    public void sendWarmupCinematic(ServerPlayer player) {
        if (!inWarmup()) {
            return;
        }
        int pairs = Math.min(cinematicPoints.size() / 2, 64);
        if (pairs <= 0) {
            return;
        }
        List<CinematicWaypoint> waypoints = List.copyOf(cinematicPoints.subList(0, pairs * 2));
        ServerLevel level = MatchManager.get().level();
        MatchNetwork.sendTo(player, new ClientboundWarmupCinematicPacket(mapNameOrDefault(level), waypoints));
    }

    /** 热身结束 / 中止：通知客户端立刻收起过场运镜（空路径点列表 = 收场）。 */
    public void stopWarmupCinematic(ServerLevel level) {
        ClientboundWarmupCinematicPacket stop = new ClientboundWarmupCinematicPacket("", List.of());
        for (ServerPlayer player : level.players()) {
            MatchNetwork.sendTo(player, stop);
        }
    }

    /** 每位玩家只播一次热身音乐 + 开局介绍。 */
    public void playIntro(ServerPlayer player) {
        if (!playedIntro.add(player.getUUID())) {
            return;
        }
        playTrackToPlayer(player, MatchSounds.MUSIC_WARMUP.get());
        // 战前动员语音 + 中下方字幕（音频/字幕来自每存档语音设置）
        VoiceSettingsManager.get().playRally(player);
        // 兵种屏不再每次重生都弹，这里给一次「按 M 换兵种」的提示就够了
        player.sendSystemMessage(Component.translatable("classfrontmod.class.hint"));
    }

    public void clearIntroFlags() {
        playedIntro.clear();
    }

    public void playMusicToAll(ServerLevel level, SoundEvent event) {
        for (ServerPlayer player : level.players()) {
            if (!player.isSpectator()) {
                playTrackToPlayer(player, event);
            }
        }
    }

    /**
     * 曲目级音乐（热身 / 开场 / 悬念 / 结算）：<b>先停后播</b>。
     *
     * <p>上一首曲目往往几十秒甚至更长，第二局开局时它可能还在响 ——
     * 不清掉的话新曲会被盖住，还会一直占着流式音源，表现出来就是
     * 「第一局有音乐，第二局开始完全没声」。</p>
     */
    public static void playTrackToPlayer(ServerPlayer player, SoundEvent event) {
        player.connection.send(new ClientboundStopSoundPacket(null, SoundSource.MUSIC));
        playToPlayer(player, event, SoundSource.MUSIC, 1.0F, 1.0F);
        ClassFrontMod.LOGGER.info("[match] 播放曲目 {} → {}",
                event.getLocation(), player.getGameProfile().getName());
    }

    /**
     * 定向播放（只发给这一名玩家）。
     *
     * <p>{@code level.playSound} 是「附近的玩家都听得到」，队伍专属音效必须避开它，
     * 否则占领方和失守方会听到同一段音乐。</p>
     */
    public static void playToPlayer(ServerPlayer player, SoundEvent event, SoundSource source,
                                    float volume, float pitch) {
        player.connection.send(new ClientboundSoundPacket(Holder.direct(event), source,
                player.getX(), player.getY(), player.getZ(), volume, pitch,
                player.level().getRandom().nextLong()));
    }

    public static void sendEvent(ServerPlayer player, byte type, String teamName, String text, int ticks) {
        MatchNetwork.sendTo(player,
                new ClientboundMatchEventPacket(type, teamName, text, ticks));
    }

    /**
     * 屏幕横幅（居中大字）。
     *
     * @param teamName 队伍 id 或空串；客户端据此本地化出「阵营A / 阵营B」
     */
    public void broadcastBanner(ServerLevel level, String langKey, @Nullable String teamName, int ticks) {
        for (ServerPlayer player : level.players()) {
            if (!player.isSpectator()) {
                MatchNetwork.sendTo(player, new ClientboundMatchEventPacket(
                        ClientboundMatchEventPacket.EVENT_BANNER, teamName == null ? "" : teamName, langKey, ticks));
            }
        }
    }

    /** 立刻中止阶段机（不触发 onExit，避免手动停止时又刷一批 AI）。 */
    public void abort() {
        stage = null;
        botAlive.clear();
        lastHurtTick.clear();
        lockedRespawns.clear();
    }

    // ---------------------------------------------------------------- AI（BotObjectives）

    /**
     * AI 的推进目标：最近的、不属于自己队伍的点；全占完了就冲敌方出生点。
     *
     * <p>{@link BotObjectiveGoal} 每次要出发时就问这个方法（对应 BF 的 {@code rU.a(nK)}）。</p>
     */
    @Override
    @Nullable
    public BlockPos objectiveFor(@NotNull RecruitEntity bot) {
        MatchTeam team = players.getTeam(bot.getTeamName());
        if (team == null) {
            return null;
        }
        CapturePoint target = findCaptureTarget(bot, team);
        if (target != null) {
            return target.getBlockPos();
        }
        MatchTeam enemy = players.getTeam(team.enemyName());
        return enemy == null ? null : enemy.randomSpawn(bot.getRandom());
    }

    /**
     * 挑一个要抢的点：<b>最近</b>，但要扣掉「已经被队友压满了」的权重。
     *
     * <p>之前是纯「最近的」，结果全队永远指向同一个点、排成一列挤过去（抱团）。
     * 现在给每个点加上 {@link #CROWD_PENALTY} ×「比我更靠近这个点的队友数」，
     * 于是队伍会自然分摊到几个点上 —— 这就是「分开行动」的来源。</p>
     */
    @Nullable
    private CapturePoint findCaptureTarget(RecruitEntity bot, MatchTeam team) {
        Vec3 pos = bot.position();
        List<RecruitEntity> mates = bot.level().getEntitiesOfClass(RecruitEntity.class,
                bot.getBoundingBox().inflate(CROWD_SCAN), e -> e != bot && e.isAlive() && bot.isAlly(e));
        CapturePoint best = null;
        double bestScore = Double.MAX_VALUE;
        for (CapturePoint point : points) {
            if (team.equals(point.getOwner())) {
                continue;   // 只抢不属于自己的点
            }
            double dist = Math.sqrt(point.getCenter().distanceToSqr(pos));
            int closer = 0;
            for (RecruitEntity mate : mates) {
                if (mate.position().distanceToSqr(point.getCenter()) < dist * dist) {
                    closer++;
                }
            }
            double score = dist + closer * CROWD_PENALTY;
            if (score < bestScore) {
                bestScore = score;
                best = point;
            }
        }
        return best;
    }

    /** 生成 / 补齐双方 Bot（{@link BotObjectives}）。 */
    @Override
    public void spawnBots(@NotNull ServerLevel level) {
        BotSpawner.spawnBase(level, this);
    }

    /** 兼容旧调用点：热身结束时刷兵。 */
    public void spawnInitialBots(ServerLevel level) {
        spawnBots(level);
    }

    /**
     * 单个 Bot 生成完成（{@link BotObjectives}）。
     *
     * <p>装备已经由 {@link BotSpawner} 发过了，这里只做「模式侧登记」：
     * 把它的队伍并入队伍管理，保证后续的阵营判定（能不能打他、算不算占点）都能查到。</p>
     */
    @Override
    public void onBotSpawned(@NotNull RecruitEntity bot, @NotNull Level level) {
        // 新兵刚落地：把可能残留的旧目标/旧感知清掉（补员是新建实体，这里主要是防御）
        bot.resetCombatMemory();
        // 确认它的队伍在队伍管理里查得到；查不到的话后续阵营判定会自然把它排除掉
        players.getTeam(bot.getTeamName());
        // 存活计数 +1（生成即满血，离开战斗后才会走脱战回血）
        botAlive.merge(bot.getTeamName(), 1, Integer::sum);
        lastHurtTick.remove(bot.getUUID());
    }

    /**
     * 用真实在场数回写存活计数（供 {@code BotSpawner#replenish} 纠正计数器漂移）。
     *
     * <p>极少数情况下 Bot 会因区块卸载而直接消失、不走死亡事件，导致 {@link #botAlive}
     * 比实际多算。每 ST 的兜底补员结束后把计数拉回真实值，避免计数器虚高、把该补的
     * 员漏掉。</p>
     */
    public void setBotAlive(@NotNull MatchTeam team, int n) {
        botAlive.put(team.getName(), Math.max(0, n));
    }

    /** 每队维持多少 Bot（{@link BotObjectives}）。 */
    @Override
    public int botsPerTeam(@NotNull MatchTeam team) {
        return BOTS_PER_TEAM;
    }

    /**
     * Bot 能不能占点（{@link BotObjectives}）。
     *
     * <p>征服模式下人机和真人一样能占点 —— 否则人数劣势的一方会因为 AI 站桩而更吃亏。</p>
     */
    @Override
    public boolean canBotCapture(@NotNull RecruitEntity bot) {
        return isScoring() && players.getTeam(bot.getTeamName()) != null;
    }

    /** AI 阵亡：同队补员 + 击杀者计分（击杀者可能是真人，也可能是敌方 AI）。 */
    @Override
    public void onBotKilled(@NotNull RecruitEntity bot, @NotNull DamageSource source) {
        ServerLevel level = bot.level() instanceof ServerLevel sl ? sl : null;
        MatchTeam team = players.getTeam(bot.getTeamName());
        if (team != null && level != null) {
            // 存活计数先 −1，再决定是否补员 —— 这一下绕开了「死亡瞬间 isAlive 仍为 true」
            // 的竞态，保证每死一只就立刻补一只，绝不会出现某一方人机越打越少直至全灭。
            int remaining = botAlive.merge(team.getName(), -1, Integer::sum);
            if (remaining < botsPerTeam(team)) {
                BotSpawner.spawn(level, this, team);
            }
        }
        onKill(source.getEntity(), bot, source);
    }

    /**
     * 击杀结算 —— 真人与 AI 走<b>同一套</b>规则（「每个成员击杀敌人 +1」）。
     *
     * <p>计分：基础 +1；<b>爆头</b>额外 +1；<b>死者正在占领据点</b>额外 +1。</p>
     *
     * <p>爆头直接看伤害类型：{@code GunFire} 命中头部时用的就是
     * {@link GunDamageTypes#BULLET_HEADSHOT}，不用再反推弹道。</p>
     *
     * <p>同队（含自伤）与无阵营的一律不计分。</p>
     *
     * <p>HUD 弹出提示<b>按加分项一条条弹</b>（照 BF 的 popup）：一次爆头击杀会连着弹
     * 「击杀 +1」「爆头 +1」，正好和 {@code gained} 对得上。</p>
     */
    public void onKill(@Nullable Entity killer, LivingEntity victim, DamageSource source) {
        if (killer == null) {
            return;
        }
        MatchTeam killerTeam = teamOf(killer);
        MatchTeam victimTeam = teamOf(victim);
        if (killerTeam == null || victimTeam == null || killerTeam.equals(victimTeam)) {
            return;
        }
        boolean headshot = source.is(GunDamageTypes.BULLET_HEADSHOT);
        boolean capturing = isCapturingPoint(victim, victimTeam);
        int gained = 1 + (headshot ? 1 : 0) + (capturing ? 1 : 0);
        killerTeam.addStat(MatchStats.SCORE, gained);
        grantAssist(victim, killer, killerTeam);
        if (!(killer instanceof ServerPlayer sp)) {
            return;                     // AI 没有个人面板，只给队伍加分
        }
        UUID ku = sp.getUUID();
        players.addPlayerStat(ku, MatchStats.KILLS, 1);
        players.addPlayerStat(ku, MatchStats.SCORE, gained);
        // 记「这把枪」的击杀（总结屏挑击杀最多的枪用）。枪以击杀瞬间主手物品判定。
        ItemStack held = sp.getMainHandItem();
        if (held.getItem() instanceof GunItem gk) {
            players.addPlayerStat(ku, MatchStats.GUN_KILL_PREFIX + gk.getGunId(), 1);
        }
        sendEvent(sp, ClientboundMatchEventPacket.EVENT_KILL, "", "", 40);
        if (headshot) {
            sendEvent(sp, ClientboundMatchEventPacket.EVENT_HEADSHOT, "", "", 40);
        }
        if (capturing) {
            sendEvent(sp, ClientboundMatchEventPacket.EVENT_DEFENDED, "", "", 40);
        }
    }

    /**
     * 助攻结算：死者倒下前 {@value #ASSIST_WINDOW} tick 内打过他、又不是击杀者的
     * <b>同队</b>成员里，<b>累计伤害最高</b>的那一个 +1 分。
     *
     * <p>只认真人 —— AI 没有个人面板，给它记助攻既没处显示也不进记分板。</p>
     *
     * <p>一次只给一个人：BF 也是从伤害表里挑一个（避免一次击杀刷一排提示）。</p>
     */
    private void grantAssist(LivingEntity victim, @Nullable Entity killer, MatchTeam killerTeam) {
        Map<UUID, DamageEntry> byAttacker = damageLog.remove(victim.getUUID());
        if (byAttacker == null || byAttacker.isEmpty()) {
            return;
        }
        MinecraftServer server = victim.level().getServer();
        if (server == null) {
            return;
        }
        long now = victim.level().getGameTime();
        UUID killerId = killer == null ? null : killer.getUUID();
        ServerPlayer best = null;
        float bestAmount = 0.0F;
        for (Map.Entry<UUID, DamageEntry> entry : byAttacker.entrySet()) {
            UUID id = entry.getKey();
            if (killerId != null && id.equals(killerId)) {
                continue;
            }
            DamageEntry damage = entry.getValue();
            if (now - damage.tick() > ASSIST_WINDOW || damage.amount() <= bestAmount) {
                continue;
            }
            ServerPlayer candidate = server.getPlayerList().getPlayer(id);
            if (candidate == null || !killerTeam.equals(teamOf(candidate))) {
                continue;
            }
            best = candidate;
            bestAmount = damage.amount();
        }
        if (best == null) {
            return;
        }
        killerTeam.addStat(MatchStats.SCORE, 1);
        UUID assistId = best.getUUID();
        players.addPlayerStat(assistId, MatchStats.ASSISTS, 1);
        players.addPlayerStat(assistId, MatchStats.SCORE, 1);
        sendEvent(best, ClientboundMatchEventPacket.EVENT_ASSIST, "", "", 40);
    }

    /**
     * 给助攻账本记一笔伤害。只有「跨阵营 + 有明确攻击者 + 处于计分阶段」的伤害才记。
     * 由 {@code MatchEvents#onIncomingDamage} 在伤害<b>没被取消</b>时调用。
     */
    public void recordDamage(LivingEntity victim, @Nullable Entity attacker, float amount) {
        if (!isScoring() || attacker == null || amount <= 0.0F) {
            return;
        }
        if (attacker.getUUID().equals(victim.getUUID())) {
            return;
        }
        MatchTeam victimTeam = teamOf(victim);
        MatchTeam attackerTeam = teamOf(attacker);
        if (victimTeam == null || attackerTeam == null || victimTeam.equals(attackerTeam)) {
            return;
        }
        long now = victim.level().getGameTime();
        if (damageLog.size() > DAMAGE_LOG_LIMIT) {
            purgeDamageLog(now);
        }
        damageLog.computeIfAbsent(victim.getUUID(), key -> new HashMap<>(4))
                .merge(attacker.getUUID(), new DamageEntry(amount, now),
                        (old, fresh) -> new DamageEntry(old.amount() + fresh.amount(), fresh.tick()));
    }

    /** 清掉整本账本里已经过期的条目。 */
    private void purgeDamageLog(long now) {
        damageLog.entrySet().removeIf(victim -> {
            victim.getValue().entrySet().removeIf(hit -> now - hit.getValue().tick() > ASSIST_WINDOW);
            return victim.getValue().isEmpty();
        });
    }

    /** 助攻账本里的一条：累计伤害 + 最后一次命中的 tick。 */
    private record DamageEntry(float amount, long tick) {
    }

    /** 实体所属阵营：真人按 UUID，AI 按队伍名，其它（无主伤害）一律 null。 */
    @Nullable
    public MatchTeam teamOf(@Nullable Entity entity) {
        if (entity instanceof ServerPlayer player) {
            return players.getTeam(player.getUUID());
        }
        if (entity instanceof RecruitEntity bot) {
            return players.getTeam(bot.getTeamName());
        }
        return null;
    }

    /**
     * 该实体是否正在<b>占领</b>某个点：在点内，且它所属的队伍正是这个点的推进方。
     *
     * <p>只认「正在抢」，不认「守着自己的点」—— 后者的 {@code getCurrentOwner()}
     * 为 null（占领完成后进度归零、capturing 清空），自然不满足。</p>
     */
    private boolean isCapturingPoint(LivingEntity entity, MatchTeam team) {
        for (CapturePoint point : points) {
            if (!point.contains(entity, getCaptureRadius(point))) {
                continue;
            }
            if (team.equals(point.getCurrentOwner()) && !team.equals(point.getOwner())) {
                return true;
            }
        }
        return false;
    }

    /** AI 只能被敌对阵营伤害。 */
    public boolean canBotBeHurtBy(RecruitEntity bot, DamageSource source) {
        MatchTeam botTeam = players.getTeam(bot.getTeamName());
        if (botTeam == null) {
            return true;
        }
        if (source.getEntity() instanceof RecruitEntity other) {
            MatchTeam t = players.getTeam(other.getTeamName());
            return t != null && !t.equals(botTeam);
        }
        if (source.getEntity() instanceof Player player) {
            MatchTeam t = players.getTeam(player.getUUID());
            return t == null || !t.equals(botTeam);
        }
        // 环境伤害（摔落/火焰/爆炸无主）照常生效，否则 AI 会变成打不死的怪物
        return true;
    }

    // ---------------------------------------------------------------- 玩家击杀

    /** 真人阵亡：记一次死亡，再走统一击杀结算（击杀者可能是 AI）。 */
    public void onPlayerKilled(ServerPlayer victim, DamageSource source) {
        players.addPlayerStat(victim.getUUID(), MatchStats.DEATHS, 1);
        onKill(source.getEntity(), victim, source);
    }

    /**
     * 组装一名玩家的总结数据（结束屏用）。
     *
     * <p>队伍分数用 {@link MatchStats#SCORE} —— 它已经把击杀 + 助攻 + 占领据点全部累加进去了，
     * 正好对应需求里的「为队伍争取的分数（包括击杀、助攻、占领据点所得）」。</p>
     *
     * <p>最佳枪 = 本局用过的枪里击杀数最多的那把（{@link DominationPlayerManager#bestKillGun}）；
     * 一把没杀过人也还没记录时，退回当前主手那把，保证左边的人物至少有一把枪可端。</p>
     */
    public MatchSummaryData summaryFor(ServerPlayer player) {
        UUID id = player.getUUID();
        int kills = players.getPlayerStat(id, MatchStats.KILLS);
        int assists = players.getPlayerStat(id, MatchStats.ASSISTS);
        int deaths = players.getPlayerStat(id, MatchStats.DEATHS);
        int score = players.getPlayerStat(id, MatchStats.SCORE);
        int bullets = players.getPlayerStat(id, MatchStats.BULLETS);
        String gunId = players.bestKillGun(id);
        if (gunId.isEmpty()) {
            ItemStack held = player.getMainHandItem();
            if (held.getItem() instanceof GunItem g) {
                gunId = g.getGunId();
            }
        }
        return new MatchSummaryData(gunId, kills, assists, deaths, score, bullets);
    }

    /** 结束屏要展示的一名玩家数据快照。 */
    public record MatchSummaryData(String gunId, int kills, int assists, int deaths, int score, int bullets) {
    }

    /** 同队免伤；对自己只放行爆炸/火焰。 */
    public boolean canHurt(@Nullable Player attacker, Player victim) {
        if (attacker == null || attacker == victim) {
            return true;
        }
        MatchTeam a = players.getTeam(attacker.getUUID());
        MatchTeam b = players.getTeam(victim.getUUID());
        return a == null || b == null || !a.equals(b);
    }
}
