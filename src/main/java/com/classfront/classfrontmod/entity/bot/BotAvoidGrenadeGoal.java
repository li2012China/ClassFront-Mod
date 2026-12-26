package com.classfront.classfrontmod.entity.bot;

import com.classfront.classfrontmod.entity.RecruitEntity;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.projectile.AbstractHurtingProjectile;
import org.jetbrains.annotations.NotNull;

/**
 * 躲手雷 / 危险投射物（BlockFront 的 {@code nP}，半径 8 格）。
 *
 * <p><b>现状说明</b>：本模组目前还没有手雷实体，所以这条 Goal 现在覆盖的是
 * 「点燃的 TNT + 敌方伤害性投射物（火球之类）」。等手雷做出来，只要在
 * {@link #isDanger} 里加一行 {@code instanceof 你的手雷} 就接上了 —— 接口先留好。</p>
 *
 * <p>照 BF 的两个判定：手雷要 {@code tickCount >= 10} 才算数（刚扔出来不用反应），
 * 且必须看得见（看不见就没得躲）。</p>
 */
public class BotAvoidGrenadeGoal extends BotAvoidGoal<Entity> {

    public BotAvoidGrenadeGoal(@NotNull RecruitEntity bot, float radius) {
        super(bot, radius);
    }

    @NotNull
    @Override
    protected Class<Entity> dangerClass() {
        return Entity.class;
    }

    @Override
    protected boolean isDanger(@NotNull Entity entity) {
        if (entity.tickCount < 10 || !bot.customLineOfSight(entity)) {
            return false;
        }
        if (entity instanceof PrimedTnt) {
            return true;
        }
        // 火球等伤害性投射物一律躲
        if (entity instanceof AbstractHurtingProjectile) {
            return true;
        }
        // 将来加了手雷就在这里加一行：if (entity instanceof 你的手雷) return true;
        return false;
    }

    @Override
    public void start() {
        super.start();
        // 发现手雷/危险 → 喊一声（FRAG/FIRE 类；本模组目前只覆盖 TNT/火球，留好接口）
        bot.onGrenadeSpotted();
        if (bot.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.CLOUD,
                    bot.getX(), bot.getY() + 1.2D, bot.getZ(), 5, 0.2D, 0.2D, 0.2D, 0.0D);
        }
    }
}
