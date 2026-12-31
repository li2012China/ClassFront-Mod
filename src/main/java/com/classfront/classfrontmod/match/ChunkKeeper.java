package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.entity.RecruitEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 区块常加载：
 * <ul>
 *   <li><b>AI 附近的区块</b>：所有存活的 {@link RecruitEntity} 所在区块都挂上与玩家同级的
 *       {@code addRegionTicket}（半径 2，中心实体刻 + 周边区块刻），走到哪加载到哪；</li>
 *   <li><b>出生点区块</b>：世界出生点 + 两队配置的出生点（含兜底出生点）所在区块永久加载，
 *       即使玩家全部跑远也不会卸载（原版在首个玩家进服后会卸掉 START 票据）。</li>
 * </ul>
 * 票据在本类统一登记/注销，避免重复叠加或泄漏（换存档/停服时 {@link #clearAll()}）。
 */
public final class ChunkKeeper {

    /** 与玩家同级的区域票据：中心区块处于 entity ticking 状态，周围区块保持加载。 */
    private static final int BOT_RADIUS = 2;
    private static final int SPAWN_RADIUS = 2;

    private static final TicketType<ChunkPos> AI_TICKET =
            TicketType.create("classfrontmod_ai", Comparator.comparingLong(ChunkPos::toLong));
    private static final TicketType<ChunkPos> SPAWN_TICKET =
            TicketType.create("classfrontmod_spawn", Comparator.comparingLong(ChunkPos::toLong));

    private static final Map<UUID, ChunkPos> BOT_TICKETS = new HashMap<>();
    private static final Set<ChunkPos> SPAWN_TICKETS = new HashSet<>();
    @Nullable
    private static ServerLevel boundLevel;
    private static int tickCounter;

    private ChunkKeeper() {
    }

    public static void tick(ServerLevel level) {
        if (boundLevel != level) {
            // 换世界/换存档：旧世界的票据随旧 level 一起没了，只清登记表
            BOT_TICKETS.clear();
            SPAWN_TICKETS.clear();
            boundLevel = level;
            tickCounter = 0;
        }
        tickCounter++;
        if (tickCounter % 10 == 0) {
            updateBots(level);
        }
        if (tickCounter % 20 == 0) {
            updateSpawns(level);
        }
    }

    private static void updateBots(ServerLevel level) {
        Set<UUID> seen = new HashSet<>();
        for (Entity e : level.getAllEntities()) {
            if (!(e instanceof RecruitEntity bot) || !bot.isAlive()) {
                continue;
            }
            UUID id = bot.getUUID();
            seen.add(id);
            ChunkPos want = bot.chunkPosition();
            ChunkPos have = BOT_TICKETS.get(id);
            if (want.equals(have)) {
                continue;
            }
            if (have != null) {
                level.getChunkSource().removeRegionTicket(AI_TICKET, have, BOT_RADIUS, have);
            }
            level.getChunkSource().addRegionTicket(AI_TICKET, want, BOT_RADIUS, want);
            BOT_TICKETS.put(id, want);
        }
        Iterator<Map.Entry<UUID, ChunkPos>> it = BOT_TICKETS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, ChunkPos> en = it.next();
            if (!seen.contains(en.getKey())) {
                ChunkPos pos = en.getValue();
                level.getChunkSource().removeRegionTicket(AI_TICKET, pos, BOT_RADIUS, pos);
                it.remove();
            }
        }
    }

    private static void updateSpawns(ServerLevel level) {
        Set<ChunkPos> want = new HashSet<>();
        BlockPos worldSpawn = level.getSharedSpawnPos();
        want.add(chunkOf(worldSpawn));
        try {
            MatchManager manager = MatchManager.get();
            if (manager.level() == level) {
                for (MatchTeam team : manager.mode().players().teams()) {
                    for (BlockPos spawn : team.getSpawns()) {
                        want.add(chunkOf(spawn));
                    }
                }
                BlockPos fallback = manager.mode().fallbackSpawn();
                if (fallback != null) {
                    want.add(chunkOf(fallback));
                }
            }
        } catch (Throwable ignored) {
        }
        for (ChunkPos pos : want) {
            if (SPAWN_TICKETS.add(pos)) {
                level.getChunkSource().addRegionTicket(SPAWN_TICKET, pos, SPAWN_RADIUS, pos);
            }
        }
        Iterator<ChunkPos> it = SPAWN_TICKETS.iterator();
        while (it.hasNext()) {
            ChunkPos pos = it.next();
            if (!want.contains(pos)) {
                level.getChunkSource().removeRegionTicket(SPAWN_TICKET, pos, SPAWN_RADIUS, pos);
                it.remove();
            }
        }
    }

    private static ChunkPos chunkOf(BlockPos pos) {
        return new ChunkPos(pos.getX() >> 4, pos.getZ() >> 4);
    }

    /** 停服/解绑世界时清空登记表（票据由旧 level 自行销毁）。 */
    public static void clearAll() {
        BOT_TICKETS.clear();
        SPAWN_TICKETS.clear();
        boundLevel = null;
        tickCounter = 0;
    }
}
