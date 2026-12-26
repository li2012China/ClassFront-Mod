package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.item.GrenadeItem;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 服务端侧的「拉栓烹饪」计时器，对应 BlockFront 玩家数据里那个 {@code zg}。
 *
 * <p>客户端按住右键时发 {@code CookStart} 包，服务端在这里记下「哪颗雷 + 从哪个 tick 开始」；
 * 松手发 {@code Throw} 包时按服务端自己的 gameTime 算出 cooked。</p>
 *
 * <p>★ <b>为什么不能直接信客户端报上来的 cooked</b>：那是客户端本地数出来的 tick 数，
 * 改一个包就能「零延迟引爆」。服务端自己计时至少能保证烹饪时长不超过真实时间。</p>
 */
public final class GrenadeTracker {

    private static final Map<UUID, Entry> COOKING = new HashMap<>();

    private GrenadeTracker() {
    }

    private record Entry(GrenadeItem grenade, boolean underhand, long startTick) {
    }

    /** 开始烹饪（同一玩家重复调用会覆盖上一次 —— 等于重新捏一颗）。 */
    public static void start(UUID player, GrenadeItem grenade, boolean underhand, long nowTick) {
        COOKING.put(player, new Entry(grenade, underhand, nowTick));
    }

    /** 取消（切枪 / 死亡 / 换弹 / 握爆）。 */
    public static void cancel(UUID player) {
        COOKING.remove(player);
    }

    /**
     * 服务端算出的已烹饪 tick 数。
     *
     * @return 烹饪中的那颗雷<b>就是</b> {@code grenade} 时返回 tick 数；否则返回 0（没烹饪 / 换了雷）
     */
    public static int cooked(UUID player, GrenadeItem grenade, long nowTick) {
        Entry entry = COOKING.get(player);
        if (entry == null || entry.grenade() != grenade) {
            return 0;
        }
        long elapsed = nowTick - entry.startTick();
        return (int) Math.max(0, Math.min(grenade.fuseTicks(), elapsed));
    }

    /** 该玩家是否正在烹饪（任意一颗雷）。 */
    public static boolean isCooking(UUID player) {
        return COOKING.containsKey(player);
    }

    @Nullable
    public static GrenadeItem cooking(UUID player) {
        Entry entry = COOKING.get(player);
        return entry == null ? null : entry.grenade();
    }

    /** 清理（玩家退出 / 对局结束）。 */
    public static void clear(UUID player) {
        COOKING.remove(player);
    }

    public static void clearAll() {
        COOKING.clear();
    }
}
