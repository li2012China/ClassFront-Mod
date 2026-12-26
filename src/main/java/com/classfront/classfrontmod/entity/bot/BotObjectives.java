package com.classfront.classfrontmod.entity.bot;

import com.classfront.classfrontmod.entity.RecruitEntity;
import com.classfront.classfrontmod.match.MatchTeam;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * 模式喂给 Bot 的扩展点（BlockFront 的 {@code rU}）。
 *
 * <p>一个模式只要 {@code implements BotObjectives}，Bot 就自动知道「该生几个、去哪、
 * 能不能占点、死了怎么补」—— 生成与行为代码完全不用关心具体模式是什么。</p>
 *
 * <p>这就是 BF 的实现方式：{@code sJ}（征服）实现 {@code rU}，
 * {@code pZ.a(...)} 生成时回调 {@code rU.a(bot, level)}，
 * {@code nU}（推进 Goal）每次问 {@code rU.a(bot)} 要目标点。</p>
 */
public interface BotObjectives {

    /** 生成/补齐双方 Bot。由 {@code WarmupStage#onExit} 之类的时机调用。 */
    void spawnBots(@NotNull ServerLevel level);

    /** 单个 Bot 生成完成后的回调（发装备、记名册都在这里）。 */
    void onBotSpawned(@NotNull RecruitEntity bot, @NotNull Level level);

    /** 这个 Bot 此刻该往哪走（目标点）；null = 没有目标，随便逛。 */
    @Nullable
    BlockPos objectiveFor(@NotNull RecruitEntity bot);

    /** 每队维持多少 Bot。 */
    int botsPerTeam(@NotNull MatchTeam team);

    /** 这个 Bot 能不能参与占领据点（BF 用来隔离「人机能否占点」）。 */
    boolean canBotCapture(@NotNull RecruitEntity bot);

    /** Bot 阵亡：补员 + 计分。 */
    void onBotKilled(@NotNull RecruitEntity bot, @NotNull DamageSource source);
}
