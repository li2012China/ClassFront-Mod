package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.entity.RecruitEntity;
import com.classfront.classfrontmod.match.loadout.SoldierClass;
import com.classfront.classfrontmod.match.voices.BotVoiceLoader;
import com.classfront.classfrontmod.match.voices.VoicePack;
import com.classfront.classfrontmod.server.corpse.SableCorpseSpawner;
import com.classfront.classfrontmod.server.corpse.SableDownedRagdoll;
import com.classfront.classfrontmod.sound.BotVoiceSounds;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 倒地（Down But Not Out / DBNO）系统：服务端权威状态机，<b>玩家与 AI 士兵通用</b>。
 *
 * <ul>
 *   <li>对局中单位生命归零时不直接死亡，而是进入<b>倒地</b>：5 点倒地血量 + 20 秒挣扎时间；
 *       玩家实体由 Sable 的布娃娃接管（视角绑定尸体、可被拖动），AI 则停手待救。</li>
 *   <li>倒地期间再次受到伤害直接扣倒地血量；倒地血量归零、时间走完或被敌人处决 → <b>彻底死亡</b>。</li>
 *   <li>同队队友（玩家按 F / 长按右键拖动；AI 走 {@code BotReviveGoal}）可以救援：
 *       普通兵种 7 秒、医疗兵 3 秒；完成后单位恢复 10 血继续战斗。</li>
 *   <li>★ 玩家倒地的布娃娃位于 Sable 子世界的 plot 坐标系，和玩家实体坐标不是一回事：
 *       所有距离 / 命中 / 拖动都必须走 {@link #worldPos(LivingEntity)}。</li>
 * </ul>
 */
public final class DownedManager {

    /** 倒地挣扎时间：20 秒。 */
    public static final int MAX_DBNO_TICKS = 20 * 20;
    /** 倒地血量：5。 */
    public static final float DBNO_HP = 5.0F;
    /** 普通兵种救援所需 tick：7 秒。 */
    public static final int REVIVE_TICKS = 7 * 20;
    /** 医疗兵救援所需 tick：3 秒。 */
    public static final int REVIVE_TICKS_MEDIC = 3 * 20;
    /** 开始救援的最大距离（格）。 */
    private static final double REVIVE_RANGE = 2.6;
    /** 救援中断距离（格）：留一点余量避免贴边抖动。 */
    private static final double REVIVE_BREAK_RANGE = 3.4;
    /** 可以开始拖动的最大距离（格）。 */
    private static final double DRAG_RANGE_START = 3.0;
    /** 拖动中断距离（格）。 */
    private static final double DRAG_BREAK_RANGE = 4.5;
    /** 拖动布娃娃的最大速度（米/秒）：比玩家步行慢，但足以被拉着走。 */
    private static final double DRAG_SPEED = 2.3;
    /** 救起后恢复的生命值（最大生命的 50%）。 */
    private static final float REVIVE_HEALTH = 10.0F;
    /** 玩家客户端按住状态的心跳超时（tick）。 */
    private static final int HEARTBEAT_TIMEOUT = 14;
    /** 状态快照广播间隔（tick）。 */
    private static final int SYNC_INTERVAL = 5;
    /** 倒地者按住空格挣扎时的额外扣时间速度（总速度 = 1 + 2 = 3 倍）。 */
    private static final int STRUGGLE_EXTRA_DRAIN = 2;
    /** 挣扎输入心跳有效期（tick）：客户端每 5 tick 重发一次。 */
    private static final int STRUGGLE_HEARTBEAT = 10;
    /** 呼救持续 / 冷却时间（tick）：5 秒。 */
    public static final int HELP_CALL_TICKS = 5 * 20;
    /** Sable 布娃娃异步启动失败后的重试间隔与最大尝试次数。 */
    private static final int RETRY_LAUNCH_INTERVAL = 10;
    private static final int MAX_LAUNCH_ATTEMPTS = 8;
    /** 死亡镜头（尸体 → 抛物线弧 → 出生点）总时长（tick）。 */
    public static final int DEATH_CAM_TICKS = 100;

    private static final DownedManager INSTANCE = new DownedManager();

    public static DownedManager get() {
        return INSTANCE;
    }

    /** 一次倒地单位的记录（玩家或 AI）。 */
    public static final class Entry {
        final LivingEntity entity;
        /** 仅当倒地者是玩家时非空。 */
        @Nullable
        final ServerPlayer player;
        float hp = DBNO_HP;
        int ticksLeft = MAX_DBNO_TICKS;
        @Nullable
        Entity reviver;
        long reviverHeartbeat;
        int reviveTicks;
        int reviveNeed = REVIVE_TICKS;
        @Nullable
        Entity dragger;
        long draggerHeartbeat;
        @Nullable
        DamageSource lastDamage;
        /** 按住空格加速时间流逝：有效截止 tick（仅玩家）。 */
        long struggleUntil;
        /** 呼救生效截止 tick（名签闪烁 + AI 提高救治优先级）。 */
        long helpCallUntil;
        /** 下一次允许呼救的 tick（5 秒间隔）。 */
        long nextHelpCall;
        int launchAttempts;
        int launchCooldown = RETRY_LAUNCH_INTERVAL;
        /** 进入倒地时按受击方向算出的冲量（线性目标速度 + 角速度）。 */
        Vec3 impulseLinear = Vec3.ZERO;
        Vec3 impulseAngular = Vec3.ZERO;
        boolean impulseApplied;

        Entry(LivingEntity entity) {
            this.entity = entity;
            this.player = entity instanceof ServerPlayer sp ? sp : null;
        }
    }

    private final Map<UUID, Entry> downed = new LinkedHashMap<>();
    /** 已进入「彻底死亡」流程的单位：其死亡事件不能再被拦截回倒地（否则永远死不掉）。 */
    private final Set<UUID> bypass = new HashSet<>();
    /** 每个单位最近一次受到的单次伤害数值（进入倒地时按力度计算布娃娃冲量）。 */
    private final Map<UUID, Float> lastDamageAmount = new HashMap<>();
    private boolean forceSync = true;
    private int syncTimer;

    private DownedManager() {
    }

    // ------------------------------------------------------------------ 查询

    public boolean isDowned(@Nullable Entity entity) {
        return entity != null && downed.containsKey(entity.getUUID());
    }

    public boolean isDowned(UUID id) {
        return downed.containsKey(id);
    }

    public boolean anyDowned() {
        return !downed.isEmpty();
    }

    /** 是否正处在「彻底死亡」流程里（只有这种单位的死亡事件才允许放行到真正的死亡结算）。 */
    public boolean isFinalDeath(UUID id) {
        return bypass.contains(id);
    }

    /** 记录一次即将结算的伤害数值（会先于死亡/伤害事件到达，用于进入倒地时计算冲量力度）。 */
    public void noteIncomingDamage(LivingEntity victim, float amount) {
        if (victim != null && amount > 0.0F) {
            lastDamageAmount.put(victim.getUUID(), amount);
        }
    }

    /** 该单位当前的世界坐标（玩家取布娃娃躯干的世界坐标，AI 取实体坐标）。 */
    public Vec3 worldPos(LivingEntity entity) {
        Entry entry = downed.get(entity.getUUID());
        if (entry != null) {
            return worldPos(entry);
        }
        if (entity instanceof ServerPlayer sp && sp.level() instanceof ServerLevel sl) {
            Vec3 rag = SableDownedRagdoll.bodyPosition(sl, sp.getUUID());
            if (rag != null) {
                return rag;
            }
        }
        return entity.position();
    }

    public Vec3 worldPos(Entry entry) {
        ServerPlayer player = entry.player;
        if (player != null && player.level() instanceof ServerLevel sl) {
            Vec3 rag = SableDownedRagdoll.bodyPosition(sl, player.getUUID());
            if (rag != null) {
                return rag;
            }
        }
        return entry.entity.position();
    }

    /** 倒地单位的命中盒（世界坐标）。玩家布娃娃实体被 Sable 藏到 plot 坐标里，必须用世界坐标另算一个盒。 */
    public AABB hitBox(LivingEntity entity) {
        Entry entry = downed.get(entity.getUUID());
        if (entry == null) {
            return entity.getBoundingBox();
        }
        if (entry.player == null) {
            return entry.entity.getBoundingBox();
        }
        Vec3 p = worldPos(entry);
        // 布娃娃是躺着的：躯干附近给一个宽一点的包围盒
        return new AABB(p.x - 0.75, p.y - 0.85, p.z - 0.75, p.x + 0.75, p.y + 0.85, p.z + 0.75);
    }

    // ------------------------------------------------------------------ 事件入口

    /**
     * {@code LivingDeathEvent} 调用：对局中的玩家 / AI 首次生命归零时改为进入倒地。
     *
     * @return true 表示已进入倒地，调用方必须取消死亡事件
     */
    public boolean tryEnterDowned(LivingEntity entity, DamageSource source) {
        MatchManager manager = MatchManager.get();
        if (!manager.isRunning()) {
            return false;
        }
        ServerLevel level = manager.level();
        if (level == null || entity.level() != level) {
            return false;
        }
        if (entity instanceof ServerPlayer sp && sp.isSpectator()) {
            return false;
        }
        if (!(entity instanceof ServerPlayer) && !(entity instanceof RecruitEntity)) {
            return false;
        }
        UUID id = entity.getUUID();
        if (bypass.contains(id)) {
            return false;
        }
        if (downed.containsKey(id)) {
            // 理论上不会发生（倒地期间伤害走 handleIncomingDamage），保守起见仍拦下来
            entity.setHealth(1.0F);
            return true;
        }
        float amount = lastDamageAmount.getOrDefault(id, 12.0F);
        lastDamageAmount.remove(id);
        Impulse impulse = impulseFor(source, entity, amount);
        Entry entry = new Entry(entity);
        entry.lastDamage = source;
        entry.impulseLinear = impulse.linear();
        entry.impulseAngular = impulse.angular();
        downed.put(id, entry);
        // 保持存活但固定 1 血：倒地血量走独立的 hp 字段（HUD 由 DownedHud 画倒地血）
        entity.setHealth(1.0F);
        entity.clearFire();
        entity.setAirSupply(entity.getMaxAirSupply());
        entity.fallDistance = 0.0F;
        if (entity instanceof ServerPlayer player) {
            // 进入 Sable 布娃娃（异步；失败时 tick 里会重试）
            if (SableDownedRagdoll.available()) {
                entry.launchAttempts = 1;
                entry.launchCooldown = RETRY_LAUNCH_INTERVAL;
                SableDownedRagdoll.launch(player, impulse.linear());
            } else {
                entry.launchAttempts = MAX_LAUNCH_ATTEMPTS;
            }
        } else if (entity instanceof RecruitEntity bot) {
            bot.enterDowned();
        }
        forceSync = true;
        ClassFrontMod.LOGGER.info("[downed] {} 倒地（{} 血，{} tick，冲量 {}）",
                entity.getName().getString(), DBNO_HP, MAX_DBNO_TICKS, impulse.linear());
        return true;
    }

    /**
     * {@code LivingIncomingDamageEvent} 调用（在友军火力判定之后）：倒地的单位不再吃原版伤害，
     * 而是直接扣倒地血量。玩家与 AI 通用。
     *
     * @return true 表示已处理（调用方不要再走后续原版伤害/记账）
     */
    public boolean handleIncomingDamage(LivingEntity victim, LivingIncomingDamageEvent event) {
        Entry entry = downed.get(victim.getUUID());
        if (entry == null) {
            return false;
        }
        event.setCanceled(true);
        // 倒地期间免疫摔落 / 窒息 / 溺水这类环境持续伤害：否则被击倒时被冲量抛起落地就会被摔死，
        // 或卡在墙里瞬间掉光倒地血量。
        if (event.getSource().is(DamageTypeTags.IS_FALL)
                || event.getSource().is(DamageTypeTags.IS_DROWNING)
                || event.getSource().is(DamageTypeTags.IS_FREEZING)) {
            return true;
        }
        float amount = event.getAmount();
        if (amount <= 0.0F) {
            return true;
        }
        entry.lastDamage = event.getSource();
        entry.hp -= amount;
        forceSync = true;
        if (entry.hp <= 0.0F) {
            finishDeath(entry, event.getSource());
        }
        return true;
    }

    /** 直接对倒地单位造成伤害（子弹 / 爆炸命中布娃娃时由弹道、手雷调用）。 */
    public boolean damage(LivingEntity victim, float amount, DamageSource source) {
        Entry entry = downed.get(victim.getUUID());
        if (entry == null || amount <= 0.0F || !victim.isAlive()) {
            return false;
        }
        entry.lastDamage = source;
        entry.hp -= amount;
        forceSync = true;
        if (entry.hp <= 0.0F) {
            finishDeath(entry, source);
        }
        return true;
    }

    /** 网络包入口：玩家按住/松开 救援 或 拖动。 */
    public void handlePlayerAction(ServerPlayer player, int action, boolean active, UUID targetId) {
        MatchManager manager = MatchManager.get();
        ServerLevel level = manager.level();
        if (level == null || !manager.isRunning() || player.level() != level) {
            return;
        }
        long now = level.getGameTime();
        if (action == ServerboundDownedActionPacket.ACTION_STRUGGLE) {
            Entry self = downed.get(player.getUUID());
            if (self != null) {
                self.struggleUntil = active ? now + STRUGGLE_HEARTBEAT : 0L;
            }
            return;
        }
        if (action == ServerboundDownedActionPacket.ACTION_CALL) {
            if (!active) {
                return;
            }
            Entry self = downed.get(player.getUUID());
            if (self == null || now < self.nextHelpCall) {
                return;
            }
            self.nextHelpCall = now + HELP_CALL_TICKS;
            self.helpCallUntil = now + HELP_CALL_TICKS;
            forceSync = true;
            playHelpVoice(player, level);
            return;
        }
        Entry targetEntry = downed.get(targetId);
        if (targetEntry == null) {
            return;
        }
        LivingEntity target = targetEntry.entity;
        if (action == ServerboundDownedActionPacket.ACTION_REVIVE) {
            if (!active) {
                if (targetEntry.reviver == player) {
                    clearReviver(targetEntry);
                }
                return;
            }
            if (player == target || isDowned(player)) {
                return;
            }
            if (!allyOf(player, target) || player.position().distanceTo(worldPos(targetEntry)) > REVIVE_RANGE) {
                return;
            }
            if (targetEntry.reviver != player) {
                targetEntry.reviver = player;
                targetEntry.reviveTicks = 0;
                targetEntry.reviveNeed = isMedic(player) ? REVIVE_TICKS_MEDIC : REVIVE_TICKS;
                if (targetEntry.dragger != null) {
                    clearDragger(targetEntry);
                }
            }
            targetEntry.reviverHeartbeat = now;
            forceSync = true;
        } else if (action == ServerboundDownedActionPacket.ACTION_DRAG) {
            if (!active) {
                if (targetEntry.dragger == player) {
                    clearDragger(targetEntry);
                }
                return;
            }
            if (player == target || isDowned(player)) {
                return;
            }
            if (!allyOf(player, target) || player.position().distanceTo(worldPos(targetEntry)) > DRAG_RANGE_START) {
                return;
            }
            if (targetEntry.dragger != player) {
                targetEntry.dragger = player;
                if (targetEntry.reviver != null) {
                    clearReviver(targetEntry);
                }
            }
            targetEntry.draggerHeartbeat = now;
            forceSync = true;
        }
    }

    // ------------------------------------------------------------------ AI 入口

    /** AI 士兵每 tick 调用：标记自己正在救援该倒地单位。停止调用后心跳超时自动中断。 */
    public void aiReviveTick(RecruitEntity bot, LivingEntity target) {
        Entry entry = downed.get(target.getUUID());
        if (entry == null || bot.level() != target.level()) {
            return;
        }
        long now = target.level().getGameTime();
        if (entry.reviver != bot) {
            entry.reviver = bot;
            entry.reviveTicks = 0;
            entry.reviveNeed = bot.botClass().medic() ? REVIVE_TICKS_MEDIC : REVIVE_TICKS;
            if (entry.dragger != null) {
                clearDragger(entry);
            }
        }
        entry.reviverHeartbeat = now;
    }

    /** AI 士兵每 tick 调用：标记自己正在拖动该倒地玩家。 */
    public void aiDragTick(RecruitEntity bot, LivingEntity target) {
        Entry entry = downed.get(target.getUUID());
        if (entry == null || bot.level() != target.level()) {
            return;
        }
        if (entry.dragger != bot) {
            entry.dragger = bot;
            if (entry.reviver != null) {
                clearReviver(entry);
            }
        }
        entry.draggerHeartbeat = target.level().getGameTime();
    }

    /** AI Goal 停止时调用：立即清掉它作为救援/拖动者的身份。 */
    public void aiStop(RecruitEntity bot) {
        for (Entry entry : downed.values()) {
            if (entry.reviver == bot) {
                clearReviver(entry);
            }
            if (entry.dragger == bot) {
                clearDragger(entry);
            }
        }
    }

    // ------------------------------------------------------------------ 主循环

    /** 服务端 tick（在 MatchManager.tick 之后调用）。 */
    public void tick() {
        ServerLevel level = MatchManager.get().level();
        if (level == null) {
            downed.clear();
            bypass.clear();
            lastDamageAmount.clear();
            return;
        }
        if (!MatchManager.get().isRunning()) {
            if (!downed.isEmpty()) {
                resetAll();
            } else {
                bypass.clear();
                lastDamageAmount.clear();
            }
            return;
        }
        long now = level.getGameTime();
        boolean changed = false;
        Iterator<Map.Entry<UUID, Entry>> it = downed.entrySet().iterator();
        while (it.hasNext()) {
            Entry entry = it.next().getValue();
            LivingEntity entity = entry.entity;
            ServerPlayer player = entry.player;
            boolean invalid = entity.level() != level || !entity.isAlive()
                    || (player != null && (player.isSpectator() || player.isDeadOrDying()));
            if (invalid) {
                // 单位离线 / 被强制死亡 / 换维度：静默移除（不再走彻底死亡流程）
                if (entity instanceof RecruitEntity bot) {
                    bot.exitDownedQuiet();
                }
                it.remove();
                changed = true;
                continue;
            }
            // ---- Sable 布娃娃：异步启动重试 + 冲量补发 + 禁止下车兜底 ----
            if (player != null) {
                if (SableDownedRagdoll.available() && entry.launchAttempts < MAX_LAUNCH_ATTEMPTS) {
                    if (SableDownedRagdoll.isRagdolled(player)) {
                        entry.launchAttempts = MAX_LAUNCH_ATTEMPTS;
                        SableDownedRagdoll.lockDismount(player);
                    } else if (--entry.launchCooldown <= 0) {
                        entry.launchCooldown = RETRY_LAUNCH_INTERVAL;
                        entry.launchAttempts++;
                        SableDownedRagdoll.launch(player, entry.impulseLinear);
                    }
                } else if (SableDownedRagdoll.available() && now % 20 == 0) {
                    SableDownedRagdoll.lockDismount(player);
                    SableDownedRagdoll.disableGrab(level, player.getUUID());
                }
                if (SableDownedRagdoll.available() && !entry.impulseApplied
                        && SableDownedRagdoll.isRagdolled(player)) {
                    entry.impulseApplied = true;
                    // 线性速度已由 launch 施加（Sable 按 0.4 系数施加给根部件），这里只补角速度
                    // 让人向一侧自然倾倒；若再传 linearTarget 会把同一份推力叠两遍，布娃娃瞬间被掀翻。
                    SableDownedRagdoll.kick(level, player.getUUID(), null, entry.impulseAngular);
                }
            }
            // ---- AI 倒地：自动周期性求救（名签呼吸灯 + 附近队友优先赶来救治 + 求救语音）----
            if (player == null && entity instanceof RecruitEntity bot && now >= entry.nextHelpCall) {
                entry.nextHelpCall = now + HELP_CALL_TICKS;
                entry.helpCallUntil = now + HELP_CALL_TICKS;
                changed = true;
                try {
                    bot.callForHelpVoice();
                } catch (Throwable ignored) {
                }
            }

            // ---- 挣扎倒计时（玩家按住空格时加速流逝）----
            boolean struggling = player != null && now < entry.struggleUntil;
            entry.ticksLeft -= (1 + (struggling ? STRUGGLE_EXTRA_DRAIN : 0));
            if (entry.ticksLeft <= 0) {
                it.remove();
                changed = true;
                finishDeath(entry, entry.lastDamage);
                continue;
            }

            // ---- 救援者校验 + 进度 ----
            if (entry.reviver != null) {
                Entity rev = entry.reviver;
                boolean ok = !rev.isRemoved() && rev.isAlive() && rev.level() == level
                        && !(rev instanceof ServerPlayer sp && downed.containsKey(sp.getUUID()))
                        && now - entry.reviverHeartbeat <= HEARTBEAT_TIMEOUT
                        && rev.position().distanceTo(worldPos(entry)) <= REVIVE_BREAK_RANGE;
                if (!ok) {
                    clearReviver(entry);
                } else {
                    entry.reviveTicks++;
                    if (entry.reviveTicks >= entry.reviveNeed) {
                        it.remove();
                        changed = true;
                        finishRevive(entry);
                        continue;
                    }
                    if (entry.reviveTicks % 5 == 0) {
                        forceSync = true;
                    }
                }
            }

            // ---- 拖动者校验 + 物理拖动（仅玩家布娃娃）----
            if (entry.dragger != null) {
                Entity dr = entry.dragger;
                boolean ok = !dr.isRemoved() && dr.isAlive() && dr.level() == level
                        && !(dr instanceof ServerPlayer sp && downed.containsKey(sp.getUUID()))
                        && now - entry.draggerHeartbeat <= HEARTBEAT_TIMEOUT
                        && dr.position().distanceTo(worldPos(entry)) <= DRAG_BREAK_RANGE;
                if (!ok) {
                    clearDragger(entry);
                } else if (player != null && SableDownedRagdoll.available()) {
                    SableDownedRagdoll.dragToward(level, player.getUUID(), dragPointFor(dr), DRAG_SPEED);
                }
            }
        }
        if (changed) {
            forceSync = true;
        }
        if (forceSync || --syncTimer <= 0) {
            syncTimer = SYNC_INTERVAL;
            forceSync = false;
            broadcast(level);
        }
    }

    /** 拖动时布娃娃目标点：拖动者身后 1.3 格（水平）。 */
    private static Vec3 dragPointFor(Entity dragger) {
        Vec3 look = dragger.getLookAngle();
        double hx = look.x;
        double hz = look.z;
        double len = Math.sqrt(hx * hx + hz * hz);
        if (len < 1.0E-4) {
            return dragger.position();
        }
        hx /= len;
        hz /= len;
        return dragger.position().subtract(hx * 1.3, 0.0, hz * 1.3);
    }

    // ------------------------------------------------------------------ 状态迁移

    private void finishRevive(Entry entry) {
        LivingEntity entity = entry.entity;
        ServerPlayer reviver = entry.reviver instanceof ServerPlayer sp ? sp : null;
        float max = entity.getMaxHealth();
        if (entity instanceof RecruitEntity bot) {
            bot.exitDowned();
        } else if (entry.player != null) {
            // 先解除布娃娃（若 Sable 未装 / 尚未启动则无事发生）
            SableDownedRagdoll.release(entry.player);
        }
        entity.setHealth(Math.min(max, Math.max(REVIVE_HEALTH, 1.0F)));
        forceSync = true;
        ClassFrontMod.LOGGER.info("[downed] {} 被 {} 救起", entity.getName().getString(),
                reviver != null ? reviver.getName().getString() : "AI/玩家");
    }

    /** 彻底死亡：玩家留下布娃娃尸体（若已有 Sable 布娃娃则转成无人尸体）并走原版死亡流程；AI 直接死亡生成尸体。 */
    private void finishDeath(Entry entry, @Nullable DamageSource source) {
        LivingEntity entity = entry.entity;
        UUID id = entity.getUUID();
        downed.remove(id);
        bypass.add(id);
        forceSync = true;
        DamageSource src = source != null ? source : entity.damageSources().genericKill();
        if (entity instanceof ServerPlayer player) {
            ServerLevel level = player.level() instanceof ServerLevel sl ? sl : null;
            Vec3 corpse = worldPos(entry);
            boolean leftCorpse = SableDownedRagdoll.detach(player);
            if (leftCorpse) {
                SableCorpseSpawner.skipNext(id);
            }
            if (level != null) {
                sendDeathCam(player, level, corpse, src);
            }
            ClassFrontMod.LOGGER.info("[downed] {} 彻底死亡（{}）", player.getName().getString(),
                    leftCorpse ? "布娃娃留作尸体" : "无布娃娃");
            try {
                player.setHealth(0.0F);
                player.die(src);
            } catch (Throwable t) {
                ClassFrontMod.LOGGER.warn("[downed] 处理彻底死亡失败（{}）：{}", player.getName().getString(), t.toString());
            }
        } else if (entity instanceof RecruitEntity bot) {
            ClassFrontMod.LOGGER.info("[downed] AI {} 彻底死亡", bot.getName().getString());
            try {
                bot.exitDowned();
                bot.setHealth(0.0F);
                bot.die(src);
            } catch (Throwable t) {
                ClassFrontMod.LOGGER.warn("[downed] 处理 AI 彻底死亡失败（{}）：{}", bot.getName().getString(), t.toString());
            }
        }
    }

    /** 彻底死亡时给该玩家发死亡镜头包：尸体位置 + 出生点（服务端已锁定本次重生点，重生时复用）+ 淘汰者卡片数据。 */
    private static void sendDeathCam(ServerPlayer player, ServerLevel level, Vec3 corpse, @Nullable DamageSource source) {
        try {
            DominationGameMode mode = MatchManager.get().mode();
            DominationGameMode.RespawnPoint spawn = mode.peekRespawn(player, corpse);
            if (spawn == null) {
                return;
            }
            String cardName = player.getName().getString();
            String cardUuid = player.getUUID().toString();
            int kills = 0;
            int deaths = 1;
            try {
                var players = mode.players();
                LivingEntity killer = resolveEliminator(player, source);
                if (killer instanceof ServerPlayer sp) {
                    // 淘汰者是真玩家：展示他的本场数据
                    cardName = sp.getName().getString();
                    cardUuid = sp.getUUID().toString();
                    kills = Math.max(0, players.getPlayerStat(sp.getUUID(), MatchStats.KILLS));
                    deaths = Math.max(0, players.getPlayerStat(sp.getUUID(), MatchStats.DEATHS));
                    // 本次击杀会在后续的死亡结算里计入（DominationGameMode#onKill 只给敌方击杀 +1），
                    // 而本方法在 player.die() 之前调用，这里提前补上
                    MatchTeam killerTeam = players.getTeam(sp.getUUID());
                    MatchTeam victimTeam = players.getTeam(player.getUUID());
                    if (killerTeam != null && victimTeam != null && !killerTeam.equals(victimTeam)) {
                        kills++;
                    }
                } else if (killer != null) {
                    // AI 士兵没有个人面板统计，只显示名字与 0/0
                    cardName = killer.getName().getString();
                    cardUuid = killer.getUUID().toString();
                } else {
                    // 无淘汰者（环境伤害 / 自伤）：退回阵亡玩家自己的数据
                    kills = Math.max(0, players.getPlayerStat(player.getUUID(), MatchStats.KILLS));
                    // 本方法在 player.die() 之前调用（死亡统计要到 LivingDeathEvent 才 +1），这里先把本次阵亡算进去
                    deaths = Math.max(1, players.getPlayerStat(player.getUUID(), MatchStats.DEATHS) + 1);
                }
            } catch (Throwable ignored) {
            }
            MatchNetwork.sendTo(player, new ClientboundDeathCamPacket(
                    corpse.x, corpse.y, corpse.z,
                    spawn.pos().x, spawn.pos().y, spawn.pos().z,
                    spawn.yaw(), DEATH_CAM_TICKS,
                    cardName, cardUuid, kills, deaths));
        } catch (Throwable t) {
            ClassFrontMod.LOGGER.warn("[downed] 发送死亡镜头包失败：{}", t.toString());
        }
    }

    /** 从致死伤害来源里找出淘汰者（直接实体 / 投掷物主人），没有或就是自己则返回 null。 */
    @Nullable
    private static LivingEntity resolveEliminator(LivingEntity victim, @Nullable DamageSource source) {
        if (source == null) {
            return null;
        }
        Entity e = source.getEntity();
        if (!(e instanceof LivingEntity)) {
            Entity direct = source.getDirectEntity();
            if (direct instanceof LivingEntity) {
                e = direct;
            } else if (direct instanceof net.minecraft.world.entity.projectile.Projectile proj
                    && proj.getOwner() instanceof LivingEntity owner) {
                e = owner;
            }
        }
        if (e instanceof LivingEntity le && le != victim) {
            return le;
        }
        return null;
    }

    private void clearReviver(Entry entry) {
        entry.reviver = null;
        entry.reviveTicks = 0;
        entry.reviveNeed = REVIVE_TICKS;
        forceSync = true;
    }

    private void clearDragger(Entry entry) {
        entry.dragger = null;
        forceSync = true;
    }

    // ------------------------------------------------------------------ 清理

    /** 玩家重生 / 离开 / 进局时调用：清掉他的倒地状态与「彻底死亡」豁免标记。 */
    public void resetPlayer(ServerPlayer player) {
        UUID id = player.getUUID();
        bypass.remove(id);
        lastDamageAmount.remove(id);
        Entry entry = downed.remove(id);
        if (entry != null) {
            SableDownedRagdoll.release(player);
            forceSync = true;
        }
    }

    /** 对局结束 / 换存档：让还倒着的单位站起来并清空全部状态。 */
    public void resetAll() {
        for (Entry entry : downed.values()) {
            try {
                if (entry.player != null) {
                    SableDownedRagdoll.release(entry.player);
                    entry.player.setHealth(Math.max(entry.player.getHealth(), 5.0F));
                } else if (entry.entity instanceof RecruitEntity bot) {
                    bot.exitDowned();
                    bot.setHealth(Math.max(bot.getHealth(), 5.0F));
                }
            } catch (Throwable ignored) {
            }
        }
        downed.clear();
        bypass.clear();
        lastDamageAmount.clear();
        forceSync = true;
    }

    // ------------------------------------------------------------------ 同步

    private void broadcast(ServerLevel level) {
        List<ClientboundDownedStatePacket.Entry> list = new ArrayList<>(downed.size());
        for (Entry entry : downed.values()) {
            LivingEntity entity = entry.entity;
            String reviverName = entry.reviver == null ? "" : entry.reviver.getName().getString();
            String draggerName = entry.dragger == null ? "" : entry.dragger.getName().getString();
            float progress = entry.reviver == null || entry.reviveNeed <= 0 ? 0.0F
                    : Math.min(1.0F, entry.reviveTicks / (float) entry.reviveNeed);
            list.add(new ClientboundDownedStatePacket.Entry(
                    entity.getUUID(), entry.hp, Math.max(0, entry.ticksLeft), MAX_DBNO_TICKS,
                    reviverName, progress, draggerName, level.getGameTime() < entry.helpCallUntil));
        }
        ClientboundDownedStatePacket packet = new ClientboundDownedStatePacket(list);
        for (ServerPlayer other : level.players()) {
            MatchNetwork.sendTo(other, packet);
        }
    }

    // ------------------------------------------------------------------ 外部查询 / AI 处决

    /** 某倒地单位当前是否正在呼救（呼救后 5 秒内）。 */
    public boolean isCallingForHelp(LivingEntity entity) {
        Entry entry = downed.get(entity.getUUID());
        if (entry == null || !(entity.level() instanceof ServerLevel sl)) {
            return false;
        }
        return sl.getGameTime() < entry.helpCallUntil;
    }

    public boolean isCallingForHelp(LivingEntity entity, long now) {
        Entry entry = downed.get(entity.getUUID());
        return entry != null && now < entry.helpCallUntil;
    }

    /** 爆炸范围查询：倒地玩家（布娃娃在子世界坐标里，主世界 AABB 查不到）按布娃娃世界坐标算距离。 */
    public List<LivingEntity> downedPlayersInRadius(ServerLevel level, Vec3 center, double radius) {
        List<LivingEntity> out = new ArrayList<>();
        if (downed.isEmpty()) {
            return out;
        }
        double r2 = radius * radius;
        for (Entry e : downed.values()) {
            if (e.player == null || e.entity.level() != level) {
                continue;
            }
            if (worldPos(e).distanceToSqr(center) <= r2) {
                out.add(e.entity);
            }
        }
        return out;
    }

    /**
     * 子弹射线查询补充：倒地的<b>玩家</b>实体被 Sable 移进了子世界 plot 坐标，主世界
     * {@code level.getEntities(..., searchBox)} 根本查不到他们。这里按 {@link #hitBox} 的
     * 世界坐标盒补出一份候选（AI 倒地者仍按其真实实体坐标查询，会与这里重复，调用方需去重）。
     */
    public List<LivingEntity> downedInBox(ServerLevel level, AABB box) {
        List<LivingEntity> out = new ArrayList<>();
        if (downed.isEmpty()) {
            return out;
        }
        for (Entry e : downed.values()) {
            if (e.entity.level() != level || !e.entity.isAlive()) {
                continue;
            }
            if (hitBox(e.entity).intersects(box)) {
                out.add(e.entity);
            }
        }
        return out;
    }

    /** 爆炸 / 冲击波把倒地的布娃娃崩走（方向背离爆心，力度越大越快越飞）。 */    public void knock(LivingEntity victim, Vec3 from, double force) {
        Entry e = downed.get(victim.getUUID());
        if (e == null || force <= 0.0D) {
            return;
        }
        Vec3 p = worldPos(e);
        double dx = p.x - from.x;
        double dy = p.y - from.y;
        double dz = p.z - from.z;
        double hlen = Math.sqrt(dx * dx + dz * dz);
        double nx = hlen > 1.0E-3 ? dx / hlen : 0.0D;
        double nz = hlen > 1.0E-3 ? dz / hlen : 1.0D;
        double speed = Math.min(8.5D, force * 0.55D);
        double up = Math.min(4.0D, 0.3D + force * 0.22D + Math.max(0.0D, dy) * 0.12D);
        Vec3 linear = new Vec3(nx * speed, up, nz * speed);
        double spin = Math.min(4.5D, 0.8D + force * 0.22D);
        double sign = victim.getRandom().nextBoolean() ? 1.0D : -1.0D;
        Vec3 angular = new Vec3(nz * spin * sign, (victim.getRandom().nextDouble() - 0.5D) * spin, -nx * spin * sign);
        if (e.player != null && victim.level() instanceof ServerLevel sl) {
            SableDownedRagdoll.kick(sl, victim.getUUID(), linear, angular);
        } else if (victim instanceof RecruitEntity bot) {
            bot.setDeltaMovement(nx * speed * 0.12D, Math.min(0.6D, up * 0.12D), nz * speed * 0.12D);
            bot.hurtMarked = true;
        }
    }

    /** 指定位置附近是否有同队倒地者在呼救（供 AI 提升救治优先级）。 */
    public boolean hasHelpCallNear(RecruitEntity bot, double radius) {
        if (!(bot.level() instanceof ServerLevel sl) || downed.isEmpty()) {
            return false;
        }
        long now = sl.getGameTime();
        double r2 = radius * radius;
        for (Entry e : downed.values()) {
            if (now < e.helpCallUntil && bot.isAlly(e.entity) && bot.position().distanceToSqr(worldPos(e)) <= r2) {
                return true;
            }
        }
        return false;
    }

    /**
     * AI 处决倒地敌人：立刻走彻底死亡流程（留下布娃娃尸体、触发原版死亡）。
     *
     * @return true 表示处决成功
     */
    public boolean execute(RecruitEntity executor, LivingEntity victim) {
        if (executor.level() != victim.level()) {
            return false;
        }
        Entry entry = downed.get(victim.getUUID());
        if (entry == null || entry.entity == executor) {
            return false;
        }
        if (victim instanceof ServerPlayer sp ? sameTeam(executor, sp)
                : victim instanceof RecruitEntity b && executor.isAlly(b)) {
            return false;
        }
        if (victim instanceof RecruitEntity b && executor.isAlly(b)) {
            return false;
        }
        ClassFrontMod.LOGGER.info("[downed] {} 处决了倒地的 {}", executor.getName().getString(), victim.getName().getString());
        finishDeath(entry, victim.damageSources().mobAttack(executor));
        return true;
    }

    /** 倒地者呼救：向 64 格内玩家广播本阵营语音包里的求救语音。 */
    private static void playHelpVoice(ServerPlayer player, ServerLevel level) {
        ResourceLocation soundId = BotVoiceSounds.SHARED_HURT.getId();
        try {
            MatchTeam team = MatchManager.get().mode().players().getTeam(player.getUUID());
            if (team != null) {
                VoicePack pack = BotVoiceLoader.voicePackForTeam(team.getName());
                if (pack != null && pack.hurtSound() != null) {
                    soundId = pack.hurtSound();
                }
            }
        } catch (Throwable ignored) {
        }
        EntitySoundPacket packet = new EntitySoundPacket(soundId, SoundSource.HOSTILE,
                player.getId(), 1.0F, 1.2F, 0);
        for (ServerPlayer other : level.players()) {
            if (other.distanceToSqr(player) <= 4096.0D) {
                MatchNetwork.sendTo(other, packet);
            }
        }
    }

    // ------------------------------------------------------------------ 冲量计算

    private record Impulse(Vec3 linear, Vec3 angular) {
    }

    /**
     * 按伤害来源与力度算布娃娃冲量：
     * <ul>
     *   <li>子弹 / 近战：沿射击方向小推一把，同时绕水平轴转 → 身体向一侧倾倒；</li>
     *   <li>爆炸：按伤害力度把人沿背离爆心方向崩走 / 崩飞（力度越大越快、越高），并附加翻滚角速度。</li>
     * </ul>
     */
    private static Impulse impulseFor(@Nullable DamageSource source, LivingEntity victim, float amount) {
        boolean explosion = source != null && source.is(DamageTypeTags.IS_EXPLOSION);
        Vec3 dir = Vec3.ZERO;
        if (source != null) {
            Vec3 origin = source.getSourcePosition();
            if (origin != null) {
                dir = victim.position().subtract(origin);
            }
        }
        double hx = dir.x;
        double hz = dir.z;
        double hlen = Math.sqrt(hx * hx + hz * hz);
        if (hlen < 1.0E-3) {
            // 没有明确方向（近战 / 环境伤害）：沿受害者背后水平方向
            Vec3 back = Vec3.directionFromRotation(0.0F, victim.getYRot());
            hx = back.x;
            hz = back.z;
            hlen = Math.sqrt(hx * hx + hz * hz);
            if (hlen < 1.0E-3) {
                hx = 0.0D;
                hz = 1.0D;
                hlen = 1.0D;
            }
        }
        double nx = hx / hlen;
        double nz = hz / hlen;
        var rnd = victim.getRandom();
        double a = amount;
        if (explosion) {
            // 爆炸：按力度把人沿背离爆心方向崩走 / 崩飞（力度越大越远越高），但整体收敛在
            // 不把布娃娃一瞬间「掀翻 / 弹飞半张图」的量级。
            double speed = Math.min(9.5D, Math.max(2.2D, 1.6D + a * 0.32D));
            double up = Math.min(5.0D, Math.max(0.9D, 0.5D + a * 0.16D));
            Vec3 linear = new Vec3(nx * speed, up, nz * speed);
            // 翻滚轴：垂直于推飞方向
            double spin = Math.min(5.0D, Math.max(1.2D, 1.0D + a * 0.14D));
            double sign = rnd.nextBoolean() ? 1.0D : -1.0D;
            Vec3 angular = new Vec3(nz * spin * sign, (rnd.nextDouble() - 0.5D) * spin * 0.5D, -nx * spin * sign);
            return new Impulse(linear, angular);
        }
        // 子弹 / 其他：轻轻推一把 + 向侧面倾倒（主推力 + 很小的侧向分量）
        double speed = Math.min(2.4D, Math.max(0.6D, 0.45D + a * 0.05D));
        double sideSign = rnd.nextBoolean() ? 1.0D : -1.0D;
        double side = 0.28D + rnd.nextDouble() * 0.22D;
        // 侧面方向 = (nz, 0, -nx)
        Vec3 linear = new Vec3(nx * speed + nz * side * sideSign, 0.05D,
                nz * speed - nx * side * sideSign);
        // 倾倒：绕 (nz, 0, -nx) 轴 + 少量侧滚（角速度收敛，避免瞬间翻面）
        double omega = Math.min(2.2D, Math.max(0.8D, 0.7D + a * 0.035D));
        Vec3 angular = new Vec3(nz * omega * 0.6D, (rnd.nextDouble() - 0.5D) * 0.5D,
                -nx * omega * 0.6D + nz * omega * 0.5D * sideSign);
        return new Impulse(linear, angular);
    }

    // ------------------------------------------------------------------ 工具

    private static boolean sameTeam(ServerPlayer a, ServerPlayer b) {
        if (a == b) {
            return true;
        }
        DominationPlayerManager players = MatchManager.get().mode().players();
        MatchTeam ta = players.getTeam(a.getUUID());
        MatchTeam tb = players.getTeam(b.getUUID());
        return ta != null && ta.equals(tb);
    }

    private static boolean sameTeam(RecruitEntity bot, ServerPlayer b) {
        return bot.isAlly(b);
    }

    /** 玩家与某个倒地目标是否同队（目标可以是玩家或 AI）。 */
    private static boolean allyOf(ServerPlayer player, LivingEntity target) {
        if (target == player) {
            return true;
        }
        if (target instanceof ServerPlayer sp) {
            return sameTeam(player, sp);
        }
        if (target instanceof RecruitEntity bot) {
            return bot.isAlly(player);
        }
        return false;
    }

    private static boolean isMedic(Entity entity) {
        if (entity instanceof ServerPlayer sp) {
            return MatchManager.get().mode().selectedClass(sp) == SoldierClass.MEDIC;
        }
        if (entity instanceof RecruitEntity bot) {
            return bot.botClass().medic();
        }
        return false;
    }
}
