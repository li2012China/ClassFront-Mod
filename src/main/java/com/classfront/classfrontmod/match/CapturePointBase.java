package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.entity.RecruitEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 占领点基类 —— 整个征服模式的心脏，对应 BlockFront 的 {@code qd}。
 *
 * <p>每 <b>ST</b>（阶段 tick ≈ 1.05 秒）的判定链：<b>统计框内人数 → 严格多数 → 推进/回退</b>。
 * 所有手感差异都由子类覆写 {@link #getProgressSpeed} / {@link #getCaptureLimit} /
 * {@link #onNoContest} / {@link #canCapture} 决定。</p>
 */
public abstract class CapturePointBase {

    /**
     * 进度上限：满 12 完成占领。
     *
     * <p><b>单位是 ST</b>（1 ST ≈ 1.05 秒）：每 ST 推进「优势人数差」，所以
     * 单人占空点 = 12 ST ≈ <b>12.6 秒</b>，双人 6 ST，3 人 4 ST，6 人 2 ST，
     * 人数差 ≥ 12 时 1 ST 直接打满。1v1 / n v n 因为不是严格多数，永远不推进。</p>
     */
    public static final int CAPTURE_LIMIT = 12;
    /** 默认占领半径（格）。 */
    public static final int DEFAULT_RADIUS = 3;
    /** 争夺警报冷却基数（单位 ST，320 ST ≈ 5.6 分钟，实际再随机减 0~5）。 */
    private static final int ALARM_COOLDOWN = 320;
    /** 争夺滴答的间隔（单位 ST，5 ST ≈ 5.25 秒）。 */
    private static final int TICK_INTERVAL = 5;
    /** 世界图标淡出距离基准。 */
    public static final float FADE_DIST = 5.0F;

    protected Vec3 center;
    /** 点名 "A" / "B" / "C"。 */
    public String title = "A";
    @Nullable
    public MatchTeam owner;
    @Nullable
    public MatchTeam capturing;
    /** 上次推进进度的队伍：换队时用来打断（进度归零）。 */
    @Nullable
    public MatchTeam lastProgressTeam;
    /** 0 .. {@link #CAPTURE_LIMIT}。 */
    public int progress;
    public boolean contested;
    /** 自定义占领盒（覆盖半径）。 */
    @Nullable
    public AABB customBox;

    private final Map<String, Integer> teamCounts = new HashMap<>();
    private int alarmCooldown;
    private int tickCounter;
    private final float alarmPitch = 0.9F + 0.2F * (float) Math.random();

    // 客户端渲染插值（服务端不用）
    public float progressAnim;

    protected CapturePointBase(Vec3 center, String title) {
        this.center = center;
        this.title = title;
    }

    // ---------------------------------------------------------------- 覆写点

    /** 能否计入占领人数（默认过滤掉尸体）。 */
    protected boolean canCapture(LivingEntity entity) {
        return entity.isAlive();
    }

    /** 优势人数差 → 每个 ST 的推进量（2v1 差 1 → 每 ST +1，需 12 ST ≈ 12.6 秒）。 */
    protected int getProgressSpeed(int advantage) {
        return Math.max(1, advantage);
    }

    /** 进度上限。 */
    protected int getCaptureLimit() {
        return CAPTURE_LIMIT;
    }

    /**
     * 点内有人但不构成优势时调用。
     *
     * <p>{@code null} = 点内没有人；非 null = 有人（可能是守方单独守点）。
     * 基类行为是「立即归零」，征服模式覆写成渐进回退。</p>
     */
    protected void onNoContest(@Nullable MatchTeam team) {
        progress = 0;
    }

    // ---------------------------------------------------------------- 几何

    public Vec3 getCenter() {
        return center;
    }

    public void setCenter(Vec3 center) {
        this.center = center;
    }

    public BlockPos getBlockPos() {
        return BlockPos.containing(center);
    }

    /** 保底检测盒：中心上方 2.4 格的一个小盒（半径无效/为 0 时使用）。 */
    private AABB defaultBox() {
        return new AABB(center, center).inflate(0.55F, 1.1F, 0.55F).move(0.0, 2.4F, 0.0);
    }

    /**
     * ★ 垂直方向只往下扩 {@link #BOX_DOWN} 格。
     *
     * <p>曾经往下扩 3 格 —— 结果 MC 一层楼的地板只有 1 格厚，站在楼下
     * （脚在 {@code y-4}、身高 1.8 → 碰撞箱顶到 {@code y-2.2}）的 Bot
     * 正好和判定盒相交，「在楼下墙后面也能占领」。收到 1 格后
     * 只容忍坡道 / 台阶的高度差，隔一层楼就真的不算在点里了。</p>
     */
    private static final double BOX_DOWN = 1.0;

    public static AABB expandByRadius(Vec3 center, int radius) {
        double r = Math.max(1, radius);
        return new AABB(center.x - r, center.y - BOX_DOWN, center.z - r,
                center.x + r, center.y + 4.0, center.z + r);
    }

    public AABB getCaptureBox(int radius) {
        if (customBox != null) {
            return customBox;
        }
        return radius > 0 ? expandByRadius(center, radius) : defaultBox();
    }

    /** 某实体是否在点内。 */
    public boolean contains(LivingEntity entity, int radius) {
        return getCaptureBox(radius).intersects(entity.getBoundingBox());
    }

    /** 当前显示的占领方：正在争夺的队 > 有进度时的推进队。 */
    @Nullable
    public MatchTeam getCurrentOwner() {
        MatchTeam t = capturing;
        return t != null ? t : (progress > 0 ? lastProgressTeam : null);
    }

    @Nullable
    public MatchTeam getOwner() {
        return owner;
    }

    public int getProgress() {
        return progress;
    }

    public boolean isContested() {
        return contested;
    }

    public void reset() {
        owner = null;
        capturing = null;
        lastProgressTeam = null;
        progress = 0;
        contested = false;
        alarmCooldown = 0;
        teamCounts.clear();
    }

    // ---------------------------------------------------------------- 主循环

    /**
     * <b>每个阶段 tick（ST ≈ 1.05 秒）调用一次</b>，不是每服务端 tick。
     *
     * <p>调用链：{@code ServerTickEvent.Post → MatchManager → DominationGameMode.tick
     * → （每 21 次才放行一次）→ GameStage.tick → tickScoring → 本方法}。
     * 所以下面所有「每 tick」的语义都是 ST，换算秒数时乘 1.05。</p>
     *
     * <p>注意顺序：先清空计数 → 收集 → 求严格多数 → 推进/回退 → 音效。
     * 每一步的顺序都有讲究，见规格书第 14 章避坑指南。</p>
     */
    public void tick(DominationGameMode mode, ServerLevel level) {
        int radius = mode.getCaptureRadius(this);
        AABB box = getCaptureBox(radius);

        List<Player> players = level.getEntitiesOfClass(Player.class, box, p -> p.isAlive() && !p.isSpectator());
        List<RecruitEntity> bots = level.getEntitiesOfClass(RecruitEntity.class, box, RecruitEntity::isAlive);

        contested = false;
        teamCounts.clear();

        if (players.isEmpty() && bots.isEmpty()) {
            // ① 点内无人 → 回退（征服模式下是渐进回退）
            onNoContest(null);
            capturing = null;
            lastProgressTeam = null;
        } else {
            // ② 统计有效占领者。tickCount > 20 过滤掉刚出生/刚传送的玩家（位置还没同步）
            for (Player p : players) {
                if (!canCapture(p) || p.tickCount <= 20) {
                    continue;
                }
                MatchTeam t = mode.players().getTeam(p.getUUID());
                if (t != null) {
                    teamCounts.merge(t.getName(), 1, Integer::sum);
                }
            }
            for (RecruitEntity bot : bots) {
                if (!canCapture(bot) || bot.tickCount <= 20) {
                    continue;
                }
                MatchTeam t = mode.players().getTeam(bot.getTeamName());
                if (t != null) {
                    teamCounts.merge(t.getName(), 1, Integer::sum);
                }
            }

            // ③ 找人数最多的队 + 剩余各队人数之和；必须严格多数（maxCount > others）
            String maxTeam = null;
            int maxCount = 0;
            int others = 0;
            for (Map.Entry<String, Integer> e : teamCounts.entrySet()) {
                int c = e.getValue();
                if (c > maxCount) {
                    if (maxTeam != null) {
                        others += maxCount;
                    }
                    maxTeam = e.getKey();
                    maxCount = c;
                } else {
                    others += c;
                }
            }
            MatchTeam capturingTeam = (maxTeam != null && maxCount > others)
                    ? mode.players().getTeam(maxTeam) : null;

            contested = teamCounts.size() >= 2;

            // ④ 推进 / 回退
            if (capturingTeam != null && !capturingTeam.equals(owner)) {
                int limit = getCaptureLimit();
                // 「开始占领」的瞬间（上一刻没在占这只队 / 是空闲点）：只在此时播防空警报，
                // 避免每个 ST 都响。换队重新占、或占点被夺回后再次开占都会重新报警。
                boolean justStartedCapture = this.capturing == null || !capturingTeam.equals(this.capturing);
                if (lastProgressTeam != null && !lastProgressTeam.equals(capturingTeam)) {
                    progress = 0;   // ★ 换队打断：两队交替站点时不来回涨
                }
                lastProgressTeam = capturingTeam;
                capturing = capturingTeam;

                if (justStartedCapture) {
                    // 防空警报（参考 BlockFront 的 match.capturepoint.siren）：点中心播，
                    // 音量 15 → 半径约 240 格，守方与附近玩家都能听到。
                    level.playSound(null, center.x, center.y, center.z,
                            MatchSounds.SIREN.get(), SoundSource.AMBIENT, 15.0F, alarmPitch);
                    tickCounter = 0; // 重置滴答音计数，让警报后重新起拍
                }

                int speed = Math.max(1, getProgressSpeed(maxCount - others));
                for (int i = 0; i < speed && progress < limit; i++) {
                    progress++;
                }
                if (progress >= limit) {
                    // ⑤ 占领完成。oldTeam 必须是「翻转前」的归属，失守方靠它发通知
                    MatchTeam previous = owner;
                    owner = capturingTeam;
                    progress = 0;
                    lastProgressTeam = null;
                    capturing = null;
                    contested = false;
                    mode.onCaptured(level, this, capturingTeam, previous);
                }
            } else {
                onNoContest(capturingTeam);
                capturing = null;
            }
        }

        tickSounds(level, mode);
    }

    /**
     * 争夺滴答音：双方都在点内（contested）时，每 5 ST ≈ 5.25 秒一声，提示「这里在拉锯」。
     *
     * <p>防空警报（siren）不放这里 —— 它在「某个队开始占领不属于自己的点」那一刻播
     * （见 ④ 推进块），更符合 BlockFront「据点被占时拉响警报」的手感。</p>
     */
    private void tickSounds(ServerLevel level, DominationGameMode mode) {
        if (!mode.isScoring() || !contested) {
            return;
        }
        if (++tickCounter >= TICK_INTERVAL) {
            tickCounter = 0;
            level.playSound(null, center.x, center.y, center.z, MatchSounds.TICK.get(),
                    SoundSource.PLAYERS, 1.0F, 1.0F);
        }
        if (--alarmCooldown <= 0) {
            alarmCooldown = (int) (ALARM_COOLDOWN - 5 * level.random.nextFloat());
            level.playSound(null, center.x, center.y, center.z, MatchSounds.SIREN.get(),
                    SoundSource.AMBIENT, 15.0F, alarmPitch);
        }
    }

    // ---------------------------------------------------------------- 客户端插值

    /**
     * 客户端每渲染 tick（1/20 秒）收敛一次进度动画。
     *
     * <p>服务端这边是每 ST（≈1.05 秒）跳一格，客户端用 10 Hz 的状态包补成连续动画，
     * 所以收敛速度按「服务端一格 ≈ 21 客户端 tick」来取值，0.35 足够跟手又不拖影。</p>
     *
     * <p>归属翻转时调用 {@link #snapAnimation()}，不要让新进度从旧值插过来。</p>
     */
    public void clientTick() {
        progressAnim += (progress - progressAnim) * 0.35F;
        if (Math.abs(progress - progressAnim) < 0.02F) {
            progressAnim = progress;
        }
    }

    /** 强制动画直接从当前值开始（占领翻转时调用）。 */
    public void snapAnimation() {
        progressAnim = progress;
    }

    /** 进度环显示用的 0..1 值。 */
    public float progressRatio(int limit) {
        return limit <= 0 ? 0.0F : Mth.clamp(progressAnim / limit, 0.0F, 1.0F);
    }

    // ---------------------------------------------------------------- 网络

    /**
     * 把服务端状态写进客户端那边<b>同一个对象</b>里（不重建）。
     *
     * <p>客户端的世界渲染持有这些对象引用，重建会导致图标/进度环闪现。</p>
     */
    public void applyState(@Nullable MatchTeam owner, @Nullable MatchTeam capturing,
                           @Nullable MatchTeam lastProgress, int progress, boolean contested) {
        this.owner = owner;
        this.capturing = capturing;
        this.lastProgressTeam = lastProgress;
        this.progress = progress;
        this.contested = contested;
    }

    /** 世界内是否可见（距离剔除，供渲染层用）。 */
    public boolean visibleFrom(Vec3 camera, double maxDistance) {
        return camera.distanceToSqr(center) <= maxDistance * maxDistance;
    }

    /** 供命令/调试输出。 */
    public String describe() {
        return title + " @ " + (int) center.x + "," + (int) center.y + "," + (int) center.z
                + " owner=" + (owner == null ? "-" : owner.getName())
                + " progress=" + progress;
    }

    /** 把 BlockPos 转成中心为方块中心的坐标。 */
    public static Vec3 centerOf(BlockPos pos) {
        return new Vec3(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    /** 通知用：点内玩家列表。 */
    public List<ServerPlayer> playersInside(ServerLevel level, int radius) {
        return level.getEntitiesOfClass(ServerPlayer.class, getCaptureBox(radius), p -> p.isAlive() && !p.isSpectator());
    }
}
