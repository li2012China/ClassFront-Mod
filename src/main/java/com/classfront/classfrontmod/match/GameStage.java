package com.classfront.classfrontmod.match;

import net.minecraft.server.level.ServerLevel;

/**
 * 正式对局（名义 20 分钟，或先到「点数 × 100」分立即结束）。
 *
 * <p><b>时间单位是 ST（阶段 tick ≈ 1.05 秒），不是服务端 tick</b>：
 * 名义 20 分钟 = {@value #DURATION_MINUTES} × 60 = <b>1200 ST ≈ 实际 21 分钟</b>。</p>
 *
 * <p>每个 ST：倒计时 −1 + 占领点推进 + 弹药点补给 + 每 4 ST 计分 + 悬念音乐 + 半程播报。</p>
 */
public final class GameStage extends MatchStage {

    /** 名义时长（分钟）→ 内部换算成 ST。 */
    public static final int DURATION_MINUTES = 20;

    private final MatchTimer timer = new MatchTimer(DURATION_MINUTES, 0);
    private boolean halfAnnounced;
    private boolean suspense1;
    private boolean suspense2;
    private boolean suspense3;

    @Override
    public String id() {
        return ID_GAME;
    }

    @Override
    public void onEnter(DominationGameMode mode, ServerLevel level) {
        mode.playMusicToAll(level, MatchSounds.MUSIC_START.get());
        mode.broadcastBanner(level, "classfrontmod.match.stage.start", null, 60);
    }

    @Override
    public void tick(DominationGameMode mode, ServerLevel level) {
        timer.tick();
        // 弹药点走服务端 tick（5 tick 一查），由 MatchManager#tick 驱动 —— 不在这里跑，
        // 否则会被阶段节流拖成 1 ST ≈ 1.05 秒一次，站上去半天没反应。
        mode.tickScoring(level);

        int limit = mode.getScoreLimit();
        int scoreA = mode.players().teamA().getStat(MatchStats.SCORE);
        int scoreB = mode.players().teamB().getStat(MatchStats.SCORE);
        int remain = timer.remainingTicks();

        // ★ 悬念音乐是双条件（比分接近上限 或 时间不多），只做比分条件在时间局里没有紧张感。
        //   剩余时间阈值写的是「秒」，用 secondsToSt 换算成 ST（remain 的单位是 ST）。
        if (!suspense1 && (scoreA >= limit - 60 || scoreB >= limit - 60 || remain <= MatchTimer.secondsToSt(120))) {
            suspense1 = true;
            mode.playMusicToAll(level, MatchSounds.MUSIC_SUSPENSE_ONE.get());
        }
        if (!suspense2 && (scoreA >= limit - 40 || scoreB >= limit - 40 || remain <= MatchTimer.secondsToSt(60))) {
            suspense2 = true;
            mode.playMusicToAll(level, MatchSounds.MUSIC_SUSPENSE_TWO.get());
        }
        if (!suspense3 && (scoreA >= limit - 20 || scoreB >= limit - 20 || remain <= MatchTimer.secondsToSt(30))) {
            suspense3 = true;
            mode.playMusicToAll(level, MatchSounds.MUSIC_SUSPENSE_THREE.get());
        }

        // 半程播报：谁先过半谁上横幅，只播一次
        if (!halfAnnounced) {
            int half = limit / 2;
            MatchTeam leading = scoreB >= half ? mode.players().teamB()
                    : (scoreA >= half ? mode.players().teamA() : null);
            if (leading != null) {
                halfAnnounced = true;
                mode.broadcastBanner(level, "classfrontmod.match.winning", leading.getName(), 80);
            }
        }
    }

    @Override
    public boolean isFinished(DominationGameMode mode, ServerLevel level) {
        return mode.players().checkWinner(mode.getScoreLimit(), timer) != null;
    }

    @Override
    public MatchStage next(DominationGameMode mode) {
        return new PostGameStage();
    }

    @Override
    public MatchTimer timer() {
        return timer;
    }

    @Override
    public boolean scoring() {
        return true;
    }
}
