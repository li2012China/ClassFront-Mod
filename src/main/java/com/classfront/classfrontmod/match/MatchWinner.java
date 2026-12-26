package com.classfront.classfrontmod.match;

import javax.annotation.Nullable;

/**
 * 胜负结果。BlockFront 用 {@code ql} 包一层，多出的字段是「结束原因/成就」，
 * 我们这里只需要胜者是谁。
 */
public record MatchWinner(MatchTeam team) {

    @Nullable
    public static MatchWinner of(@Nullable MatchTeam team) {
        return team == null ? null : new MatchWinner(team);
    }
}
