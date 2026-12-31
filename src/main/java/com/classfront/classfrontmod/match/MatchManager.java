package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.entity.RecruitEntity;
import com.classfront.classfrontmod.entity.bot.BotSpawner;
import com.classfront.classfrontmod.gun.item.GunItem;
import com.classfront.classfrontmod.item.GrenadeItem;
import com.classfront.classfrontmod.match.loadout.SoldierClass;
import com.classfront.classfrontmod.match.voices.CalloutType;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 对局总控：挂在服务端主循环上，负责队伍分配、推进、状态同步、重生送回出生点。
 *
 * <p><b>单位提醒</b>：本类跑在<b>服务端 tick</b> 上；阶段推进（{@code mode.tick}）内部
 * 按 ST 节流（21 服务端 tick 放行一次），状态同步 {@value #SYNC_INTERVAL} 服务端 tick 一次，
 * 两者别混用。</p>
 *
 * <p>整个服务端只存在一份（{@link #get()}），绑定到主世界。地图数据（占领点/弹药点/出生点）
 * 在绑定与 {@code /classfront dom load} 时从存档读入。</p>
 */
public final class MatchManager {

    /**
     * 状态包发送间隔（<b>服务端 tick</b>，不是 ST）。2 tick = 10 Hz，HUD 用插值补平。
     *
     * <p>网络同步不走阶段节流 —— 阶段推进是 1 ST ≈ 1.05 秒一次，但占领进度条要靠
     * 高频包 + 客户端插值才不会一跳一跳的。</p>
     */
    private static final int SYNC_INTERVAL = 2;

    private static final MatchManager INSTANCE = new MatchManager();

    public static MatchManager get() {
        return INSTANCE;
    }

    @Nullable
    private ServerLevel level;
    private final DominationGameMode mode = new DominationGameMode();

    private int syncTimer;
    private boolean forceSync = true;
    private boolean mapLoaded;
    /**
     * 本存档的配置是否「有价值」—— 读到了文件或被命令改过。
     *
     * <p>只有它为 true 时 {@link #saveMap()} 才落盘。否则关世界时会把空配置
     * （或上一个存档残留的数据）写进当前存档文件。</p>
     */
    private boolean mapDirty;

    /** 对局内临时改写的游戏规则的旧值，结束时还原。 */
    private boolean keepInvPrev;
    private boolean naturalRegenPrev;

    private MatchManager() {
    }

    public DominationGameMode mode() {
        return mode;
    }

    @Nullable
    public ServerLevel level() {
        return level;
    }

    public boolean isRunning() {
        return mode.running();
    }

    // ---------------------------------------------------------------- 绑定与地图

    public void bind(ServerLevel serverLevel) {
        if (this.level == serverLevel) {
            return;
        }
        // 先给旧世界收尾：落盘（有内容才写）+ 若还在跑对局就中止并还原游戏规则。
        if (this.level != null) {
            boolean dead = this.level.getServer() == null || this.level.getServer().isStopped();
            if (!dead) {
                saveMap();
                if (mode.running()) {
                    stopMatch();
                }
            }
            // 旧世界已关闭（单人游戏回主菜单再开新档）时就别碰它的 ServerLevel 了，
            // 数据已在 ServerStoppingEvent 的 unbind() 里落过盘。
        }
        this.level = serverLevel;
        // ★ 换存档必须把内存状态抹干净：静态单例跨世界存活，不清就串数据。
        resetState();
        this.mapLoaded = false;
        loadMap();
    }

    /** 世界关闭时解绑：不持有已关闭的 ServerLevel，也不让下一次 bind 误判成「同一个世界」。 */
    public void unbind() {
        if (this.level != null) {
            saveMap();
            com.classfront.classfrontmod.server.corpse.SableCorpseSpawner.clearAll(this.level);
        }
        resetState();
        this.level = null;
        this.mapLoaded = false;
    }

    /**
     * 清空一切与「某个存档」绑定的内存数据：点位、出生点、玩家分队、统计、阶段机。
     *
     * <p>在 bind 新世界与 unbind 时调用 —— 征服模式的数据是 per-world 的，
     * 而本类只有一个实例，跨存档复用时必须显式归零。</p>
     */
    private void resetState() {
        DownedManager.get().resetAll();
        mode.abort();
        mode.getCapturePoints().clear();
        mode.getAmmoPoints().clear();
        mode.getCinematicPoints().clear();
        mode.setMapName("");
        mode.players().reset();
        mode.players().teams().forEach(team -> {
            team.clearSpawns();
            team.resetStats();
        });
        syncTimer = 0;
        forceSync = true;
        mapDirty = false;
    }

    public void loadMap() {
        if (level == null || mapLoaded) {
            return;
        }
        mapLoaded = true;
        if (DominationMapData.load(level, mode)) {
            // 这个存档本来就有配置 → 之后关世界时照常回写，不会凭空造文件
            mapDirty = true;
        }
        forceSync = true;
    }

    public boolean saveMap() {
        return saveMap(false);
    }

    /**
     * @param force true = 不看 {@link #mapDirty} 直接写（{@code /classfront dom save} 用）。
     */
    public boolean saveMap(boolean force) {
        if (level == null || (!force && !mapDirty)) {
            return false;
        }
        mapDirty = true;
        return DominationMapData.save(level, mode);
    }

    public void markDirty() {
        forceSync = true;
        mapDirty = true;
    }

    /** 只要求下一次同步给客户端（不改数据、也不让存档变成「需要落盘」）。 */
    public void requestSync() {
        forceSync = true;
    }

    // ---------------------------------------------------------------- 对局控制

    public void startMatch() {
        if (level == null) {
            ClassFrontMod.LOGGER.warn("[match] 未绑定世界，无法开始对局");
            return;
        }
        loadMap();
        BotSpawner.clear(level);
        // 对局内游戏规则：死亡不掉落（玩家也不掉）+ 关闭原版自然回血（改用脱战回血）。
        // 记住旧值，结束/停止时还原，不影响对局外的世界。
        GameRules rules = level.getGameRules();
        keepInvPrev = rules.getBoolean(GameRules.RULE_KEEPINVENTORY);
        naturalRegenPrev = rules.getBoolean(GameRules.RULE_NATURAL_REGENERATION);
        rules.getRule(GameRules.RULE_KEEPINVENTORY).set(true, level.getServer());
        rules.getRule(GameRules.RULE_NATURAL_REGENERATION).set(false, level.getServer());
        mode.startMatch(level);
        // 开局先把「进对局前就盯上玩家的怪物」的既有目标抹掉 —— 事件只能拦新的锁定
        MatchMobControl.sweepNow(level);
        forceSync = true;
    }

    public void stopMatch() {
        if (level != null) {
            BotSpawner.clear(level);
            com.classfront.classfrontmod.server.corpse.SableCorpseSpawner.clearAll(level);
        }
        restoreGameRules();
        mode.resetPoints();
        mode.players().reset();
        mode.players().teams().forEach(t -> t.setStat(MatchStats.SCORE, 0));
        mode.restorePlayers(level);
        // 阶段机的「结束」由 mode 内部置空：这里直接把它踢回未开始状态
        mode.abort();
        forceSync = true;
    }

    /** 阶段链自然走完时由 {@link DominationGameMode#tick} 回调。 */
    public void endMatch() {
        if (level != null) {
            BotSpawner.clear(level);
            com.classfront.classfrontmod.server.corpse.SableCorpseSpawner.clearAll(level);
        }
        restoreGameRules();
        mode.resetPoints();
        mode.restorePlayers(level);
        forceSync = true;
        ClassFrontMod.LOGGER.info("[match] 对局结束：TeamA {} : {} TeamB",
                mode.players().teamA().getStat(MatchStats.SCORE),
                mode.players().teamB().getStat(MatchStats.SCORE));
    }

    /** 还原对局期间临时改写的游戏规则（死亡掉落实/自然回血），不影响对局外世界。 */
    private void restoreGameRules() {
        if (level == null) {
            return;
        }
        GameRules rules = level.getGameRules();
        rules.getRule(GameRules.RULE_KEEPINVENTORY).set(keepInvPrev, level.getServer());
        rules.getRule(GameRules.RULE_NATURAL_REGENERATION).set(naturalRegenPrev, level.getServer());
    }

    // ---------------------------------------------------------------- 主循环

    public void tick() {
        if (level == null || level.getServer() == null || level.getServer().isStopped()) {
            return;
        }
        List<ServerPlayer> players = level.players();

        if (mode.running()) {
            for (ServerPlayer player : players) {
                // 对局中途进来的玩家：分队 + 装备 + 送出生点（重生走 PlayerRespawnEvent）
                if (mode.players().getTeam(player.getUUID()) == null) {
                    mode.players().ensureAssigned(player);
                    mode.preparePlayer(player);
                } else if (player.isSpectator()) {
                    // ★ 对局里没有观众席：旁观者会被强制拉回战斗序列（冒险模式 + 出生点）。
                    //   这也是「隐身」的病根 —— 原版在旁观模式下给玩家打上隐身标记，
                    //   而 setGameMode 切回冒险时若玩家已经是冒险模式就不会重算这个标记。
                    mode.preparePlayer(player);
                }
                // ★ 对局里不允许隐身：原版 ServerPlayer#updateInvisibilityStatus 会在
                //   「旁观模式」下给玩家打上隐身标记，而从旁观切回冒险时 setGameMode 只在
                //   目标不是旁观时才走 setCamera + onUpdateAbilities；玩家已经是冒险模式时
                //   这条路根本不执行 → 隐身标记残留，整局都是透明的（玩家反馈「有时会隐身」）。
                //   这里每 tick 兜底清一次（BlockFront 的 pZ.a 也是在准备玩家时显式清）。
                //   ★ 例外：倒地（Sable 布娃娃）期间玩家必须保持隐身 —— Sable 的客户端/服务端
                //   隐藏判定（缩小判定箱、禁止被拾取/攻击）都依赖 "隐身 + 骑着 RagdollSeatEntity"，
                //   强行清掉隐身会让玩家实体恢复成可被自己射线选中的大判定箱，狂按左键就可能
                //   「攻击自己」被服务端踢出（试图攻击无效实体）。
                if (!player.isSpectator() && player.isInvisible()
                        && !player.hasEffect(net.minecraft.world.effect.MobEffects.INVISIBILITY)
                        && !DownedManager.get().isDowned(player)
                        && !com.classfront.classfrontmod.server.corpse.SableDownedRagdoll.isRagdolled(player)) {
                    player.setInvisible(false);
                }
                // 副手槽对玩家禁用：有东西就退背包（拦住物品栏拖拽 / 拾取 / 命令这些客户端拦不住的路径）
                DominationGameMode.lockOffhand(player);
                // 热键栏 7、8（第 8、9 格）是预留位：清空，并把选中槽压回 0..6
                DominationGameMode.lockReservedHotbar(player);
            }
            // 换队冷却按服务端 tick 递减（不是 ST）
            MatchUtil.tickCooldowns(mode, mode.players().knownPlayers(), MatchStats.TEAM_SWITCH_CD);
            // 战吼冷却递减
            MatchUtil.tickCooldowns(mode, mode.players().knownPlayers(), MatchStats.WARCRY_CD);
            // 补给点：5 服务端 tick 一查（BF 的 qe 就是这个节奏，比 ST 快得多）
            for (AmmoPoint point : mode.getAmmoPoints()) {
                point.tick(level);
            }
            mode.tick(level);
            MatchMobControl.tick(level);
        }

        if (forceSync || --syncTimer <= 0) {
            syncTimer = SYNC_INTERVAL;
            forceSync = false;
            for (ServerPlayer player : players) {
                sendState(player);
            }
        }
    }

    /**
     * 玩家重生（点“重生”按钮的那一刻）：补满状态、发一套武器、送回己方出生点。
     *
     * <p>走 {@code PlayerRespawnEvent} 而不是自己轮询「死没死」，否则玩家会先在
     * 世界出生点/床上冒出来，再被拉走 —— 表现为「没重生在阵营重生点」。</p>
     */
    public void onPlayerRespawn(ServerPlayer player) {
        DownedManager.get().resetPlayer(player);
        if (mode.running() && !player.isSpectator()) {
            mode.preparePlayer(player);
            forceSync = true;
        }
    }

    // ---------------------------------------------------------------- 兵种 / 换队（客户端意图 → 服务端裁决）

    /**
     * 收到「选兵种」包（= BF 的 {@code xO}）。
     *
     * <p>三道门：模式实现 {@link ClassSystem} → 兵种被允许 → {@code changeClass} 换装。
     * 限额校验在 {@link DominationGameMode#changeClass} 里（它才知道本队人数）。</p>
     */
    public void handleClassChange(ServerPlayer player, ServerboundClassChangePacket packet) {
        if (level == null || !mode.running()) {
            return;
        }
        SoldierClass cls = SoldierClass.byId(packet.classId());
        if (cls == null) {
            return;
        }
        if (!(mode instanceof ClassSystem)) {
            ClassFrontMod.LOGGER.warn("[match] 模式不支持兵种系统，忽略 {} 的换兵种请求",
                    player.getName().getString());
            return;
        }
        if (!mode.isClassAllowed(cls)) {
            ClassFrontMod.LOGGER.warn("[match] un-allowed class: {}", cls.langName());
            player.sendSystemMessage(Component.translatable("classfrontmod.class.error.unallowed"));
            return;
        }
        mode.changeClass(player, level, cls, packet.level());
    }

    /**
     * 收到「开兵种屏」请求（按 M 键）。
     *
     * <p>只在<b>对局进行中且玩家已分队</b>时才回屏；否则静默忽略 —— 客户端本来也
     * 只在 {@code DominationClientState#active()} 时才发包，这里是服务端侧的兜底。</p>
     */
    public void handleClassRequest(ServerPlayer player) {
        if (!mode.running()) {
            return;
        }
        MatchTeam team = mode.players().getTeam(player.getUUID());
        if (team == null) {
            return;
        }
        mode.openClassScreen(player, team);
    }

    /**
     * 收到「切队伍」包（= BF 的 {@code wQ}）。
     *
     * <p>裁决顺序：模式不支持 → 冷却中 → 模式条件（终局/失衡）→ 执行并写冷却。
     * 创造模式的玩家跳过冷却与条件检查（方便调试）。</p>
     */
    public void handleSwitchTeam(ServerPlayer player) {
        if (!(mode instanceof TeamSwitchable switchable)) {
            player.sendSystemMessage(Component.translatable("classfrontmod.switchteam.error.disabled"));
            return;
        }
        int cd = MatchUtil.cooldown(mode, player.getUUID(), MatchStats.TEAM_SWITCH_CD);
        if (cd > 0 && !player.isCreative()) {
            player.sendSystemMessage(Component.translatable("classfrontmod.switchteam.error.time",
                    Math.max(1, cd / 20)));
            return;
        }
        Component cond = switchable.canSwitchTeam(player);
        if (cond != null && !player.isCreative()) {
            player.sendSystemMessage(cond);
            return;
        }
        switchable.switchTeam(level == null ? player.serverLevel() : level, player);
        MatchUtil.cooldown(mode, player.getUUID(), MatchStats.TEAM_SWITCH_CD,
                switchable.switchTeamCooldownTicks());
        forceSync = true;
        ClassFrontMod.LOGGER.info("[match] {} 请求换队", player.getName().getString());
    }

    // ---------------------------------------------------------------- 喊话 / 战吼（BF 的 qh / so）

    /**
     * 收到「径向轮选了某个喊话」包（= BF 的 {@code PacketCallout}）。
     *
     * <p>两步：① 把喊话内容以 {@code [Team]} 前缀广播给同队玩家（敌人听不到）；
     * ② 若该喊话是 {@link CalloutType#FORWARD} 则额外触发战吼。</p>
     */
    public void handleCallout(ServerPlayer player, ServerboundCalloutPacket packet) {
        if (level == null || !mode.running()) {
            return;
        }
        MatchTeam team = mode.players().getTeam(player.getUUID());
        if (team == null) {
            return;
        }
        CalloutType type = CalloutType.byId(packet.calloutId());
        if (type == null) {
            return;
        }
        // ① 同队聊天广播
        Component msg = Component.literal("[Team] ").withStyle(ChatFormatting.BLUE)
                .append(Component.translatable(type.translationKey()));
        for (ServerPlayer p : level.players()) {
            if (team.equals(mode.players().getTeam(p.getUUID()))) {
                p.sendSystemMessage(msg);
            }
        }
        // ② FORWARD → 战吼
        if (type.triggersWarcry()) {
            handleWarcry(player, team);
        }
    }

    /**
     * 战吼（照 BF 的 {@code WarCry}）：4 道门检查通过后，给指挥官 Speed II、
     * 向全队叠三层战吼音（2.0 / 5.0 / 6.0），并让半径内的友方 AI 错峰喊回来。
     *
     * <p>4 道门：① 对局进行中且世界已绑定；② 玩家存活且非旁观；③ 60 秒冷却已清空；
     * ④ 玩家已分队（有队伍归属）。任一不过直接静默返回。</p>
     */
    private void handleWarcry(ServerPlayer player, MatchTeam team) {
        // 门①
        if (level == null || !mode.running()) {
            return;
        }
        // 门②
        if (player.isDeadOrDying() || player.isSpectator()) {
            return;
        }
        // 门③
        if (MatchUtil.cooldown(mode, player.getUUID(), MatchStats.WARCRY_CD) > 0) {
            player.sendSystemMessage(Component.translatable("classfrontmod.warcry.cooldown",
                    MatchUtil.cooldown(mode, player.getUUID(), MatchStats.WARCRY_CD) / 20));
            return;
        }
        // 门④（此处 team 已非空，分队必过）

        // 冷却 60 秒（1200 tick）
        MatchUtil.cooldown(mode, player.getUUID(), MatchStats.WARCRY_CD, 1200);
        // 指挥官加速：Speed II，6 秒（120 tick）
        player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 120, 1, false, false));

        int commanderId = player.getId();
        float pitch = 0.9F + 0.2F * level.getRandom().nextFloat();
        // 三层战吼音叠给全队：近层 2.0 / 中远层 5.0 / 人群层 6.0（照 BF 的 i/j/k）
        for (ServerPlayer p : level.players()) {
            if (!team.equals(mode.players().getTeam(p.getUUID()))) {
                continue;
            }
            MatchNetwork.sendTo(p, new EntitySoundPacket(
                    com.classfront.classfrontmod.sound.BotVoiceSounds.SHARED_WARCRY.getId(),
                    SoundSource.PLAYERS, commanderId, pitch, 2.0F, 0));
            MatchNetwork.sendTo(p, new EntitySoundPacket(
                    com.classfront.classfrontmod.sound.BotVoiceSounds.SHARED_WARCRY_DISTANT.getId(),
                    SoundSource.PLAYERS, commanderId, pitch, 5.0F, 0));
            if (p.distanceTo(player) <= WARCRY_RADIUS) {
                MatchNetwork.sendTo(p, new EntitySoundPacket(
                        com.classfront.classfrontmod.sound.BotVoiceSounds.SHARED_WARCRY_CROWD.getId(),
                        SoundSource.PLAYERS, commanderId, pitch, 6.0F, 4));
            }
        }

        // 半径内友方 AI 错峰喊回来（照 BF 的 nK.B(20 + 80*rand)）
        AABB box = player.getBoundingBox().inflate(WARCRY_RADIUS);
        for (RecruitEntity bot : level.getEntitiesOfClass(RecruitEntity.class, box)) {
            if (bot.isAlive() && team.getName().equals(bot.getTeamName())
                    && bot.distanceTo(player) <= WARCRY_RADIUS) {
                bot.queueWarCry(20 + (int) (80.0F * level.getRandom().nextFloat()));
            }
        }
        forceSync = true;
        ClassFrontMod.LOGGER.info("[match] {} 发起战吼 (队 {})", player.getName().getString(), team.getName());
    }

    /** 战吼作用半径（方块）。AI 错峰与人群层音都按它裁。 */
    private static final int WARCRY_RADIUS = 24;

    // ---------------------------------------------------------------- 手雷（BF 的 xQ / xS）

    /**
     * 收到「开始烹饪」包。
     *
     * <p>校验链（照 {@code xQ}）：主手必须是<b>可烹饪</b>的投掷物 → 玩家活着、没在换弹 →
     * 记下起始 tick 并播拉栓音（pitch 0.9~1.1 随机，避免连投听起来像复读机）。</p>
     */
    public void handleGrenadeCookStart(ServerPlayer player, boolean underhand) {
        ItemStack stack = player.getItemInHand(InteractionHand.MAIN_HAND);
        if (!(stack.getItem() instanceof GrenadeItem grenade) || !grenade.isCookable()) {
            return;
        }
        if (player.isDeadOrDying() || isReloading(player)) {
            return;
        }
        // 注：「已拉栓」外观（bf_primed）是纯客户端表现，由 GrenadeClientInput 本地写，不走网络。
        GrenadeTracker.start(player.getUUID(), grenade, underhand, player.level().getGameTime());
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                grenade.pinSound(), net.minecraft.sounds.SoundSource.PLAYERS,
                1.0F, 0.9F + 0.2F * player.level().getRandom().nextFloat());
    }

    /**
     * 收到「投出」包。
     *
     * <p>cooked 由<b>服务端计时器</b>算（不信客户端报数），力度 clamp 到 {@code 2.0F}。</p>
     */
    public void handleGrenadeThrow(ServerPlayer player, float power) {
        ItemStack stack = player.getItemInHand(InteractionHand.MAIN_HAND);
        if (!(stack.getItem() instanceof GrenadeItem grenade)) {
            GrenadeTracker.cancel(player.getUUID());
            return;
        }
        if (player.isDeadOrDying() || isReloading(player)) {
            GrenadeTracker.cancel(player.getUUID());
            return;
        }
        int cooked = GrenadeTracker.cooked(player.getUUID(), grenade, player.level().getGameTime());
        GrenadeTracker.cancel(player.getUUID());
        grenade.throwGrenade(player, stack, power, cooked);
        player.inventoryMenu.broadcastChanges();
    }

    /** 玩家是否正在换弹（任一手持枪的换弹未完成）。 */
    private static boolean isReloading(ServerPlayer player) {
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = player.getItemInHand(hand);
            if (stack.getItem() instanceof GunItem gun && gun.getReloadFinish(stack) > 0) {
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- 同步

    public void syncPlayer(ServerPlayer player) {
        sendState(player);
    }

    private void sendState(ServerPlayer player) {
        List<ClientboundMatchStatePacket.PointState> states = new ArrayList<>();
        for (CapturePoint point : mode.getCapturePoints()) {
            MatchTeam owner = point.getOwner();
            MatchTeam capturing = point.capturing;
            MatchTeam last = point.lastProgressTeam;
            states.add(new ClientboundMatchStatePacket.PointState(
                    point.title,
                    point.getCenter().x, point.getCenter().y, point.getCenter().z,
                    owner == null ? "" : owner.getName(),
                    capturing == null ? "" : capturing.getName(),
                    last == null ? "" : last.getName(),
                    point.getProgress(),
                    point.isContested(),
                    point.customBox));
        }
        List<ClientboundMatchStatePacket.AmmoState> ammo = new ArrayList<>();
        for (AmmoPoint ap : mode.getAmmoPoints()) {
            ammo.add(new ClientboundMatchStatePacket.AmmoState(
                    ap.getCenter().x, ap.getCenter().y, ap.getCenter().z));
        }
        List<ClientboundMatchStatePacket.PlayerTeam> playerTeams = new ArrayList<>();
        for (ServerPlayer other : level == null ? List.<ServerPlayer>of() : level.players()) {
            byte team = teamByte(mode.players().getTeam(other.getUUID()));
            if (team != ClientboundMatchStatePacket.TEAM_NONE) {
                playerTeams.add(new ClientboundMatchStatePacket.PlayerTeam(other.getUUID(), team));
            }
        }

        MatchNetwork.sendTo(player, new ClientboundMatchStatePacket(
                mode.stageId(),
                mode.remainingTicks(),
                mode.players().teamA().getStat(MatchStats.SCORE),
                mode.players().teamB().getStat(MatchStats.SCORE),
                teamByte(mode.players().getTeam(player.getUUID())),
                states, ammo, playerTeams));
    }

    private static byte teamByte(@Nullable MatchTeam team) {
        if (team == null) {
            return ClientboundMatchStatePacket.TEAM_NONE;
        }
        return team.isTeamA() ? ClientboundMatchStatePacket.TEAM_A : ClientboundMatchStatePacket.TEAM_B;
    }

    // ---------------------------------------------------------------- 玩家进出

    public void onPlayerJoin(ServerPlayer player) {
        if (level == null) {
            return;
        }
        MatchTeam team = mode.players().ensureAssigned(player);
        if (mode.running()) {
            // 热身中途进来的玩家：先发过场运镜（preparePlayer 可能触发兵种选择屏，客户端会推迟到过场结束）
            if (mode.inWarmup()) {
                mode.sendWarmupCinematic(player);
            }
            // 装备与出生点在 tick 里统一处理（这里只保证分队与提示立刻生效）
            mode.preparePlayer(player);
            mode.playIntro(player);
        }
        ClassFrontMod.LOGGER.info("[match] {} 加入 {}", player.getGameProfile().getName(), team.getName());
        forceSync = true;
    }

    public void onPlayerLeave(ServerPlayer player) {
        DownedManager.get().resetPlayer(player);
        mode.restorePlayer(player);
        if (!mode.running()) {
            mode.players().removePlayer(player.getUUID());
        }
        forceSync = true;
    }
}
