package com.classfront.classfrontmod.entity.bot;

import com.classfront.classfrontmod.entity.RecruitEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import org.jetbrains.annotations.NotNull;

/**
 * Bot 的 Goal 基类（BlockFront 的 {@code nQ}）：只为省掉每个 Goal 都写一遍的 {@code bot} 字段。
 */
public abstract class BotGoalBase extends Goal {

    @NotNull
    protected final RecruitEntity bot;

    protected BotGoalBase(@NotNull RecruitEntity bot) {
        this.bot = bot;
    }

    @NotNull
    public final RecruitEntity bot() {
        return bot;
    }

    @Override
    public boolean canUse() {
        return false;
    }
}
