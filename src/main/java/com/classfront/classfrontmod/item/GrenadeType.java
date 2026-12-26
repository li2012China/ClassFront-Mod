package com.classfront.classfrontmod.item;

/**
 * 投掷物类型枚举，对应 BlockFront 的 {@code vt$a}。
 *
 * <p><b>顺序即物品栏顺序</b>（ordinal 小 → 靠前），不要随意调整枚举值的先后 ——
 * {@link com.classfront.classfrontmod.match.loadout.Loadout#sortedThrowables()}
 * 就是按 ordinal 排序后依次填进热键栏 3..6 的。</p>
 */
public enum GrenadeType {

    /** 破片手雷。 */
    FRAG,
    /** 烟雾弹（遮蔽视野）。 */
    SMOKE,
    /** 燃烧瓶 / 火焰手雷。 */
    FIRE,
    /** 诱饵弹（制造假枪声，骗敌人露头）。 */
    DECOY,
    /** 闪光弹。 */
    FLASH,
    /** 医疗绷带 —— 扔在地上生效，奶周围队友。 */
    MEDICAL_BAG,
    /** 弹药箱 —— 扔在地上生效，补满范围内所有人的弹药。 */
    AMMO_BOX,
    /** 地雷 —— 落地布设，敌人靠近才炸。 */
    LANDMINE;

    /** 该类型是否能「拉栓烹饪」（绷带/弹药箱/地雷是直接扔的装备，不能捏）。 */
    public boolean cookable() {
        return this == FRAG || this == SMOKE || this == FIRE || this == DECOY || this == FLASH;
    }
}
