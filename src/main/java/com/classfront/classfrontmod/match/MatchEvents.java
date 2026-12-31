package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.entity.RecruitEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;
import net.neoforged.neoforge.event.entity.living.SpawnClusterSizeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * 服务端胶水层：把对局系统挂到 NeoForge 事件总线上。
 *
 * <p>保持极薄 —— 所有决策都在 {@link MatchManager} 与 {@link DominationGameMode} 里，
 * 这里只回答「什么时候 tick、谁打了谁、谁死了、谁进服了」。</p>
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID, bus = EventBusSubscriber.Bus.GAME)
public final class MatchEvents {

    private MatchEvents() {
    }

    // ---------------------------------------------------------------- 生命周期

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        MatchManager.get().bind(event.getServer().overworld());
        VoiceSettingsManager.get().load(event.getServer());
        TeamSettingsManager.get().load(event.getServer());
        com.classfront.classfrontmod.server.corpse.SableCorpseSpawner.onServerStarted();
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        // 停服时把玩家摆的点位落盘，免得管理员白调一遍。
        // ★ 同时解绑世界并清空内存：本类是 JVM 静态单例，不清的话下一个存档会带着上一个存档的数据开局。
        MatchManager.get().unbind();
        VoiceSettingsManager.get().unload();
        TeamSettingsManager.get().unload();
        ChunkKeeper.clearAll();
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MatchManager.get().tick();
        DownedManager.get().tick();
        ServerLevel overworld = event.getServer().overworld();
        ChunkKeeper.tick(overworld);
        com.classfront.classfrontmod.server.corpse.SableCorpseSpawner.tick(overworld);
    }

    @SubscribeEvent
    public static void onPlayerJoin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            MatchManager.get().onPlayerJoin(player);
            VoiceSettingsManager.get().syncTo(player);
            TeamSettingsManager.get().syncTo(player);
        }
    }

    @SubscribeEvent
    public static void onPlayerLeave(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            MatchManager.get().onPlayerLeave(player);
        }
    }

    /**
     * 重生：补满状态、发装备、送回己方出生点。
     *
     * <p>必须挂在重生事件上而不是靠轮询 —— 否则玩家会先在世界出生点冒出来再被拉走，
     * 看上去就是「没重生在阵营重生点」。</p>
     */
    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.isEndConquered()) {
            return;
        }
        if (event.getEntity() instanceof ServerPlayer player) {
            MatchManager.get().onPlayerRespawn(player);
        }
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        DominationCommand.register(event.getDispatcher());
    }

    // ---------------------------------------------------------------- 世界管制

    /**
     * ① 自然生成的落点检查：直接判 FAIL，连实体都不用创建。
     *
     * <p>这是最省的一道闸 —— 自然生成每秒要在全服跑很多次，越早拦掉越好。</p>
     */
    @SubscribeEvent
    public static void onSpawnPlacementCheck(MobSpawnEvent.SpawnPlacementCheck event) {
        ServerLevel level = MatchManager.get().level();
        if (level == null || !MatchManager.get().isRunning() || event.getLevel() != level) {
            return;
        }
        if (MatchMobControl.isMonster(event.getEntityType())) {
            event.setResult(MobSpawnEvent.SpawnPlacementCheck.Result.FAIL);
        }
    }

    /**
     * ② 自然生成的群规模：置 0，这一轮自然生成直接颗粒无收。
     *
     * <p>与 ① 重叠，但走的是另一条路径（{@code Mob#getMaxSpawnClusterSize}），
     * 有些生物（鱼群、掠夺者小队）只吃这一道。</p>
     */
    @SubscribeEvent
    public static void onSpawnClusterSize(SpawnClusterSizeEvent event) {
        ServerLevel level = MatchManager.get().level();
        if (level == null || !MatchManager.get().isRunning()) {
            return;
        }
        Mob mob = event.getEntity();
        if (mob instanceof RecruitEntity || mob.level() != level) {
            return;
        }
        if (MatchMobControl.isMonster(mob.getType())) {
            event.setSize(0);
        }
    }

    /** ③ 刷怪笼 / 试炼刷怪器 / 袭击等一切「已经造出实体」的生成：直接丢掉。 */
    @SubscribeEvent
    public static void onFinalizeSpawn(FinalizeSpawnEvent event) {
        ServerLevel level = MatchManager.get().level();
        if (level == null || !MatchManager.get().isRunning() || event.getLevel() != level) {
            return;
        }
        Mob mob = event.getEntity();
        if (mob instanceof RecruitEntity) {
            return;
        }
        if (MatchMobControl.isMonster(mob.getType())) {
            event.setSpawnCancelled(true);
        }
    }

    /**
     * ④ 兜底：任何怪物只要想进对局世界就被拦下（含从磁盘随区块读进来的）。
     *
     * <p>前三道已经覆盖了正常途径，这一道是防止有别的 mod 或命令绕过它们。</p>
     */
    @SubscribeEvent
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        ServerLevel level = MatchManager.get().level();
        if (level == null || !MatchManager.get().isRunning() || event.getLevel() != level) {
            return;
        }
        if (!(event.getEntity() instanceof Mob mob) || mob instanceof RecruitEntity) {
            return;
        }
        if (MatchMobControl.isMonster(mob.getType())) {
            event.setCanceled(true);
        }
    }

    /**
     * 禁止怪物仇恨：拦掉一切「锁定新目标」。
     *
     * <p>注意<b>只在目标非空时拦</b> —— {@code setTarget(null)} 是「失去目标」，
     * 把它也拦住的话怪物会永远咬着旧目标不放（{@link MatchMobControl#sweep} 就失效了）。</p>
     *
     * <p>我方士兵不受影响：它们走 {@link com.classfront.classfrontmod.entity.bot.BotAwarenessTarget}，
     * 对局里正是要靠它们打。</p>
     */
    @SubscribeEvent
    public static void onLivingChangeTarget(LivingChangeTargetEvent event) {
        if (event.getNewAboutToBeSetTarget() == null) {
            return;
        }
        if (!(event.getEntity() instanceof Mob mob) || !MatchMobControl.controlled(mob)) {
            return;
        }
        event.setCanceled(true);
    }

    // ---------------------------------------------------------------- 战斗

    /**
     * 友军火力拦截。
     *
     * <p>AI 由 {@link DominationGameMode#canBotBeHurtBy} 判定（只能被敌对阵营伤害）；
     * 真人之间同队免伤。自己打自己（含自己扔的爆炸物）不拦 —— 规格里对自己只放行爆炸/火焰。</p>
     */
    @SubscribeEvent
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        MatchManager manager = MatchManager.get();
        if (!manager.isRunning()) {
            return;
        }
        LivingEntity victim = event.getEntity();
        if (victim instanceof RecruitEntity bot && !manager.mode().canBotBeHurtBy(bot, event.getSource())) {
            event.setCanceled(true);
            return;
        }
        // 记录本次伤害数值：真正致死（进入倒地）时按力度决定布娃娃被崩飞多远
        DownedManager.get().noteIncomingDamage(victim, event.getAmount());
        // 倒地单位（含 AI）：原版伤害不生效，改扣倒地血量
        if (victim instanceof RecruitEntity downedBot && DownedManager.get().handleIncomingDamage(downedBot, event)) {
            return;
        }
        if (victim instanceof Player playerVictim) {
            Entity attacker = event.getSource().getEntity();
            if (attacker instanceof Player playerAttacker && playerAttacker != playerVictim
                    && !manager.mode().canHurt(playerAttacker, playerVictim)) {
                event.setCanceled(true);
                return;
            }
            // 怪物一律打不到玩家：拦仇恨已经挡掉了主动攻击，这里是「贴脸误伤/流矢」的兜底
            if (attacker instanceof Mob mob && MatchMobControl.controlled(mob)) {
                event.setCanceled(true);
            }
            // 倒地玩家：原版伤害不生效，改为扣「倒地血量」（清零则彻底死亡）。
            // 放在友军火力/怪物过滤之后：同队误伤依旧打不到倒地者。
            if (playerVictim instanceof ServerPlayer downedVictim
                    && DownedManager.get().handleIncomingDamage(downedVictim, event)) {
                return;
            }
        }
        // 助攻账本：只有真正生效的伤害才记（友军火力等被取消的不算）
        if (!event.isCanceled()) {
            manager.mode().recordDamage(victim, event.getSource().getEntity(), event.getAmount());
            // 脱战回血计时：挨打即清零，离开战斗一段时间后才慢慢回血
            ServerLevel lvl = manager.level();
            if (lvl != null) {
                manager.mode().noteHurt(victim, lvl);
            }
        }
    }

    /**
     * 对局内禁止捡拾任何掉落物（真人 + 人机都算）。
     *
     * <p>真人走这里把拾取结果设为 FALSE（{@code Pre} 事件用 {@code TriState} 决定能否捡，
     * 不是可取消事件）；人机则关掉了 {@code canPickUpLoot} 且不挂武器拾取 Goal，不会去捡。
     * 掉落物本身在对局内也不会产生（玩家死亡不掉落、Bot 阵亡不掉落）。</p>
     */
    @SubscribeEvent
    public static void onItemPickup(ItemEntityPickupEvent.Pre event) {
        if (event.getPlayer() instanceof ServerPlayer && MatchManager.get().isRunning()) {
            event.setCanPickup(net.neoforged.neoforge.common.util.TriState.FALSE);
        }
    }

    /** 击杀计分与 AI 补员（最高优先级：先决定「进入倒地」还是「真死」，再让尸体/其他监听器处理）。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingDeath(LivingDeathEvent event) {
        if (event.isCanceled()) {
            return;
        }
        MatchManager manager = MatchManager.get();
        if (!manager.isRunning()) {
            return;
        }
        ServerLevel level = manager.level();
        if (level == null || event.getEntity().level() != level) {
            return;
        }
        if (event.getEntity() instanceof ServerPlayer victim) {
            // 生命归零 → 改为「倒地」（Down But Not Out）：取消本次死亡，进入 5 血 / 20 秒的挣扎状态。
            // 只有已经进入「彻底死亡」流程（bypass）的玩家才会真正走下面的死亡结算。
            if (DownedManager.get().tryEnterDowned(victim, event.getSource())) {
                event.setCanceled(true);
                return;
            }
            // 击杀者可以是真人也可以是 AI，统一在 onPlayerKilled 里结算
            manager.mode().onPlayerKilled(victim, event.getSource());
            return;
        }
        if (event.getEntity() instanceof RecruitEntity bot) {
            // AI 也一样：先进入倒地待救（队友可救 / 敌人可处决），彻底死亡才计击杀与补员
            if (DownedManager.get().tryEnterDowned(bot, event.getSource())) {
                event.setCanceled(true);
                return;
            }
            manager.mode().onBotKilled(bot, event.getSource());
        }
    }
}
