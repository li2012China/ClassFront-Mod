package com.classfront.classfrontmod.client.match;

import com.classfront.classfrontmod.match.ServerboundDownedActionPacket;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.UUID;

/**
 * 客户端倒地交互输入：
 * <ul>
 *   <li><b>F（默认键，可在控制里改）按住</b>：救援附近倒地的同队玩家（医疗兵 3 秒，其他人 7 秒）；</li>
 *   <li><b>右键按住</b>：拖动附近倒地的同队玩家（拖到安全处再松手救援）；</li>
 *   <li>按住期间每 5 tick 重发一次 HOLD 当心跳，服务端以心跳 + 距离裁决。</li>
 * </ul>
 *
 * <p>按住期间置 {@link #handsBusy()} = true：{@code GunClientState}/{@code GunClientInput}
 * 据此关闭机瞄、开火与换弹，避免右键拖动的同时把枪举起来。</p>
 */
public final class DownedClientInput {

    /** 心跳重发间隔（tick）。 */
    private static final int RESEND_TICKS = 5;
    /** 客户端过滤目标的最大距离（格）：比服务端的起始范围略宽一点，减少边界抖动。 */
    private static final double INTERACT_RANGE = 3.0;

    @Nullable
    private static UUID reviveTarget;
    @Nullable
    private static UUID dragTarget;
    private static int tickCounter;
    /** 上一 tick 左键是否按下（用于检测「单击左键」呼救）。 */
    private static boolean prevAttackDown;
    /** 当前是否在给服务端发「空格挣扎」保持包。 */
    private static boolean struggling;

    private DownedClientInput() {
    }

    /** 是否正拿着「救援 / 拖动」交互（此时屏蔽枪械的瞄准、开火、换弹）。 */
    public static boolean handsBusy() {
        return reviveTarget != null || dragTarget != null;
    }

