package com.classfront.classfrontmod.match;

import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

/**
 * 对局阶段。BlockFront 用 {@code Stage} + {@code StageChain} 两套抽象，这里压成一个
 * 「进/出/每 ST/是否结束/下一个是谁」的小状态机 —— 阶段只有三个，没必要上链式框架。
 *
 * <p><b>{@link #tick} 的单位是 ST（1 ST = 21 服务端 tick ≈ 1.05 秒）</b>：节流在
 * {@link DominationGameMode#tick} 里做，阶段自己只管「一次 ST 该做什么」。</p>
 */
public abstract class MatchStage {

    public static final String ID_NONE = "none";
    public static final String ID_WARMUP = "warmup";
    public static final String ID_GAME = "game";
    public static final String ID_POST = "post";

    /** 阶段标识，会同步给客户端（HUD 计时器样式/是否计分都看它）。 */
    public abstract String id();

    public void onEnter(DominationGameMode mode, ServerLevel level) {
    }

    /** 离开本阶段时调用（在切到下一阶段之前）。 */
    public void onExit(DominationGameMode mode, ServerLevel level) {
    }

    public void tick(DominationGameMode mode, ServerLevel level) {
    }

    public abstract boolean isFinished(DominationGameMode mode, ServerLevel level);

    /** null = 对局结束。 */
    @Nullable
    public MatchStage next(DominationGameMode mode) {
        return null;
    }

    @Nullable
    public MatchTimer timer() {
        return null;
    }

    /** 本阶段是否在跑占领/计分。 */
    public boolean scoring() {
        return false;
    }

    /** 倒计时文本（没有计时器的阶段返回 null）。 */
    @Nullable
    public String timerText() {
        MatchTimer t = timer();
        return t == null ? null : t.text();
    }
}
