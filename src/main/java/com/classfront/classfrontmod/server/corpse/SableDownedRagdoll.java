package com.classfront.classfrontmod.server.corpse;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.UUID;

/**
 * 倒地（DBNO）玩家所用的 Sable 布娃娃桥：把玩家自身变成 Sable 的物理布娃娃并坐上座椅
 * （autoSeat），这样：
 * <ul>
 *   <li>客户端会自动把视角绑定到布娃娃（Sable 自己的 {@code RagdollCameraHelper}），
 *       并把玩家实体从渲染中隐藏；</li>
 *   <li>玩家可以用 Sable 自带的布娃娃控制（WASD）缓慢移动「尸体」；</li>
 *   <li>被救起时 {@link #release} 让玩家脱离布娃娃站起来；</li>
 *   <li>彻底死亡时 {@link #detach} 把布娃娃留下成为无人尸体。</li>
 * </ul>
 *
 * <p>★ 坐标提醒：布娃娃是 Sable 子世界（plot 坐标系），玩家实体骑的座椅也被钉在 plot 坐标上，
 * 所以「玩家实体坐标」并不等于玩家看到的那具布娃娃的世界坐标 —— 一切距离判定、命中盒、
 * 拖拽目标都必须用 {@link #bodyPosition} 换算后的世界坐标。</p>
 *
 * <p>所有 Sable 类型都隔离在 {@link Bridge} 里，只有确认模组已加载后才会类加载它。</p>
 */
public final class SableDownedRagdoll {

    private static final String RAGDOLL_MOD = "sable_player_ragdoll";
    private static final String SABLE_MOD = "sable";
    /** 彻底死亡留下的尸体存活时间（tick）：60 秒，和普通尸体一致。 */
    private static final int CORPSE_TICKS = 20 * 60;
    /** 启动速度上限（布娃娃刚体速度单位，约等于 m/s）。 */
    private static final double MAX_LAUNCH_SPEED = 18.0;

    private static Boolean loaded;

    private SableDownedRagdoll() {
    }

    /** 当前环境是否装了 Sable Ragdolls（同时要求 Sable 本体存在）。 */
    public static boolean available() {
        if (loaded == null) {
            loaded = ModList.get().isLoaded(RAGDOLL_MOD) && ModList.get().isLoaded(SABLE_MOD);
        }
        return loaded;
    }

    /** 让玩家进入 Sable 布娃娃状态（锁住自行下车，否则玩家可以按潜行键自己爬起来）。 */
    public static void launch(ServerPlayer player, Vec3 velocity) {
        if (!available()) {
            return;
        }
        try {
            Bridge.launch(player, velocity);
        } catch (Throwable t) {
            ClassFrontMod.LOGGER.warn("[downed] 启动 Sable 布娃娃失败（{}）：{}", player.getName().getString(), t.toString());
        }
    }

    /** 兜底把「禁止下车」锁上（异步启动完成后的若干 tick 内分阶段生效）。 */
    public static void lockDismount(ServerPlayer player) {
        if (!available()) {
            return;
        }
        try {
            Bridge.lockDismount(player);
        } catch (Throwable ignored) {
        }
    }

    /** 关闭 Sable 自带的右键抓取（否则玩家用右键拖动时会同时触发原版布娃娃抓取）。 */
    public static void disableGrab(ServerLevel level, UUID playerId) {
        if (!available()) {
            return;
        }
        try {
            Bridge.disableGrab(level, playerId);
        } catch (Throwable ignored) {
        }
    }

    /** 玩家当前是否真的处于 Sable 布娃娃状态。 */
    public static boolean isRagdolled(ServerPlayer player) {
        if (!available()) {
            return false;
        }
        try {
            return Bridge.isRagdolled(player);
        } catch (Throwable t) {
            return false;
        }
    }

