package com.classfront.classfrontmod.entity.bot;

/**
 * Bot 的兵种（对应 BlockFront 的 {@code ue} 简化版）。
 *
 * <p>现在只分两类，因为只有这两类在当前玩法里有实际差异：</p>
 * <ul>
 *   <li>{@link #RIFLEMAN} —— 纯战斗，行为就是推进 + 交火。</li>
 *   <li>{@link #MEDIC} —— 战斗之外多一条 {@link BotHealAllyGoal}：脱战时会去给同队伤员补血。</li>
 * </ul>
 *
 * <p>兵种随实体数据同步（客户端能据此画不同的名牌/图标），并写进 NBT。</p>
 */
public enum BotClass {

    RIFLEMAN(0, false),
    MEDIC(1, true);

    private final int id;
    private final boolean medic;

    BotClass(int id, boolean medic) {
        this.id = id;
        this.medic = medic;
    }

    public int id() {
        return id;
    }

    /** 会不会治疗队友（医疗兵）。 */
    public boolean medic() {
        return medic;
    }

    public static BotClass byId(int id) {
        for (BotClass value : values()) {
            if (value.id == id) {
                return value;
            }
        }
        return RIFLEMAN;
    }
}
