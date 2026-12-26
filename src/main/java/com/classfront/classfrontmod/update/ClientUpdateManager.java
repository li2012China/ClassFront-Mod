package com.classfront.classfrontmod.update;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * 客户端侧的更新管理器持有者（对应 BlockFront 的 {@code gs} 向界面暴露 manager 的那一层）。
 *
 * <p>只做三件事：懒创建 manager、每 tick 驱动自检、给界面一个「有更新就开界面」的入口。</p>
 */
public final class ClientUpdateManager {

    @Nullable
    private static volatile UpdateManagerClient manager;

    private ClientUpdateManager() {
    }

    @NotNull
    public static UpdateManagerClient get() {
        UpdateManagerClient local = manager;
        if (local == null) {
            synchronized (ClientUpdateManager.class) {
                local = manager;
                if (local == null) {
                    local = new UpdateManagerClient(Minecraft.getInstance());
                    manager = local;
                }
            }
        }
        return local;
    }

    /** 每客户端 tick 调一次（由 {@code ClientEvents} 挂上）。 */
    public static void clientTick() {
        try {
            get().onUpdate();
        } catch (Exception e) {
            // 更新检查绝不能把游戏搞崩：任何异常都只是这一轮没检查成
            ClassFrontMod.LOGGER.warn("[Update] Client update tick failed: {}", e.getMessage());
        }
    }

    /** 有可用更新就打开更新界面，否则返回 {@code false} 让调用方继续原来的动作。 */
    public static boolean intercept(@NotNull Minecraft mc, @Nullable Screen parent) {
        if (!get().isAvailable()) {
            return false;
        }
        mc.setScreen(new UpdateScreen(parent));
        return true;
    }

    /** 直接打开更新界面（通知按钮用）。 */
    public static void openScreen(@NotNull Minecraft mc) {
        mc.setScreen(new UpdateScreen(mc.screen));
    }

    /** 退出世界 / 换客户端时清掉单例里的状态引用。 */
    public static void reset() {
        manager = null;
    }
}
