package com.classfront.classfrontmod.client.match;

import com.classfront.classfrontmod.match.ClientboundOpenClassPacket;
import com.classfront.classfrontmod.match.MatchTeam;
import com.classfront.classfrontmod.match.loadout.SoldierClass;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.annotations.Nullable;

/**
 * 兵种选择屏 / 换队的客户端状态。
 *
 * <p>「什么时候该选兵种」由服务端说了算（{@link ClientboundOpenClassPacket}），客户端只负责
 * 记住最近一次的人数快照和本地换队冷却 —— 换队冷却的真值在服务端，这里只是为了让暂停菜单
 * 的按钮能立刻变灰，不用等一次网络往返。</p>
 */
public final class ClassSelectState {

    /** 换队冷却（tick）。必须与服务端 {@code DominationGameMode#switchTeamCooldownTicks} 一致。 */
    public static final int COOLDOWN_TICKS = 2400;

    private static int[] counts = new int[SoldierClass.COUNT];
    private static int current = -1;
    /** 本地换队冷却（tick），点下按钮的瞬间按服务端给的值开始倒数。 */
    private static int switchCooldown = 0;
    /** 过场运镜期间收到的「弹兵种屏」请求：先记下来，过场结束后再弹。 */
    @Nullable
    private static ClientboundOpenClassPacket pending;

    private ClassSelectState() {
    }

    /** 收到「弹兵种屏」包：存快照并开屏。 */
    public static void open(ClientboundOpenClassPacket packet) {
        pending = null;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        counts = packet.counts() == null ? new int[SoldierClass.COUNT] : packet.counts();
        current = packet.current();
        // 已经在兵种屏里就只刷新数据，别把玩家正在看的屏重置掉
        if (mc.screen instanceof ClassSelectScreen existing) {
            existing.refresh(counts, current);
            return;
        }
        // 别的界面（比如死亡界面之后的物品栏）打开时不抢焦点，避免打断操作
        if (mc.screen != null) {
            return;
        }
        MatchTeam team = packet.team() == 0 ? DominationClientState.teamA() : DominationClientState.teamB();
        mc.setScreen(new IngameClassSelectScreen(mc.screen, team, counts, current));
    }

    /** 推迟开屏（过场运镜播放中）：等过场结束再弹。 */
    public static void defer(ClientboundOpenClassPacket packet) {
        pending = packet;
    }

    /** 过场结束：如果之前有被推迟的兵种屏请求，现在弹出来。 */
    public static void openDeferred() {
        if (pending == null) {
            return;
        }
        ClientboundOpenClassPacket packet = pending;
        pending = null;
        if (DominationClientState.active()) {
            open(packet);
        }
    }

    /** 每客户端 tick 递减本地换队冷却。 */
    public static void clientTick() {
        if (switchCooldown > 0) {
            switchCooldown--;
        }
    }

    /** 点下「切换队伍」后开始本地倒计时（真值仍在服务端）。 */
    public static void markSwitched(int ticks) {
        switchCooldown = Math.max(switchCooldown, ticks);
    }

    public static boolean canSwitchTeam() {
        return switchCooldown <= 0;
    }

    public static int switchCooldownSeconds() {
        return (switchCooldown + 19) / 20;
    }

    public static int currentClass() {
        return current;
    }

    public static void reset() {
        counts = new int[SoldierClass.COUNT];
        current = -1;
        switchCooldown = 0;
        pending = null;
    }

    /** 关掉兵种屏（比如对局结束）。 */
    public static void closeIfOpen() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof ClassSelectScreen) {
            mc.setScreen((Screen) null);
        }
    }
}
