package com.classfront.classfrontmod.match;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * 「模式允许局内换队」的开关接口，对应 BlockFront 的 {@code sm}。
 *
 * <p><b>只有实现了本接口的模式，暂停菜单才会出现「切换队伍」按钮</b> —— 这是换队功能的
 * 开关，不是配置项。</p>
 *
 * <p>三件事：能不能换（条件）／怎么换（执行）／换完多久不能再换（冷却）。</p>
 */
public interface TeamSwitchable {

    /**
     * 能不能换队。
     *
     * @return {@code null} = 允许；非 {@code null} = 禁止，返回值是给玩家看的错误文案
     */
    @Nullable
    Component canSwitchTeam(ServerPlayer player);

    /** 执行换队（调用方已确认 {@link #canSwitchTeam} 与冷却都通过）。 */
    void switchTeam(ServerLevel level, ServerPlayer player);

    /** 换队后的冷却（服务端 tick）。BlockFront 征服是 2400 tick = 2 分钟。 */
    int switchTeamCooldownTicks();
}
