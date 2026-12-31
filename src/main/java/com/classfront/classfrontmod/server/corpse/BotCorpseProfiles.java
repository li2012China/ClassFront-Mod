package com.classfront.classfrontmod.server.corpse;

import com.classfront.classfrontmod.entity.RecruitEntity;
import com.mojang.authlib.GameProfile;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * AI 士兵布娃娃用的合成玩家档案（GameProfile）。
 *
 * <p>名称统一带 {@code classfront_bot_} 前缀：服务端把它传给 Sable: Ragdolls 生成无头玩家布娃娃，
 * 客户端 {@code BotRagdollSkinMixin} 靠这个前缀把皮肤替换成本模组的士兵皮肤
 * （{@code textures/entity/recruit.png}），否则 Sable 按档案去查皮肤会落到默认 Steve/Alex。</p>
 */
public final class BotCorpseProfiles {

    /** 区分 AI 士兵与真实玩家的前缀（客户端 mixin 也读它）。 */
    public static final String PREFIX = "classfront_bot_";

    private BotCorpseProfiles() {
    }

    public static GameProfile forBot(LivingEntity bot) {
        String suffix = "soldier";
        if (bot instanceof RecruitEntity r) {
            String team = r.getTeamName();
            if (team != null && !team.isEmpty()) {
                suffix = team;
            }
        }
        String name = PREFIX + suffix;
        return new GameProfile(profileIdFor(bot.getUUID()), name);
    }

    /**
     * 某个实体对应的布娃娃档案 UUID（每个实体唯一）。
     *
     * <p>血渍系统客户端/服务端都用它做键：活着时按实体 UUID 推出同一个档案 UUID，
     * 死后 Sable 部件方块实体里存的就是这个 {@code skinProfile().getId()}，
     * 于是尸体能直接查到死者生前的血渍量。</p>
     */
    public static UUID profileIdFor(UUID entityUuid) {
        return UUID.nameUUIDFromBytes(("classfrontmod:bot:" + entityUuid).getBytes(StandardCharsets.UTF_8));
    }

    public static boolean isBot(@Nullable GameProfile profile) {
        return profile != null && profile.getName() != null && profile.getName().startsWith(PREFIX);
    }
}
