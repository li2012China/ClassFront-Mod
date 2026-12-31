package com.classfront.classfrontmod.client.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.neoforged.fml.ModList;

/**
 * 运行时把 Sable: Ragdolls 的布娃娃相机切到「第一人称绑定头部」。
 *
 * <p>Sable 客户端配置 {@code useFirstPersonCamera} 默认是 false（默认用解锁的 contraption
 * 相机拉远看布娃娃）；我们倒地时希望视角就是<b>第一人称绑在布娃娃头部</b>，所以启动时把该值
 * 运行时改成 true（只改内存值，不写回玩家的全局配置文件）。</p>
 */
public final class SableClientConfig {

    private static final String RAGDOLL_MOD = "sable_player_ragdoll";

    private SableClientConfig() {
    }

    public static void forceFirstPersonRagdollCamera() {
        if (!ModList.get().isLoaded(RAGDOLL_MOD)) {
            return;
        }
        try {
            Bridge.forceFirstPerson();
        } catch (Throwable t) {
            ClassFrontMod.LOGGER.warn("[downed] 设置 Sable 第一人称布娃娃相机失败：{}", t.toString());
        }
    }

    private static final class Bridge {
        static void forceFirstPerson() {
            dev.leo.sableplayerragdoll.neoforge.config.RagdollClientConfig.USE_FIRST_PERSON_CAMERA.set(true);
            // 关掉 Sable 自带的操作提示浮层（"Shift: Get Up · WASD: Roll / Mouse ... Grab"），
            // 它会压在倒地 HUD 上面，而且这些操作在本模组里都被接管 / 禁用了。
            dev.leo.sableplayerragdoll.neoforge.config.RagdollClientConfig.SHOW_CONTROLS_HINT.set(false);
        }
    }
}
