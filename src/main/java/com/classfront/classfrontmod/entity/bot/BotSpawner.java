package com.classfront.classfrontmod.entity.bot;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.entity.ModEntities;
import com.classfront.classfrontmod.entity.RecruitEntity;
import com.classfront.classfrontmod.entity.ai.gun.RecruitGunProfile;
import com.classfront.classfrontmod.entity.ai.gun.RecruitLoadout;
import com.classfront.classfrontmod.match.DominationGameMode;
import com.classfront.classfrontmod.match.MatchTeam;
import com.classfront.classfrontmod.item.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Bot 的<b>唯一</b>创建入口（BlockFront 的 {@code pZ}）。
 *
 * <p>为什么要收口：Bot 的出生点、队伍、兵种、配枪、血量、对局绑定必须一次性做完，
 * 分散在各处写就会出现「有队伍没枪」「有枪没绑对局（结束后不清场）」这类残兵。</p>
 *
 * <p>生成流程（对应 BF {@code pZ.a(pN, level, pW, Pair, boolean, float)}）：</p>
 * <ol>
 *   <li>取该阵营的随机出生点（没有就用模式给的兜底点）；</li>
 *   <li>创建实体 → 设队伍 → <b>绑对局</b>（决定了结束后自动清场）；</li>
 *   <li>随机兵种（{@value #MEDIC_CHANCE} 概率出医疗兵）；</li>
 *   <li>发配枪：主武器（必有）+ 手枪；</li>
 *   <li>设血量与最大血量；</li>
 *   <li>{@code addFreshEntity} → 回调 {@link BotObjectives#onBotSpawned}。</li>
 * </ol>
 */
public final class BotSpawner {

    /** Bot 的血量（BF 默认 16；这里沿用本模组既有的 20，避免手感突变）。 */
    public static final float BOT_HEALTH = 20.0F;
    /** 出医疗兵的概率。 */
    public static final float MEDIC_CHANCE = 0.2F;

    private BotSpawner() {
    }

    /** 统计某队场上存活的 Bot 数量。 */
    public static int count(@NotNull ServerLevel level, @NotNull MatchTeam team) {
        int n = 0;
        for (var entity : level.getAllEntities()) {
            if (entity instanceof RecruitEntity bot && bot.isAlive()
                    && team.getName().equals(bot.getTeamName())) {
                n++;
            }
        }
        return n;
    }

    /** 把双方 Bot 补到 {@link BotObjectives#botsPerTeam}。 */
    public static void spawnBase(@NotNull ServerLevel level, @NotNull DominationGameMode mode) {
        boolean logged = false;
        for (MatchTeam team : mode.players().teams()) {
            int need = mode.botsPerTeam(team) - count(level, team);
            for (int i = 0; i < need; i++) {
                if (spawn(level, mode, team) == null && !logged) {
                    logged = true;
                    ClassFrontMod.LOGGER.warn("[match] 队伍 {} 没有可用出生点，Bot 无法生成", team.getName());
                }
            }
        }
    }

    /**
     * 生成一名该队的 Bot。
     *
     * @return 生成出来的实体；没有可用出生点 / 创建失败时返回 null
     */
    @Nullable
    public static RecruitEntity spawn(@NotNull ServerLevel level, @NotNull DominationGameMode mode,
                                      @NotNull MatchTeam team) {
        BlockPos spawn = team.randomSpawn(level.random);
        if (spawn == null) {
            spawn = mode.fallbackSpawn();
        }
        if (spawn == null) {
            return null;
        }
        RecruitEntity bot = ModEntities.RECRUIT.get().create(level);
        if (bot == null) {
            return null;
        }
        bot.setTeamName(team.getName());
        // ★ 绑定语音包（必须在任何语音触发之前完成，否则 voicePack == null 全程静默）
        bot.assignVoicePack(team);
        // 对局内禁止人机捡拾任何掉落物：关掉 Mob 的拾取能力，且不再挂武器拾取 Goal
        bot.setCanPickUpLoot(false);
        // ★ 绑对局：这一行决定了「对局结束后 Bot 会自动消失」（见 BotEntityBase）
        bot.bindMatch(mode);
        bot.setBotClass(level.random.nextFloat() < MEDIC_CHANCE ? BotClass.MEDIC : BotClass.RIFLEMAN);
        bot.moveTo(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5,
                level.random.nextFloat() * 360.0F, 0.0F);
        bot.finalizeSpawn(level, level.getCurrentDifficultyAt(spawn), MobSpawnType.COMMAND,
                (SpawnGroupData) null);
        giveLoadout(bot, level);
        bot.setHealth(BOT_HEALTH);
        level.addFreshEntity(bot);
        mode.onBotSpawned(bot, level);
        return bot;
    }

    /** 发一套武器：主武器（必有）+ 手枪 + 一定概率近战 + 少量投掷物，都收进武器库（副手留空）。 */
    private static void giveLoadout(@NotNull RecruitEntity bot, @NotNull ServerLevel level) {
        ItemStack primary = RecruitGunProfile.randomGun(level.random, RecruitLoadout.Slot.PRIMARY);
        if (!primary.isEmpty()) {
            bot.setArmoryGun(RecruitLoadout.Slot.PRIMARY, primary);
        }
        ItemStack sidearm = RecruitGunProfile.randomGun(level.random, RecruitLoadout.Slot.PISTOL);
        if (!sidearm.isEmpty()) {
            bot.setArmoryGun(RecruitLoadout.Slot.PISTOL, sidearm);
        }
        // 60% 带一把近战（刀 / 撬棍）
        if (level.random.nextFloat() < 0.6F) {
            bot.setArmoryMelee(randomMelee(level.random));
        }
        // 必带 1 颗破片雷，30% 再带一瓶风油精
        bot.addArmoryThrowable(new ItemStack(ModItems.GRENADE_FRAG.get()));
        if (level.random.nextFloat() < 0.3F) {
            bot.addArmoryThrowable(new ItemStack(ModItems.FENGYOUJING.get()));
        }
        bot.selectWeaponForCombat();
    }

    /** 随机一把近战武器（刀 / 撬棍）。 */
    private static ItemStack randomMelee(@NotNull net.minecraft.util.RandomSource rng) {
        return new ItemStack(rng.nextBoolean() ? ModItems.COMBAT_KNIFE.get() : ModItems.CROWBAR.get());
    }

    /** 阵亡补员：该队缺人就立刻补一个。 */
    public static void reinforce(@NotNull ServerLevel level, @NotNull DominationGameMode mode,
                                 @NotNull MatchTeam team) {
        if (count(level, team) < mode.botsPerTeam(team)) {
            spawn(level, mode, team);
        }
    }

    /**
     * 每 ST 的兜底补员：把每队补到 {@link BotObjectives#botsPerTeam}。
     *
     * <p>正常情况下死亡即补（{@code DominationGameMode#onBotKilled}），这里只在「存活计数
     * 因实体卸载等极端情况漂移」时才会真正刷兵，是防某一方人机越打越少的双保险。
     * 不打印警告（出生点缺失的提示已经在 {@link #spawnBase} 报过了）。</p>
     */
    public static void replenish(@NotNull ServerLevel level, @NotNull DominationGameMode mode) {
        for (MatchTeam team : mode.players().teams()) {
            int cap = mode.botsPerTeam(team);
            int have = count(level, team);
            while (have < cap) {
                if (spawn(level, mode, team) == null) {
                    break; // 没有可用出生点，等 spawnBase 的提示即可，别每 ST 刷屏
                }
                have++;
            }
            // 用真实在场数回写存活计数，纠正「实体卸载未走死亡事件」造成的计数器漂移，
            // 否则计数虚高会把该补的员漏掉（表现为某一方人机渐渐打光不再复活）。
            mode.setBotAlive(team, count(level, team));
        }
    }

    /** 清空场上所有 Bot（对局结束时调用）。 */
    public static void clear(@NotNull ServerLevel level) {
        List<RecruitEntity> toRemove = new ArrayList<>();
        for (var entity : level.getAllEntities()) {
            if (entity instanceof RecruitEntity bot) {
                toRemove.add(bot);
            }
        }
        toRemove.forEach(RecruitEntity::discard);
    }
}
