package com.classfront.classfrontmod.match;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 对局里的一支队伍（阵营A / 阵营B）。
 *
 * <p>配色沿用 BlockFront 征服模式的实测值：阵营A 橄榄绿、阵营B 暗红，各自再带一个
 * 「亮色」用于暗背景上的文字（记分条上的数字、通知标题）。</p>
 */
public final class MatchTeam {

    public static final String TEAM_A = "TeamA";
    public static final String TEAM_B = "TeamB";

    private final String name;
    private final int color;      // 主色（分数条填充、区域染环）
    private final int textColor;  // 亮色（文字）
    private final int maxPlayers;

    private final List<BlockPos> spawns = new ArrayList<>();
    private final Map<String, Integer> stats = new HashMap<>();

    public MatchTeam(String name, int color, int textColor, int maxPlayers) {
        this.name = name;
        this.color = color;
        this.textColor = textColor;
        this.maxPlayers = maxPlayers;
    }

    public static MatchTeam teamA() {
        return new MatchTeam(TEAM_A, 0x7C8608, 0xE5ECDC, 8);
    }

    public static MatchTeam teamB() {
        return new MatchTeam(TEAM_B, 0x7E3A31, 0xE4D3D4, 8);
    }

    public String getName() {
        return name;
    }

    public int getColor() {
        return color;
    }

    public int getTextColor() {
        return textColor;
    }

    public int getMaxPlayers() {
        return maxPlayers;
    }

    public boolean isTeamA() {
        return TEAM_A.equals(name);
    }

    public boolean isTeamB() {
        return TEAM_B.equals(name);
    }

    /** 队伍显示名（本地化）。 */
    public Component display() {
        return Component.translatable("classfrontmod.match.team." + name.toLowerCase());
    }

    /** 敌方队伍名。 */
    public String enemyName() {
        return isTeamA() ? TEAM_B : TEAM_A;
    }

    // ---------------------------------------------------------------- 出生点

    public List<BlockPos> getSpawns() {
        return spawns;
    }

    public void addSpawn(BlockPos pos) {
        spawns.add(pos.immutable());
    }

    public void clearSpawns() {
        spawns.clear();
    }

    /** 出发坐标：没有配置出生点时返回 null（调用方自行兜底）。 */
    public BlockPos randomSpawn(RandomSource random) {
        if (spawns.isEmpty()) {
            return null;
        }
        return spawns.get(random.nextInt(spawns.size()));
    }

    /** 所有出生点的几何中心，用于小地图/航点（我们只做世界内提示，保留给以后用）。 */
    public BlockPos spawnCenter() {
        if (spawns.isEmpty()) {
            return null;
        }
        long x = 0, y = 0, z = 0;
        for (BlockPos p : spawns) {
            x += p.getX();
            y += p.getY();
            z += p.getZ();
        }
        int n = spawns.size();
        return new BlockPos((int) (x / n), (int) (y / n), (int) (z / n));
    }

    // ---------------------------------------------------------------- 统计

    public int getStat(String key) {
        return stats.getOrDefault(key, 0);
    }

    public void setStat(String key, int value) {
        stats.put(key, value);
    }

    public void addStat(String key, int delta) {
        stats.merge(key, delta, Integer::sum);
    }

    public void resetStats() {
        stats.clear();
    }

    public Map<String, Integer> statsView() {
        return stats;
    }
}