    /** 给已存在的布娃娃补一次冲量（线性速度目标 + 角速度）：子弹让人向一侧倾倒、爆炸把人崩飞。 */
    public static void kick(ServerLevel level, UUID playerId, Vec3 linearTarget, Vec3 angular) {
        if (!available()) {
            return;
        }
        try {
            Bridge.kick(level, playerId, linearTarget, angular);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 布娃娃当前在主世界的世界坐标（躯干中心）；找不到布娃娃时返回 null。
     * 供距离判定 / 命中盒 / 死亡镜头起点使用。
     */
    @Nullable
    public static Vec3 bodyPosition(ServerLevel level, UUID playerId) {
        if (!available()) {
            return null;
        }
        try {
            return Bridge.bodyPosition(level, playerId);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 救起：让玩家脱离布娃娃并站起来（回到布娃娃所在位置）。 */
    public static void release(ServerPlayer player) {
        if (!available()) {
            return;
        }
        try {
            Bridge.release(player);
        } catch (Throwable t) {
            ClassFrontMod.LOGGER.warn("[downed] 解除 Sable 布娃娃失败（{}）：{}", player.getName().getString(), t.toString());
        }
    }

    /**
     * 彻底死亡：把当前布娃娃转为无人尸体并让玩家脱离。
     *
     * @return true 表示已留下尸体（调用方应让 CorpseDeathSender 跳过重复生成）
     */
    public static boolean detach(ServerPlayer player) {
        if (!available()) {
            return false;
        }
        try {
            return Bridge.detach(player);
        } catch (Throwable t) {
            ClassFrontMod.LOGGER.warn("[downed] 分离 Sable 布娃娃失败（{}）：{}", player.getName().getString(), t.toString());
            return false;
        }
    }

    /**
     * 给玩家的布娃娃一个朝 {@code target} 的水平速度（拖拽时每 tick 调用）。
     *
     * @param maxSpeed 期望最大速度（米/秒）
     */
    public static void dragToward(ServerLevel level, UUID playerId, Vec3 target, double maxSpeed) {
        if (!available()) {
            return;
        }
        try {
            Bridge.dragToward(level, playerId, target, maxSpeed);
        } catch (Throwable ignored) {
        }
    }

    /** 真正触碰 Sable 类的桥（延迟加载）。 */
    private static final class Bridge {

        static void launch(ServerPlayer player, Vec3 velocity) {
            Vec3 v = velocity == null ? Vec3.ZERO : velocity;
            double len = v.length();
            if (!(len > 0.0) || Double.isNaN(len)) {
                v = Vec3.ZERO;
            } else if (len > MAX_LAUNCH_SPEED) {
                v = v.scale(MAX_LAUNCH_SPEED / len);
            }
            dev.leo.sableplayerragdoll.api.RagdollLaunchOptions options =
                    dev.leo.sableplayerragdoll.api.RagdollLaunchOptions.builder()
                            .autoSeat(true)
                            .lockDismount(true)
                            .build();
            dev.leo.sableplayerragdoll.api.RagdollAPI.launch(player, v, options);
        }

        static void lockDismount(ServerPlayer player) {
            dev.leo.sableplayerragdoll.api.RagdollSession session =
                    dev.leo.sableplayerragdoll.api.RagdollAPI.activeSession(player);
            if (session != null && !session.isDismountLocked()) {
                session.setDismountLocked(true);
            }
        }

        static void disableGrab(ServerLevel level, UUID playerId) {
            dev.leo.sableplayerragdoll.api.RagdollAPI.setGrabDisabled(level, playerId, true);
        }

        static boolean isRagdolled(ServerPlayer player) {
            return dev.leo.sableplayerragdoll.api.RagdollAPI.isRagdolled(player);
        }

        @Nullable
        static dev.ryanhcode.sable.sublevel.ServerSubLevel rootOf(ServerLevel level, UUID playerId) {
            dev.ryanhcode.sable.sublevel.ServerSubLevel body =
                    dev.leo.sableplayerragdoll.physics.RagdollSessionManager.activeRagdollForPlayer(level, playerId);
            if (body == null || body.isRemoved()) {
                UUID owner = dev.leo.sableplayerragdoll.physics.RagdollBlockOwnership.ownerForPlayer(level, playerId);
                if (owner != null) {
                    body = dev.leo.sableplayerragdoll.physics.RagdollBlockOwnership.root(level, owner);
                }
            }
            return body == null || body.isRemoved() ? null : body;
        }

        static void kick(ServerLevel level, UUID playerId, Vec3 linearTarget, Vec3 angular) {
            dev.ryanhcode.sable.sublevel.ServerSubLevel sub = rootOf(level, playerId);
            if (sub == null) {
                return;
            }
            dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle handle =
                    dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle.of(sub);
            if (handle == null || !handle.isValid()) {
                return;
            }
            Vector3d current = handle.getLinearVelocity(new Vector3d());
            double wantX = linearTarget == null ? current.x : linearTarget.x;
            double wantZ = linearTarget == null ? current.z : linearTarget.z;
            // 竖直分量只加不减（不把正在下落/弹起的布娃娃硬按下来）
            double wantY = linearTarget == null ? current.y : Math.max(current.y, linearTarget.y);
            Vector3d linearDelta = new Vector3d(wantX - current.x, wantY - current.y, wantZ - current.z);
            Vector3d angularDelta = angular == null ? new Vector3d() : new Vector3d(angular.x, angular.y, angular.z);
            handle.addLinearAndAngularVelocity(linearDelta, angularDelta);
        }

        @Nullable
        static Vec3 bodyPosition(ServerLevel level, UUID playerId) {
            dev.ryanhcode.sable.sublevel.ServerSubLevel sub = rootOf(level, playerId);
            if (sub == null) {
                return null;
            }
            BlockPos partPos = null;
            for (BlockEntity be : dev.leo.sableplayerragdoll.physics.RagdollBlockOwnership.blocks(sub)) {
                if (be instanceof dev.leo.sableplayerragdoll.block.entity.RagdollPartBlockEntity part) {
                    if (part.bodyPart() == dev.leo.sableplayerragdoll.block.entity.RagdollPartBlockEntity.BodyPart.TORSO) {
                        partPos = part.getBlockPos();
                        break;
                    }
                    if (partPos == null) {
                        partPos = part.getBlockPos();
                    }
                }
            }
            if (partPos == null) {
                return null;
            }
            Vec3 local = Vec3.atCenterOf(partPos);
            return dev.ryanhcode.sable.Sable.HELPER.projectOutOfSubLevel(level, local);
        }

        static void release(ServerPlayer player) {
            dev.leo.sableplayerragdoll.api.RagdollSession session =
                    dev.leo.sableplayerragdoll.api.RagdollAPI.activeSession(player);
            if (session != null) {
                session.setDismountLocked(false);
                session.release();
            }
        }

        static boolean detach(ServerPlayer player) {
            ServerLevel level = player.serverLevel();
            var rule = dev.leo.sableplayerragdoll.api.PlayerlessDespawnRule.afterTicks(CORPSE_TICKS);
            try {
                dev.leo.sableplayerragdoll.api.PlayerlessRagdollSession session =
                        dev.leo.sableplayerragdoll.api.RagdollAPI.detachActive(player, rule);
                if (session != null) {
                    SableCorpseSpawner.trackPlayerless(level, session.id());
                    return true;
                }
            } catch (Throwable ignored) {
            }
            // 兜底：玩家当前没骑在座椅上（如座椅被提前回收、或被别的实体顶下车）时
            // activeRagdollForPlayer 会返回 null，但 plot 里还可能留着布娃娃。
            // 用 Sable 自己的入座辅助把玩家重新钉回布娃娃（会补上 session 标签），
            // 再走公开的 detachActive —— 它会转无人尸体、静默下车、恢复可见并把人传回布娃娃处，
            // 避免「旧布娃娃没转尸体 + 死亡事件又生成一具新尸体」叠成两具卡在一起。
            try {
                UUID owner = dev.leo.sableplayerragdoll.physics.RagdollBlockOwnership.ownerForPlayer(level, player.getUUID());
                if (owner == null) {
                    return false;
                }
                dev.ryanhcode.sable.sublevel.ServerSubLevel root =
                        dev.leo.sableplayerragdoll.physics.RagdollBlockOwnership.root(level, owner);
                if (root == null || root.isRemoved()) {
                    return false;
                }
                if (!(player.getVehicle() instanceof dev.leo.sableplayerragdoll.entity.RagdollSeatEntity)) {
                    dev.leo.sableplayerragdoll.physics.RagdollSeatingHelper.trySeatEntity(level, player, root);
                }
                dev.leo.sableplayerragdoll.api.PlayerlessRagdollSession session =
                        dev.leo.sableplayerragdoll.api.RagdollAPI.detachActive(player, rule);
                if (session != null) {
                    SableCorpseSpawner.trackPlayerless(level, session.id());
                    return true;
                }
                return false;
            } catch (Throwable t) {
                return false;
            }
        }

        static void dragToward(ServerLevel level, UUID playerId, Vec3 target, double maxSpeed) {
            dev.ryanhcode.sable.sublevel.ServerSubLevel sub = rootOf(level, playerId);
            if (sub == null) {
                return;
            }
            dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle handle =
                    dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle.of(sub);
            if (handle == null || !handle.isValid()) {
                return;
            }
            // 布娃娃在 plot 坐标系里，目标是世界坐标：先把布娃娃的世界坐标换算出来再算方向
            Vec3 bodyWorld = bodyPosition(level, playerId);
            if (bodyWorld == null) {
                return;
            }
            double dx = target.x - bodyWorld.x;
            double dz = target.z - bodyWorld.z;
            double dist = Math.sqrt(dx * dx + dz * dz);
            if (dist < 0.05) {
                return;
            }
            double speed = Math.min(maxSpeed, dist * 3.0);
            double wantX = dx / dist * speed;
            double wantZ = dz / dist * speed;
            Vector3d current = handle.getLinearVelocity(new Vector3d());
            handle.addLinearAndAngularVelocity(
                    new Vector3d(wantX - current.x, 0.0, wantZ - current.z),
                    new Vector3d());
        }
    }
}
