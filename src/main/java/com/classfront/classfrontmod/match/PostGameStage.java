package com.classfront.classfrontmod.match;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * 结算阶段（名义 20 秒 ≈ 实际 21 秒）。宣布胜者、播结算音乐，然后整场结束。
 *
 * <p>时长单位是 ST：20 ST ≈ 21 秒（1 ST = 21 服务端 tick ≈ 1.05 秒）。</p>
 *
 * <p>判定胜负时必须传 {@code timer = null}：否则时间已耗尽而两队同分时，
 * {@code checkWinner} 会因为「时间到了但没到上限」之外的分支返回 null，导致永远不结算。</p>
 */
public final class PostGameStage extends MatchStage {

    /** 名义秒数 → 内部直接当 ST 用。 */
    public static final int DURATION_SECONDS = 20;

    private final MatchTimer timer = new MatchTimer(0, DURATION_SECONDS, 0);
    private boolean announced;

    @Override
    public String id() {
        return ID_POST;
    }

    @Override
    public void onEnter(DominationGameMode mode, ServerLevel level) {
        MatchWinner winner = mode.players().checkWinner(mode.getScoreLimit(), null);
        announced = true;
        if (winner != null) {
            mode.broadcastBanner(level, "classfrontmod.match.victory", winner.team().getName(), 100);
            mode.playMusicToAll(level, MatchSounds.MUSIC_CONCLUDE.get());
        } else {
            mode.broadcastBanner(level, "classfrontmod.match.draw", null, 100);
        }
        // 给每名参战玩家发一份总结（锁视角、禁止操作、展示战绩 + 持枪人物）。
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator()) {
                continue;
            }
            DominationGameMode.MatchSummaryData data = mode.summaryFor(player);
            MatchNetwork.sendTo(player, new ClientboundMatchSummaryPacket(
                    data.gunId(), data.kills(), data.assists(), data.deaths(), data.score(), data.bullets()));
        }
    }

    @Override
    public void tick(DominationGameMode mode, ServerLevel level) {
        timer.tick();
    }

    @Override
    public boolean isFinished(DominationGameMode mode, ServerLevel level) {
        return announced && timer.hasElapsed();
    }

    @Override
    public MatchStage next(DominationGameMode mode) {
        return null;
    }

    @Override
    public MatchTimer timer() {
        return timer;
    }
}
