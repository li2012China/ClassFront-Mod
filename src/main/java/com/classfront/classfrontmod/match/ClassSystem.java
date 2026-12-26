package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.match.loadout.SoldierClass;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Set;

/**
 * 「模式支持兵种系统」的接口，对应 BlockFront 的 {@code rX}。
 *
 * <p>三道门：模式实现本接口 → {@link #isClassAllowed(SoldierClass)} 允许该兵种 →
 * {@link #changeClass} 真正换装。任一不过都不生效（服务端收到换兵种包时按顺序判）。</p>
 */
public interface ClassSystem {

    /** 该兵种在本模式里是否可选。 */
    boolean isClassAllowed(SoldierClass cls);

    /** 被锁（不显示在列表里）的兵种集合；门槛/模式限制走这里。 */
    Set<SoldierClass> lockedClasses();

    /**
     * 每队该兵种的人数上限。
     *
     * @return 上限；{@code -1}（或任意 {@code < 0}）表示不限
     */
    int classLimit(SoldierClass cls);

    /**
     * 真正换装：清旧套装 → 发新套装。
     *
     * @param index 等级模板下标（目前恒为 0）
     */
    void changeClass(ServerPlayer player, ServerLevel level, SoldierClass cls, int index);
}
