package com.classfront.classfrontmod.match;

import net.minecraft.server.level.ServerLevel;

/**
 * 热身阶段（名义 30 秒）。
 *
 * <p><b>时长单位是 ST</b>：30 ST ≈ <b>实际 31.5 秒</b>（1 ST = 21 服务端 tick ≈ 1.05 秒）。</p>
 *
 * <p>进入时把所有人送回己方出生点、清空占领点归属、播热身音乐；结束时补齐双方 AI 并开打。</p>
 */
public final class WarmupStage extends MatchStage {

    /** 名义秒数 → 内部直接当 ST 用。 */
    public static final int DURATION_SECONDS = 30;

    private final MatchTimer timer = new MatchTimer(0, DURATION_SECONDS, MatchTimer.secondsToSt(10));

    @Override
    public String id() {
        return ID_WARMUP;
    }

    @Override
    public void onEnter(DominationGameMode mode, ServerLevel level) {
        mode.resetPoints();
        mode.players().teams().forEach(t -> t.setStat(MatchStats.SCORE, 0));
        mode.players().reset();
        mode.clearIntroFlags();
        java.util.List<net.minecraft.server.level.ServerPlayer> players = new java.util.ArrayList<>(level.players());
        for (var player : players) {
            mode.players().ensureAssigned(player);
        }
        // 先下发过场运镜：preparePlayer 可能顺带触发兵种选择屏，客户端收到后会把它推迟到过场结束
        for (var player : players) {
            mode.sendWarmupCinematic(player);
        }
        for (var player : players) {
            // 冒险模式 + 满血 + 清效果 + 发武器 + 送回出生点
            mode.preparePlayer(player);
            // 热身音乐 + 战前动员语音/字幕（与过场运镜同时开始）
            mode.playIntro(player);
        }
    }

    @Override
    public void onExit(DominationGameMode mode, ServerLevel level) {
        // 热身结束：收掉还在播放的过场运镜（相机立刻交还玩家）
        mode.stopWarmupCinematic(level);
        // 开球清场：热身期玩家会乱跑乱丢东西，这里把人拉回出生点、重发装备、清掉落物
        mode.kickoff(level);
        // 补齐双方 AI：这一步之后点位的争夺才真正开始
        mode.spawnInitialBots(level);
    }

    @Override
    public void tick(DominationGameMode mode, ServerLevel level) {
        timer.tick();
        // 热身期间进服的新玩家也要被发到出生点并听到热身音乐。
        // 本方法每 ST（≈1.05 秒）才跑一次，所以直接每次都扫，不用再做秒级取模
        // （playIntro 内部按 UUID 去重，重复调用没有副作用）。
        for (var player : level.players()) {
            if (mode.players().getTeam(player.getUUID()) == null) {
                mode.players().ensureAssigned(player);
                mode.sendWarmupCinematic(player);
                mode.preparePlayer(player);
            }
            mode.playIntro(player);
        }
    }

    @Override
    public boolean isFinished(DominationGameMode mode, ServerLevel level) {
        return timer.hasElapsed();
    }

    @Override
    public MatchStage next(DominationGameMode mode) {
        return new GameStage();
    }

    @Override
    public MatchTimer timer() {
        return timer;
    }
}
