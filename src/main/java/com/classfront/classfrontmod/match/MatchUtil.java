package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.match.loadout.SoldierClass;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * 对局里的「冷却 / 兵种人数」工具，对应 BlockFront 的 {@code pZ}。
 *
 * <p>冷却一律按<b>服务端 tick</b> 存，由 {@code MatchManager#tick} 每 tick 递减。</p>
 */
public final class MatchUtil {

    private MatchUtil() {
    }

    /** 读某个玩家某条冷却的<b>剩余 tick</b>（0 = 可用）。 */
    public static int cooldown(DominationGameMode mode, UUID player, String key) {
        return mode.players().getPlayerStat(player, key);
    }

    /** 写冷却（剩余 tick）。 */
    public static void cooldown(DominationGameMode mode, UUID player, String key, int ticks) {
        mode.players().setPlayerStat(player, key, Math.max(0, ticks));
    }

    /**
     * 递减所有参战玩家的冷却。
     *
     * <p>直接遍历 playerStats 的键做递减，比维护一张「有冷却的人」的表简单，
     * 一局最多 20 来号人，开销可以忽略。</p>
     */
    public static void tickCooldowns(DominationGameMode mode, Collection<UUID> players, String key) {
        for (UUID uuid : players) {
            int left = mode.players().getPlayerStat(uuid, key);
            if (left > 0) {
                mode.players().setPlayerStat(uuid, key, left - 1);
            }
        }
    }

    /** 某队里选了某个兵种的人数（含 AI 以外的真人）。 */
    public static int classCount(DominationGameMode mode, SoldierClass cls, String teamName) {
        int n = 0;
        for (Map.Entry<UUID, String> e : mode.players().teamEntries()) {
            if (!teamName.equals(e.getValue())) {
                continue;
            }
            if (mode.players().getPlayerStat(e.getKey(), MatchStats.CLASS) == cls.id()) {
                n++;
            }
        }
        return n;
    }

    /** 某队每个兵种的人数快照，下标 = {@code SoldierClass#id()}。 */
    public static int[] classCounts(DominationGameMode mode, String teamName) {
        int[] out = new int[SoldierClass.COUNT];
        for (Map.Entry<UUID, String> e : mode.players().teamEntries()) {
            if (!teamName.equals(e.getValue())) {
                continue;
            }
            int cls = mode.players().getPlayerStat(e.getKey(), MatchStats.CLASS);
            if (cls >= 0 && cls < out.length) {
                out[cls]++;
            }
        }
        return out;
    }
}
