package com.classfront.classfrontmod.server.corpse;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.entity.RecruitEntity;
import com.mojang.authlib.GameProfile;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Sable: Ragdolls（{@code sable_player_ragdoll}）尸体系统的接入层。
 *
 * <p>软依赖：未安装 Sable Ragdolls 时 {@link #available()} 为 false，调用方回退到本模组旧的
 * 客户端布娃娃系统；安装了就全部交给 Sable 的服务端物理布娃娃（无头玩家尸体），
 * 本模组不再下发旧的 {@code ClientboundRagdollPacket}。</p>
 *
 * <p>所有引用 Sable API 的代码都隔离在 {@link Bridge} 里，只有确认模组已加载后才会类加载它，
 * 没装 Sable 的整合包不会出现 {@code NoClassDefFoundError}。</p>
 */
public final class SableCorpseSpawner {

    private static final String MOD_ID = "sable_player_ragdoll";
    /** 无人尸体自动消散时间（tick）：60 秒；对局结束时还会主动清场。 */
    private static final int DESPAWN_TICKS = 20 * 60;
    /** 残留判定宽限：超过「消散时长 + 宽限」还没被 Sable 自己清掉的无人布娃娃，视为卡住的残留。 */
    private static final int STALE_GRACE_TICKS = 20 * 10;
    /** 开服后延迟清扫（tick）：等 Sable 把上一局保存的子世界全部恢复出来再扫。 */
    private static final int BOOT_PURGE_DELAY = 100;
    /** 运行期兜底清扫周期（tick）。 */
    private static final int SWEEP_INTERVAL = 100;

    /** 已生成、等待清场的布娃娃（会话 UUID 即 Sable 侧 root/body id）。 */
    private record Tracked(ServerLevel level, UUID id) {
    }

    private static final List<Tracked> SPAWNED = new ArrayList<>();
    /** 已经留下自己布娃娃尸体的实体 UUID：下一次死亡事件不要重复生成尸体。 */
    private static final java.util.Set<UUID> SKIP_NEXT = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static Boolean loaded;
    /** 开服延迟清扫倒计时；-1 表示已经扫过。 */
    private static int bootPurgeTicks = -1;
    private static int sweepTicks;

    private SableCorpseSpawner() {
    }

    /** 标记该实体的下一次死亡事件不再生成尸体（倒地彻底死亡时布娃娃已就地转为尸体）。 */
    public static void skipNext(UUID entityId) {
        SKIP_NEXT.add(entityId);
    }

    /** 登记一具由「玩家倒地布娃娃」转成的无人尸体（{@code RagdollAPI.detachActive} 返回的会话 id），
     *  这样对局结束 / 停服时也会把它一起清掉（之前只登记了 {@link #spawnCorpse} 生成的尸体）。 */
    public static void trackPlayerless(ServerLevel level, @Nullable UUID id) {
        if (level != null && id != null) {
            SPAWNED.add(new Tracked(level, id));
        }
    }

    /** 开服：重置清扫状态（上一局没来得及清掉的布娃娃由 {@link #tick} 里的开服清扫兜底）。 */
    public static void onServerStarted() {
        SPAWNED.clear();
        SKIP_NEXT.clear();
        bootPurgeTicks = 0;
        sweepTicks = 0;
    }

    /**
     * 每服务端 tick 调用：负责清理「残留的无人布娃娃子世界」。
     *
     * <p>★ 为什么需要我们自己清：Sable 的无人布娃娃靠部件方块实体的 tick 判过期，
     * 而子世界没有被同步/物理 tick 到时（远离玩家、只加载不活跃）方块实体不 tick，
     * 尸体就永远不会过期，随存档一路累积（曾在示例战场存档里堆出 27 具）。</p>
     */
    public static void tick(@Nullable ServerLevel level) {
        if (level == null || !available()) {
            return;
        }
        if (bootPurgeTicks >= 0) {
            if (++bootPurgeTicks >= BOOT_PURGE_DELAY) {
                bootPurgeTicks = -1;
                prune(level, true, "开服清扫");
            }
        }
        if (++sweepTicks >= SWEEP_INTERVAL) {
            sweepTicks = 0;
            prune(level, false, "到期回收");
        }
    }

    private static void prune(ServerLevel level, boolean all, String label) {
        try {
            int removed = Bridge.purgePlayerless(level, all);
            if (removed > 0) {
                ClassFrontMod.LOGGER.info("[sable-corpse] {}：清掉 {} 个残留的无人布娃娃子世界", label, removed);
            }
        } catch (Throwable t) {
            ClassFrontMod.LOGGER.warn("[sable-corpse] {}失败：{}", label, t.toString());
        }
    }

    /** 检查并消费「跳过下一次尸体生成」标记（供 CorpseDeathSender 在死亡事件中调用）。 */
    public static boolean consumeSkip(UUID entityId) {
        return SKIP_NEXT.remove(entityId);
    }

    /** 清空所有跳过标记（对局结束 / 换存档时调用）。 */
    public static void clearSkips() {
        SKIP_NEXT.clear();
    }

    /** 当前环境是否装了 Sable Ragdolls（同时要求 Sable 本体存在）。 */
    public static boolean available() {
        if (loaded == null) {
            loaded = ModList.get().isLoaded(MOD_ID) && ModList.get().isLoaded("sable");
        }
        return loaded;
    }

    /**
     * 实体死亡时生成一具 Sable 布娃娃尸体（服务端）。
     *
     * @return true 表示已交给 Sable 处理（调用方不要再发旧尸体包）
     */
    public static boolean spawnCorpse(LivingEntity dead, Vec3 velocity) {
        if (!available()) {
            return false;
        }
        // 只给人形单位（玩家 / AI 士兵）做玩家模型布娃娃；其他生物仍走旧逻辑（旧系统也不支持）。
        if (!(dead instanceof ServerPlayer) && !(dead instanceof RecruitEntity)) {
            return false;
        }
        if (!(dead.level() instanceof ServerLevel level)) {
            return false;
        }
        try {
            UUID id = Bridge.spawn(level, dead, velocity);
            if (id == null) {
                return false;
            }
            SPAWNED.add(new Tracked(level, id));
            return true;
        } catch (Throwable t) {
            ClassFrontMod.LOGGER.warn("[sable-corpse] 生成布娃娃失败（{}）：{}", dead.getName().getString(), t.toString());
            return false;
        }
    }

    /** 对局结束 / 换存档 / 停服：清掉当前世界里本模组生成的所有 Sable 尸体（含未登记的残留）。 */
    public static void clearAll(@Nullable ServerLevel level) {
        if (!available()) {
            SPAWNED.clear();
            return;
        }
        List<Tracked> keep = new ArrayList<>();
        for (Tracked t : SPAWNED) {
            if (level != null && t.level() != level) {
                keep.add(t);
                continue;
            }
            try {
                Bridge.remove(t.level(), t.id());
            } catch (Throwable ignored) {
                // 已消散 / 世界已关闭：忽略
            }
        }
        SPAWNED.clear();
        SPAWNED.addAll(keep);
        if (level != null) {
            // 兜底：把该世界里所有无人布娃娃子世界一并收掉（含上一局遗留、未登记过的）
            prune(level, true, "对局清场");
        }
    }

    /** 真正触碰 Sable 类的桥（延迟加载）。 */
    private static final class Bridge {
        private static final org.joml.Vector3d ZERO = new org.joml.Vector3d();

        static UUID spawn(ServerLevel level, LivingEntity dead, Vec3 velocity) {
            Vec3 pos = dead.position();
            float yaw = dead.getYRot();
            Vec3 vel = clampVelocity(velocity);

            GameProfile profile;
            dev.leo.sableplayerragdoll.api.RagdollEquipmentSnapshot equipment = null;

            if (dead instanceof ServerPlayer player) {
                profile = player.getGameProfile();
                equipment = dev.leo.sableplayerragdoll.api.RagdollAPI.captureEquipment(
                        player, dev.leo.sableplayerragdoll.api.RagdollEquipmentScope.VANILLA);
            } else {
                profile = botProfile(dead);
                equipment = botEquipment(dead);
            }

            // 直接用 Registry 生成（而不是 RagdollAPI.spawnPlayerless）：API 版本只唤醒根部件，
            // 其余肢体不会被物理唤醒，整具布娃娃会像站桩一样立在原地（"尸体一直站着"）。
            // 这里传入死亡冲量 + 随机角速度，并且把所有关联部件一起唤醒（launchAllLinkedParts=true），
            // 布娃娃才会真正散开倒地。
            Vec3 heading = Vec3.directionFromRotation(0.0F, yaw);
            org.joml.Vector3d linear = new org.joml.Vector3d(vel.x, vel.y, vel.z);
            var rnd = dead.getRandom();
            org.joml.Vector3d angular = new org.joml.Vector3d(
                    (rnd.nextDouble() * 2.0 - 1.0) * 1.6,
                    (rnd.nextDouble() * 2.0 - 1.0) * 1.0,
                    (rnd.nextDouble() * 2.0 - 1.0) * 1.6);
            var rule = dev.leo.sableplayerragdoll.api.PlayerlessDespawnRule.afterTicks(DESPAWN_TICKS);
            var body = dev.leo.sableplayerragdoll.physics.RagdollRegistry.spawnPlayerless(
                    level, pos, heading, profile, linear, angular, rule);
            if (body == null) {
                return null;
            }
            UUID id = body.getUniqueId();
            // 覆盖刚排队的单部件发射：唤醒所有肢体部件，让尸体真正塌下去
            dev.leo.sableplayerragdoll.physics.RagdollDeferredSync.queuePlayerlessLaunch(
                    body, linear, angular, true, rule);
            if (equipment != null && !equipment.isEmpty()) {
                try {
                    dev.leo.sableplayerragdoll.api.RagdollAPI.applyEquipmentSnapshot(level, id, equipment);
                } catch (Throwable t) {
                    ClassFrontMod.LOGGER.warn("[sable-corpse] 应用装备快照失败：{}", t.toString());
                }
            }
            try {
                dev.leo.sableplayerragdoll.api.RagdollAPI.setCorpse(level, id, true);
            } catch (Throwable ignored) {
                // 老版本没有 setCorpse：不影响尸体本体
            }
            return id;
        }

        static void remove(ServerLevel level, UUID id) {
            dev.leo.sableplayerragdoll.api.RagdollAPI.remove(level, id, true);
        }

        /**
         * 清扫「无人布娃娃（Sable playerless ragdoll）」的子世界。
         *
         * @param all true = 不管是否到期全部清（对局清场 / 开服清扫）；false = 只清已到期或卡住的
         * @return 被移除的部件子世界数量（一具布娃娃由多个部件子世界组成）
         */
        static int purgePlayerless(ServerLevel level, boolean all) {
            dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer container =
                    dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level);
            if (container == null) {
                return 0;
            }
            List<dev.ryanhcode.sable.sublevel.ServerSubLevel> subs =
                    new ArrayList<>(container.getAllSubLevels());
            if (subs.isEmpty()) {
                return 0;
            }
            // 第一步：找出该被清掉的无人布娃娃（按 root/owner id）
            java.util.Set<UUID> doomed = new java.util.HashSet<>();
            for (dev.ryanhcode.sable.sublevel.ServerSubLevel sub : subs) {
                if (sub.isRemoved()) {
                    continue;
                }
                for (net.minecraft.world.level.block.entity.BlockEntity be
                        : dev.leo.sableplayerragdoll.physics.RagdollBlockOwnership.blocks(sub)) {
                    if (!(be instanceof dev.leo.sableplayerragdoll.physics.RagdollOwnedBlock owned)) {
                        continue;
                    }
                    // 只清玩家模型布娃娃（RagdollPartBlockEntity）；生物布娃娃（MOB）不归我们管
                    if (!(be instanceof dev.leo.sableplayerragdoll.block.entity.RagdollPartBlockEntity)) {
                        continue;
                    }
                    dev.leo.sableplayerragdoll.physics.RagdollBlockIdentity id = owned.ragdollIdentity();
                    UUID owner = id.owner();
                    if (owner == null || id.severed() || doomed.contains(owner)) {
                        continue;
                    }
                    net.minecraft.nbt.CompoundTag session = id.session();
                    // 有人骑着（倒地玩家，会话里带 playerId）或不是无人尸体：不动
                    if (session.isEmpty() || !session.getBoolean("nonPlayer") || session.hasUUID("playerId")) {
                        continue;
                    }
                    if (all || isStale(level, session)) {
                        doomed.add(owner);
                    }
                }
            }
            if (doomed.isEmpty()) {
                return 0;
            }
            // 第二步：把属于这些布娃娃的所有部件子世界从容器里移除
            // （REMOVED 会删除实体、标记占位数据并排队删除存档里的子世界数据）
            int removed = 0;
            for (dev.ryanhcode.sable.sublevel.ServerSubLevel sub : subs) {
                if (sub.isRemoved() || !ownedByAny(sub, doomed)) {
                    continue;
                }
                try {
                    container.removeSubLevel(sub,
                            dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
                    removed++;
                } catch (Throwable ignored) {
                    // 已经被别的路径移除了：跳过
                }
            }
            return removed;
        }

        private static boolean ownedByAny(dev.ryanhcode.sable.sublevel.ServerSubLevel sub, java.util.Set<UUID> owners) {
            for (net.minecraft.world.level.block.entity.BlockEntity be
                    : dev.leo.sableplayerragdoll.physics.RagdollBlockOwnership.blocks(sub)) {
                if (be instanceof dev.leo.sableplayerragdoll.physics.RagdollOwnedBlock owned) {
                    UUID owner = owned.ragdollIdentity().owner();
                    if (owner != null && owners.contains(owner)) {
                        return true;
                    }
                }
            }
            return false;
        }

        /** 无人布娃娃是否已经该消散（或已经卡住）：用会话里的 startTick / despawnTicks 自己判。 */
        private static boolean isStale(ServerLevel level, net.minecraft.nbt.CompoundTag session) {
            if (session.getBoolean("expiring")) {
                return true;
            }
            int limit = DESPAWN_TICKS;
            if ("AFTER_TICKS".equals(session.getString("despawnMode"))) {
                int t = session.getInt("despawnTicks");
                if (t > 0) {
                    limit = t;
                }
            }
            long elapsed = level.getGameTime() - session.getLong("startTick");
            return elapsed >= (long) limit + STALE_GRACE_TICKS;
        }

        private static Vec3 clampVelocity(Vec3 v) {
            double len = v.length();
            if (!(len > 0.0) || Double.isNaN(len)) {
                return Vec3.ZERO;
            }
            double max = 15.0;
            return len > max ? v.scale(max / len) : v;
        }

        private static GameProfile botProfile(LivingEntity bot) {
            // 名称带 classfront_bot_ 前缀：客户端 BotRagdollSkinMixin 靠它把皮肤换成士兵皮肤
            return BotCorpseProfiles.forBot(bot);
        }

        private static dev.leo.sableplayerragdoll.api.RagdollEquipmentSnapshot botEquipment(LivingEntity bot) {
            Map<EquipmentSlot, ItemStack> vanilla = new EnumMap<>(EquipmentSlot.class);
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                ItemStack s = bot.getItemBySlot(slot);
                if (!s.isEmpty()) {
                    vanilla.put(slot, s.copy());
                }
            }
            return new dev.leo.sableplayerragdoll.api.RagdollEquipmentSnapshot(
                    vanilla, Map.of(), Map.of());
        }
    }
}
