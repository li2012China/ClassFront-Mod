package com.classfront.classfrontmod.match.loadout;

import org.jetbrains.annotations.Nullable;

/**
 * 玩家兵种，对应 BlockFront 的 {@code ue}。
 *
 * <p><b>按阵营分表</b>：TeamA / TeamB 各有自己的一套配装（武器不同，手感也不同），
 * 用 {@link #loadout(boolean)} 取，{@code true} = TeamA。</p>
 *
 * <p>每个兵种目前只有一个等级模板（{@code index = 0}）；包与 NBT 里仍然带着
 * {@code classIndex}，以后扩展多级模板不用改协议。</p>
 */
public enum SoldierClass {

    /** 步枪兵：万金油，半自动步枪 + 手枪，中等护甲。 */
    RIFLEMAN(0, "rifleman", -1),
    /** 医疗兵：冲锋枪/卡宾枪，跑得快一点（轻甲），负责拉近战线。 */
    MEDIC(1, "medic", 3),
    /** 突击兵：全自动，护甲最厚，正面推进用。 */
    ASSAULT(2, "assault", 4),
    /** 狙击手：栓动步枪，轻装，每队限额（默认 2）。 */
    SNIPER(3, "sniper", 2);

    private final int id;
    private final String key;
    /** 每队限额；{@code -1} = 不限。 */
    private final int defaultLimit;

    SoldierClass(int id, String key, int defaultLimit) {
        this.id = id;
        this.key = key;
        this.defaultLimit = defaultLimit;
    }

    public int id() {
        return id;
    }

    /** 默认每队限额；{@code -1} 表示不限。 */
    public int defaultLimit() {
        return defaultLimit;
    }

    public String langName() {
        return "classfrontmod.class." + key + ".name";
    }

    public String langDesc() {
        return "classfrontmod.class." + key + ".desc";
    }

    /**
     * @param teamA {@code true} = TeamA，{@code false} = TeamB
     *
     * <p><b>阵营差异体现在枪与护甲上</b>：同一兵种在两阵营拿到不同的枪；护甲则由
     * {@link ClassLoadout#build} 按队伍发一整套（TeamA 西装 / TeamB 蓝白校服）。
     * 投掷物两阵营一致。</p>
     */
    public ClassLoadout loadout(boolean teamA) {
        return switch (this) {
            // TeamA：美系
            case RIFLEMAN -> teamA ? new ClassLoadout("gun_m1_garand", "gun_colt",
                    spec("grenade_frag", 2), spec("grenade_smoke", 1))
                    : new ClassLoadout("gun_gewehr_43", "gun_luger",
                    spec("grenade_frag", 2), spec("grenade_smoke", 1));
            case MEDIC -> teamA ? new ClassLoadout("gun_m1_carbine", "gun_colt",
                    spec("medical_bag", 2), spec("grenade_smoke", 1))
                    : new ClassLoadout("gun_mp40", "gun_luger",
                    spec("medical_bag", 2), spec("grenade_smoke", 1));
            case ASSAULT -> teamA ? new ClassLoadout("gun_m1a1_thompson", "gun_colt",
                    spec("grenade_frag", 2), spec("grenade_fire", 1))
                    : new ClassLoadout("gun_stg44", "gun_luger",
                    spec("grenade_frag", 2), spec("grenade_fire", 1));
            case SNIPER -> teamA ? new ClassLoadout("gun_springfield", "gun_colt",
                    spec("grenade_smoke", 1), spec("grenade_decoy", 1))
                    : new ClassLoadout("gun_kar98k", "gun_luger",
                    spec("grenade_smoke", 1), spec("grenade_decoy", 1));
        };
    }

    private static ClassLoadout.ThrowableSpec spec(String item, int count) {
        return new ClassLoadout.ThrowableSpec(item, count);
    }

    public static final int COUNT = values().length;

    @Nullable
    public static SoldierClass byId(int id) {
        for (SoldierClass c : values()) {
            if (c.id == id) {
                return c;
            }
        }
        return null;
    }
}
