package com.classfront.classfrontmod.item;

/**
 * 投掷物标记接口（空接口），对应 BlockFront 的 {@code vg}。
 *
 * <p>HUD 与 {@link com.classfront.classfrontmod.match.loadout.Loadout} 的分派逻辑都靠它识别
 * 「这是个投掷物」—— 比 {@code instanceof GrenadeItem} 宽松：将来加别的投掷物
 * （比如信号弹）不用改判定。</p>
 *
 * <p>⚠ 接口是空的，靠 {@code instanceof} 生效，别指望它提供方法。</p>
 */
public interface ThrowableMarker {
}