    /**
     * 本 tick 右键是否落在「拖动倒地队友」上。
     *
     * <p>枪械的瞄准判定（{@code GunClientState.update}）与这里可能发生在同一 tick、
     * 且先后顺序不固定：如果只看 {@link #dragTarget}，右键按下那一 tick 会先被当成机瞄，
     * 举枪进度已经起步。这里直接按当前输入与附近倒地队友做纯查询，让任何 tick 顺序下
     * 拖动都优先于瞄准（也不依赖 {@link #tick} 是否已经跑过）。</p>
     */
    public static boolean wantsDrag(Minecraft mc) {
        if (dragTarget != null) {
            return true;
        }
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || mc.screen != null) {
            return false;
        }
        if (!DominationClientState.active() || DownedClientState.selfDowned()) {
            return false;
        }
        // F 键救援优先于拖动；右键没按住就不抢
        if (MatchKeyBindings.REVIVE.isDown() || !mc.options.keyUse.isDown()) {
            return false;
        }
        return DownedClientState.nearestDownedTeammate(mc, INTERACT_RANGE) != null;
    }

    public static boolean isReviving() {
        return reviveTarget != null;
    }

    public static boolean isDragging() {
        return dragTarget != null;
    }

    @Nullable
    public static UUID reviveTarget() {
        return reviveTarget;
    }

    @Nullable
    public static UUID dragTarget() {
        return dragTarget;
    }

    /** 清空输入状态并通知服务端松开（切界面 / 倒地 / 离开对局 / 断线重建时调用）。 */
    public static void reset(Minecraft mc) {
        if (reviveTarget != null) {
            send(mc, ServerboundDownedActionPacket.ACTION_REVIVE, false, reviveTarget);
        }
        if (dragTarget != null) {
            send(mc, ServerboundDownedActionPacket.ACTION_DRAG, false, dragTarget);
        }
        reviveTarget = null;
        dragTarget = null;
        if (struggling) {
            struggling = false;
            LocalPlayer p = mc.player;
            if (p != null) {
                send(mc, ServerboundDownedActionPacket.ACTION_STRUGGLE, false, p.getUUID());
            }
        }
        prevAttackDown = false;
    }

    /** 每客户端 tick 调用（在 DownedClientState 之后）。 */
    public static void tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || !DominationClientState.active()) {
            reset(mc);
            return;
        }
        if (DownedClientState.selfDowned()) {
            // 倒地状态：只处理「空格加速挣扎」与「左键呼救」，不处理救援/拖动
            if (reviveTarget != null) {
                send(mc, ServerboundDownedActionPacket.ACTION_REVIVE, false, reviveTarget);
                reviveTarget = null;
            }
            if (dragTarget != null) {
                send(mc, ServerboundDownedActionPacket.ACTION_DRAG, false, dragTarget);
                dragTarget = null;
            }
            tickCounter++;
            tickSelfDowned(mc, p);
            return;
        }
        if (struggling) {
            struggling = false;
            send(mc, ServerboundDownedActionPacket.ACTION_STRUGGLE, false, p.getUUID());
        }
        prevAttackDown = false;
        if (mc.screen != null) {
            reset(mc);
            return;
        }
        tickCounter++;
        DownedClientState.View target = DownedClientState.nearestDownedTeammate(mc, INTERACT_RANGE);
        boolean wantRevive = target != null && isDown(MatchKeyBindings.REVIVE, mc);
        boolean wantDrag = target != null && !wantRevive && isDown(mc.options.keyUse, mc);
        UUID nextRevive = wantRevive ? target.id() : null;
        UUID nextDrag = wantDrag ? target.id() : null;
        apply(mc, ServerboundDownedActionPacket.ACTION_REVIVE, reviveTarget, nextRevive);
        apply(mc, ServerboundDownedActionPacket.ACTION_DRAG, dragTarget, nextDrag);
    }

    /** 倒地时的自输入：按住空格加速流逝（心跳包）、单击左键呼救。 */
    private static void tickSelfDowned(Minecraft mc, LocalPlayer p) {
        boolean screen = mc.screen != null;
        // 按住空格：发送挣扎保持包（每 RESEND_TICKS 重发心跳）
        boolean wantStruggle = !screen && mc.options.keyJump.isDown();
        if (wantStruggle != struggling) {
            struggling = wantStruggle;
            send(mc, ServerboundDownedActionPacket.ACTION_STRUGGLE, wantStruggle, p.getUUID());
        } else if (struggling && tickCounter % RESEND_TICKS == 0) {
            send(mc, ServerboundDownedActionPacket.ACTION_STRUGGLE, true, p.getUUID());
        }
        // 单击左键呼救（按下沿；服务端 5 秒冷却）
        boolean attackDown = !screen && mc.options.keyAttack.isDown();
        if (attackDown && !prevAttackDown) {
            send(mc, ServerboundDownedActionPacket.ACTION_CALL, true, p.getUUID());
        }
        prevAttackDown = attackDown;
    }

    private static boolean isDown(KeyMapping key, Minecraft mc) {
        return key.isDown();
    }

    private static void apply(Minecraft mc, int action, @Nullable UUID current, @Nullable UUID next) {
        boolean revive = action == ServerboundDownedActionPacket.ACTION_REVIVE;
        if (Objects.equals(current, next)) {
            if (next != null && tickCounter % RESEND_TICKS == 0) {
                send(mc, action, true, next);
            }
            return;
        }
        if (current != null) {
            send(mc, action, false, current);
        }
        if (next != null) {
            send(mc, action, true, next);
        }
        if (revive) {
            reviveTarget = next;
        } else {
            dragTarget = next;
        }
    }

    private static void send(Minecraft mc, int action, boolean active, UUID target) {
        if (mc.getConnection() == null) {
            return;
        }
        PacketDistributor.sendToServer(new ServerboundDownedActionPacket(action, active, target));
    }
}
