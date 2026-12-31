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

    private static final int DEFAULT_COLOR_A = 0x7C8608;
    private static final int DEFAULT_TEXT_A = 0xE5ECDC;
    private static final int DEFAULT_COLOR_B = 0x7E3A31;
    private static final int DEFAULT_TEXT_B = 0xE4D3D4;

    // ---- 可配置的阵营名 / 颜色（每存档，见 TeamSettingsManager；客户端由数据包同步） ----
    private static volatile String customNameA = "";
    private static volatile String customNameB = "";
    private static volatile int styleColorA = DEFAULT_COLOR_A;
    private static volatile int styleTextA = DEFAULT_TEXT_A;
    private static volatile int styleColorB = DEFAULT_COLOR_B;
    private static volatile int styleTextB = DEFAULT_TEXT_B;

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
        return new MatchTeam(TEAM_A, DEFAULT_COLOR_A, DEFAULT_TEXT_A, 8);
    }

    public static MatchTeam teamB() {
        return new MatchTeam(TEAM_B, DEFAULT_COLOR_B, DEFAULT_TEXT_B, 8);
    }

    /** 应用（服务端读盘 / 客户端收包）两个阵营的自定义名称与颜色；名称为空回退本地化默认名。 */
    public static void applyStyles(String nameA, int colorA, String nameB, int colorB) {
        customNameA = cleanName(nameA);
        customNameB = cleanName(nameB);
        styleColorA = colorA & 0xFFFFFF;
        styleColorB = colorB & 0xFFFFFF;
        styleTextA = lighten(styleColorA);
        styleTextB = lighten(styleColorB);
    }

    /** 恢复默认名称与颜色（退出存档时调用，避免串存档）。 */
    public static void resetStyles() {
        applyStyles("", DEFAULT_COLOR_A, "", DEFAULT_COLOR_B);
    }

    public static String customName(String teamName) {
        return TEAM_B.equals(teamName) ? customNameB : customNameA;
    }

    public static int customColor(String teamName) {
        return TEAM_B.equals(teamName) ? styleColorB : styleColorA;
    }

    private static String cleanName(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.replace('\n', ' ').replace('\r', ' ').trim();
        return s.length() > 16 ? s.substring(0, 16) : s;
    }

    /** 由主色推导暗底上的亮色文字：向白色混合约 72%。 */
    private static int lighten(int rgb) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        r = Math.round(r + (255 - r) * 0.72F);
        g = Math.round(g + (255 - g) * 0.72F);
        b = Math.round(b + (255 - b) * 0.72F);
        return (r << 16) | (g << 8) | b;
    }

    public String getName() {
        return name;
    }

    public int getColor() {
        if (isTeamA()) {
            return styleColorA;
        }
        if (isTeamB()) {
            return styleColorB;
        }
        return color;
    }

    public int getTextColor() {
        if (isTeamA()) {
            return styleTextA;
        }
        if (isTeamB()) {
            return styleTextB;
        }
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

    /** 队伍显示名：自定义名优先，否则本地化默认名。 */
    public Component display() {
        String custom = isTeamA() ? customNameA : (isTeamB() ? customNameB : "");
        if (custom != null && !custom.isEmpty()) {
            return Component.literal(custom);
        }
        return Component.translatable("classfrontmod.match.team." + name.toLowerCase());
    }

    /** 当前生效的显示名字符串（GUI 编辑框用）。 */
    public String displayString() {
        return display().getString();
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
