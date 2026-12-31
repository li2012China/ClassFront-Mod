package com.classfront.classfrontmod.client.match;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.entity.RecruitEntity;
import com.classfront.classfrontmod.match.ClientboundDownedStatePacket;
import com.classfront.classfrontmod.match.MatchTeam;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 客户端倒地（DBNO）状态快照：由服务端 {@link ClientboundDownedStatePacket} 全量刷新。
 *
 * <p>同时负责两件客户端逻辑：</p>
 * <ul>
 *   <li>附近倒地队友查询（供 {@link DownedClientInput} 找投放救援/拖动操作的目标）；</li>
 *   <li>「彻底死亡 → 立即请求重生」：对局里已经删掉死亡镜头与倒计时，真正死亡后
 *       等几 tick 就直接发 {@code PERFORM_RESPAWN} 回到阵营出生点。</li>
 * </ul>
 */
public final class DownedClientState {

    /** 一名倒地玩家的客户端视图。 */
    public record View(UUID id, float hp, int ticksLeft, int totalTicks,
                       String reviverName, float reviveProgress, String draggerName,
                       boolean helpCalling) {
    }

    private static final Map<UUID, View> VIEWS = new LinkedHashMap<>();
    private static boolean wasSelfDowned = false;
    /** 彻底死亡后，若没收到服务端的死亡镜头包，等待多少 tick 后兜底直接请求重生。 */
    private static final int FALLBACK_RESPAWN_TICKS = 30;
    private static int deadTicks = 0;
    private static boolean respawnSent = false;

    private DownedClientState() {
    }

    // ------------------------------------------------------------------ 收包

    public static void onPacket(ClientboundDownedStatePacket packet) {
        VIEWS.clear();
        for (ClientboundDownedStatePacket.Entry e : packet.entries()) {
            VIEWS.put(e.id(), new View(e.id(), e.hp(), e.ticksLeft(), e.totalTicks(),
                    e.reviverName(), e.reviveProgress(), e.draggerName(), e.helpCalling()));
        }
    }

    public static void reset() {
        VIEWS.clear();
        wasSelfDowned = false;
        deadTicks = 0;
        respawnSent = false;
    }

    // ------------------------------------------------------------------ 查询

    public static Collection<View> views() {
        return VIEWS.values();
    }

    @Nullable
    public static View view(UUID id) {
        return VIEWS.get(id);
    }

    @Nullable
    public static View selfView() {
        LocalPlayer p = Minecraft.getInstance().player;
        return p == null ? null : VIEWS.get(p.getUUID());
    }

    /** 本地玩家自己是否处于倒地状态。 */
    public static boolean selfDowned() {
        return selfView() != null;
    }

    /** 倒地时隐藏常规战斗 HUD（准星 / 弹药 / 血量 / 快捷栏 / 对局横幅等），让位给倒地界面。 */
    public static boolean hideHud() {
        return selfDowned() || DeathCinematic.active() || WarmupCinematic.overlayActive();
    }

    /**
     * 附近最近的「同队 + 倒地」队友（玩家与 AI 都算）。
     *
     * @param maxDistance 最大距离（格）
     * @return 没找到返回 null
     */
    @Nullable
    public static View nearestDownedTeammate(Minecraft mc, double maxDistance) {
        LocalPlayer self = mc.player;
        if (self == null || mc.level == null || VIEWS.isEmpty()) {
            return null;
        }
        MatchTeam mine = DominationClientState.myTeam();
        if (mine == null) {
            return null;
        }
        View best = null;
        double bestDist = maxDistance;
        for (View v : VIEWS.values()) {
            if (v.id().equals(self.getUUID())) {
                continue;
            }
            Entity ent = findByUuid(mc.level, v.id());
            if (!(ent instanceof LivingEntity living) || !living.isAlive()) {
                continue;
            }
            MatchTeam theirs = teamOf(mc.level, living);
            if (theirs == null || !mine.equals(theirs)) {
                continue;
            }
            double d = self.position().distanceTo(ragdollPos(mc.level, v.id(), living));
            if (d <= bestDist) {
                bestDist = d;
                best = v;
            }
        }
        return best;
    }

    /** 单位所属阵营：玩家查对局玩家表，AI 用同步过来的队伍名。 */
    @Nullable
    public static MatchTeam teamOf(ClientLevel level, LivingEntity entity) {
        if (entity instanceof Player p) {
            return DominationClientState.playerTeam(p.getUUID());
        }
        if (entity instanceof RecruitEntity bot) {
            String name = bot.getTeamName();
            return name == null || name.isEmpty() ? null : DominationClientState.teamByName(name);
        }
        return null;
    }

    /** 倒地单位的展示位置：玩家取布娃娃头部世界坐标（实体被 Sable 藏起来了），AI 取实体坐标。 */
    public static Vec3 ragdollPos(ClientLevel level, UUID id, LivingEntity fallback) {
        if (fallback instanceof Player) {
            Vec3 head = SableRagdollCamera.headPosition(level, id, 1.0F);
            if (head != null) {
                return head;
            }
        }
        return fallback.getEyePosition();
    }

    /** 解析名字：优先实体显示名，找不到退回短 UUID。 */
    public static String nameOf(Minecraft mc, UUID id) {
        if (mc.level != null) {
            Entity e = findByUuid(mc.level, id);
            if (e != null) {
                return e.getName().getString();
            }
        }
        String s = id.toString();
        return s.length() > 8 ? s.substring(0, 8) : s;
    }

    /** 客户端按 UUID 找实体（玩家走玩家表，AI 等遍历渲染实体）。 */
    @Nullable
    public static Entity findByUuid(ClientLevel level, UUID id) {
        Player p = level.getPlayerByUUID(id);
        if (p != null) {
            return p;
        }
        for (Entity e : level.entitiesForRendering()) {
            if (e.getUUID().equals(id)) {
                return e;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ 每 tick

    /** 每客户端 tick 调用（对局激活且 level 非空）。 */
    public static void clientTick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || !DominationClientState.active()) {
            reset();
            return;
        }
        View self = selfView();
        boolean selfDown = self != null;
        if (selfDown && !wasSelfDowned) {
            p.displayClientMessage(Component.translatable("hud.classfrontmod.downed.you"), true);
        } else if (!selfDown && wasSelfDowned && !p.isDeadOrDying()) {
            p.displayClientMessage(Component.translatable("hud.classfrontmod.downed.revived"), true);
        }
        wasSelfDowned = selfDown;

        // 对局内彻底死亡：正常会由 DeathCinematic 接管（镜头飞完再请求重生）；
        // 没收到死亡镜头包（兜底）时稍等一会直接请求重生，避免卡死在死亡状态。
        if (!selfDown && p.isDeadOrDying()) {
            deadTicks++;
            if (!respawnSent && !DeathCinematic.active() && deadTicks >= FALLBACK_RESPAWN_TICKS) {
                respawnSent = true;
                if (mc.getConnection() != null) {
                    mc.getConnection().send(new ServerboundClientCommandPacket(
                            ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
                    ClassFrontMod.LOGGER.info("[downed] 未收到死亡镜头参数，直接请求重生");
                }
            }
        } else if (!p.isDeadOrDying()) {
            deadTicks = 0;
            respawnSent = false;
        }
    }
}
