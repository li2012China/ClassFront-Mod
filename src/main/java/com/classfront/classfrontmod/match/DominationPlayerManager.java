package com.classfront.classfrontmod.match;

import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 队伍与玩家归属管理，对应 BlockFront 的 {@code sM}。
 *
 * <p>两件事：把进服的人分到人少的那一队（保持人数平衡），以及判定胜负与个人统计。</p>
 */
public final class DominationPlayerManager {

    private final Map<String, MatchTeam> teams = new LinkedHashMap<>();
    private final Map<UUID, String> playerTeams = new HashMap<>();
    private final Map<UUID, Map<String, Integer>> playerStats = new HashMap<>();

    public DominationPlayerManager() {
        teams.put(MatchTeam.TEAM_A, MatchTeam.teamA());
        teams.put(MatchTeam.TEAM_B, MatchTeam.teamB());
    }

    // ---------------------------------------------------------------- 队伍

    public Collection<MatchTeam> teams() {
        return teams.values();
    }

    @Nullable
    public MatchTeam getTeam(String name) {
        return name == null ? null : teams.get(name);
    }

    @Nullable
    public MatchTeam getTeam(@Nullable UUID player) {
        if (player == null) {
            return null;
        }
        return teams.get(playerTeams.get(player));
    }

    public MatchTeam teamA() {
        return teams.get(MatchTeam.TEAM_A);
    }

    public MatchTeam teamB() {
        return teams.get(MatchTeam.TEAM_B);
    }

    /** 队伍当前人数。 */
    public int size(String teamName) {
        int n = 0;
        for (String s : playerTeams.values()) {
            if (s.equals(teamName)) {
                n++;
            }
        }
        return n;
    }

    /** 分到人少的一队（同人数固定进 A 队，保证开图第一人不会随机）。 */
    public MatchTeam ensureAssigned(ServerPlayer player) {
        MatchTeam existing = getTeam(player.getUUID());
        if (existing != null) {
            return existing;
        }
        MatchTeam target = size(MatchTeam.TEAM_A) <= size(MatchTeam.TEAM_B) ? teamA() : teamB();
        playerTeams.put(player.getUUID(), target.getName());
        return target;
    }

    public void setTeam(UUID player, String teamName) {
        playerTeams.put(player, teamName);
    }

    /** 玩家 → 队伍名 的全表（只读用途：统计各兵种人数）。 */
    public java.util.Set<Map.Entry<UUID, String>> teamEntries() {
        return playerTeams.entrySet();
    }

    public void removePlayer(UUID player) {
        playerTeams.remove(player);
        playerStats.remove(player);
    }

    public void reset() {
        playerTeams.clear();
        playerStats.clear();
        for (MatchTeam t : teams.values()) {
            t.resetStats();
        }
    }

    /** 比赛进行中禁止换队：任一方分数超过上限 75% 之后锁死。 */
    public boolean canSwitchTeams(int scoreLimit) {
        for (MatchTeam t : teams.values()) {
            if (t.getStat(MatchStats.SCORE) > scoreLimit * 0.75D) {
                return false;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- 统计

    public void addScore(MatchTeam team, int delta) {
        team.addStat(MatchStats.SCORE, delta);
    }

    public void addPlayerStat(UUID player, String key, int delta) {
        playerStats.computeIfAbsent(player, k -> new HashMap<>()).merge(key, delta, Integer::sum);
    }

    public int getPlayerStat(UUID player, String key) {
        Map<String, Integer> map = playerStats.get(player);
        return map == null ? 0 : map.getOrDefault(key, 0);
    }

    public void setPlayerStat(UUID player, String key, int value) {
        playerStats.computeIfAbsent(player, k -> new HashMap<>()).put(key, value);
    }

    /** 清掉一项玩家统计（换队时用它把已选兵种抹掉）。 */
    public void clearPlayerStat(UUID player, String key) {
        Map<String, Integer> map = playerStats.get(player);
        if (map != null) {
            map.remove(key);
        }
    }

    /**
     * 挑出「本局击杀最多的那把枪」的 gunId。
     *
     * <p>遍历该玩家的 {@code gunkill:<gunId>} 统计，先比击杀数、击杀相同再比
     * {@code gunuse:<gunId>} 使用次数（开枪多但没杀的枪不优先）。没有任何击杀记录时返回空串，
     * 让调用方退回当前主手武器。</p>
     */
    public String bestKillGun(UUID player) {
        Map<String, Integer> map = playerStats.get(player);
        if (map == null) {
            return "";
        }
        String best = "";
        int bestKills = -1;
        int bestUse = -1;
        for (Map.Entry<String, Integer> e : map.entrySet()) {
            String key = e.getKey();
            if (!key.startsWith(MatchStats.GUN_KILL_PREFIX)) {
                continue;
            }
            String gunId = key.substring(MatchStats.GUN_KILL_PREFIX.length());
            int kills = e.getValue();
            int use = map.getOrDefault(MatchStats.GUN_USE_PREFIX + gunId, 0);
            if (kills > bestKills || (kills == bestKills && use > bestUse)) {
                best = gunId;
                bestKills = kills;
                bestUse = use;
            }
        }
        return best;
    }

    /** 已在册的玩家 UUID（用于每 tick 递减冷却，避免遍历到不存在的条目）。 */
    public java.util.Set<UUID> knownPlayers() {
        return playerTeams.keySet();
    }

    // ---------------------------------------------------------------- 胜负

    /**
     * 判定胜负。
     *
     * <p>两种胜利：先到「点数 × 100」分，或者时间耗尽时分数高者胜。
     * 结算阶段必须传 {@code timer = null}，否则时间已耗尽而分数相同时会返回 null 导致不结算。</p>
     */
    @Nullable
    public MatchWinner checkWinner(int scoreLimit, @Nullable MatchTimer timer) {
        MatchTeam teamA = teamA();
        MatchTeam teamB = teamB();
        if (teamB.getStat(MatchStats.SCORE) >= scoreLimit) {
            return new MatchWinner(teamB);
        }
        if (teamA.getStat(MatchStats.SCORE) >= scoreLimit) {
            return new MatchWinner(teamA);
        }
        if (timer != null && !timer.hasElapsed()) {
            return null;
        }
        // 平局判给阵营A（只有严格大于才给 B）
        return new MatchWinner(teamB.getStat(MatchStats.SCORE) > teamA.getStat(MatchStats.SCORE) ? teamB : teamA);
    }

    /** 双方总分的 [A, B] 快照，供网络包与 HUD 使用。 */
    public List<Integer> scores() {
        List<Integer> out = new ArrayList<>(2);
        out.add(teamA().getStat(MatchStats.SCORE));
        out.add(teamB().getStat(MatchStats.SCORE));
        return out;
    }
}
