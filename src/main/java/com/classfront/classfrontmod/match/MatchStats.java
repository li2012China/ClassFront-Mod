package com.classfront.classfrontmod.match;

/**
 * 对局统计键。与 BlockFront 的 {@code uz} 一一对应，但这里只保留用得上的几个。
 *
 * <p>键名是字符串而不是枚举，因为同一个 Team 对象要同时装「队伍总分」和「某个玩家的
 * 个人分」，两者的容器类型一致会省掉一堆分支。</p>
 */
public final class MatchStats {
    /** 记分板上的总分，达到「点数 × 100」即获胜。 */
    public static final String SCORE = "score";
    public static final String KILLS = "kills";
    public static final String ASSISTS = "assists";
    public static final String DEATHS = "deaths";
    /** 完成占领的次数（计分板 OBJ 列）。 */
    public static final String CPOINTS = "cpoints";
    /** 本局打出的子弹总数（每开一枪 +1）。 */
    public static final String BULLETS = "bullets";
    /**
     * 每名玩家「每把枪的击杀数」键前缀：{@code GUN_KILL_PREFIX + gunId}。
     * 与 {@link #GUN_USE_PREFIX} 成对，用于总结屏挑出「击杀最多的那把枪」。
     */
    public static final String GUN_KILL_PREFIX = "gunkill:";
    /** 每名玩家「每把枪的射击次数」键前缀：{@code GUN_USE_PREFIX + gunId}。 */
    public static final String GUN_USE_PREFIX = "gunuse:";
    /** 0/1，保证每个玩家只播一次开局介绍音。 */
    public static final String PLAYED_INTRO = "playedIntro";

    // ---- 兵种 / 换队（对应 BlockFront 的 uz.i / uz.j / uz.y）----

    /** 已选兵种 id（{@code SoldierClass#id()}）；未选为 {@code -1}。 */
    public static final String CLASS = "class";
    /** 兵种等级模板下标（目前恒为 0）。 */
    public static final String CLASS_INDEX = "classIndex";
    /** 0/1：玩家是否<b>手动</b>选过兵种。未选过时开局自动弹一次选择屏，之后一律按 M 自己开。 */
    public static final String CLASS_PICKED = "classPicked";
    /** 换队冷却剩余 tick（0 = 可换）。 */
    public static final String TEAM_SWITCH_CD = "teamSwitch";
    /** 战吼（喊话 FORWARD）冷却剩余 tick（1200 = 60 秒）。 */
    public static final String WARCRY_CD = "warcryCd";

    private MatchStats() {
    }
}
