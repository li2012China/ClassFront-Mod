package com.classfront.classfrontmod.gun;

import java.util.UUID;

/**
 * 确定性随机种子（反作弊基石）。
 *
 * 用 64 位 xxHash64 finalizer 混合玩家 UUID 与游戏 tick。
 * 客户端与服务端使用完全相同的公式与完全相同的参数（玩家 UUID + 游戏 tick +
 * 弹丸下标），因此两端为同一颗弹丸算出的种子必然相同。种子中不得包含任何
 * 服务端不知道的信息（相机插值、帧时间等）。
 */
public final class ShotSeeds {
    private ShotSeeds() {
    }

    /** 基础种子：同一玩家同一 tick 恒定。 */
    public static long of(UUID playerId, long gameTick) {
        long h = mix(playerId.getMostSignificantBits());
        h = mix(h ^ playerId.getLeastSignificantBits());
        return mix(h ^ gameTick);
    }

    /** 第 i 颗弹丸的种子 = 基础种子 + i。 */
    public static long of(UUID playerId, long gameTick, int pelletIndex) {
        return of(playerId, gameTick) + (long) pelletIndex;
    }

    /** xxHash64 64-bit finalizer。 */
    private static long mix(long x) {
        x ^= x >>> 33;
        x *= -49064778989728563L;
        x ^= x >>> 33;
        x *= -4265267296055464877L;
        return x ^ (x >>> 33);
    }
}
