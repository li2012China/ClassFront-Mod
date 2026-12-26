package com.classfront.classfrontmod.match.voices;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * 喊话类型（BlockFront 的 {@code Callout}，对应 {@code qh} 枚举）。
 *
 * <p>共 10 种，全部走「队伍聊天」广播给同队；其中只有 {@link #FORWARD} 额外触发<b>战吼</b>
 * （全队加速 + 三层战吼音 + 友方 AI 错峰喊回来）。</p>
 *
 * <p>枚举顺序即径向轮上的排列顺序（从正上方顺时针），UI 层据此摆位。</p>
 */
public enum CalloutType {
    NO("no", "classfrontmod.callout.no", "否", false),
    FORWARD("forward", "classfrontmod.callout.forward", "前进", true),
    YES("yes", "classfrontmod.callout.yes", "是", false),
    ENEMY("enemy", "classfrontmod.callout.enemy", "敌", false),
    AMMO("ammo", "classfrontmod.callout.ammo", "弹", false),
    MEDIC("medic", "classfrontmod.callout.medic", "医", false),
    THANK_YOU("thank_you", "classfrontmod.callout.thank_you", "谢", false),
    GOOD_WORK("good_work", "classfrontmod.callout.good_work", "赞", false),
    RETREAT("retreat", "classfrontmod.callout.retreat", "退", false),
    SUPPRESS("suppress", "classfrontmod.callout.suppress", "压制", false);

    private final String id;
    private final String translationKey;
    private final String shortName;
    private final boolean warcry;

    CalloutType(@NotNull String id, @NotNull String translationKey, @NotNull String shortName, boolean warcry) {
        this.id = id;
        this.translationKey = translationKey;
        this.shortName = shortName;
        this.warcry = warcry;
    }

    /** 网络包 / 数据里用的短 id。 */
    public String id() {
        return id;
    }

    /** 队伍聊天与径向轮标签用的翻译键。 */
    public String translationKey() {
        return translationKey;
    }

    /** 径向轮上显示的简短中文标签（1~2 字）。 */
    public String shortName() {
        return shortName;
    }

    /** 是否为「前进」—— 触发战吼。 */
    public boolean triggersWarcry() {
        return warcry;
    }

    @Nullable
    public static CalloutType byId(@Nullable String id) {
        if (id == null) {
            return null;
        }
        for (CalloutType t : values()) {
            if (t.id.equals(id)) {
                return t;
            }
        }
        return null;
    }
}
