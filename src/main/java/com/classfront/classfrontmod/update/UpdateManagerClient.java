package com.classfront.classfrontmod.update;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.client.notification.NotificationType;
import com.classfront.classfrontmod.client.notification.Notifications;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;

/**
 * 客户端更新管理器（对应 BlockFront 的 {@code ky} 客户端用法）。
 *
 * <p>只做了两件客户端特有的事：</p>
 * <ol>
 *   <li>发现更新时给玩家弹一条 {@link NotificationType#UPDATE} 通知（点了直接进更新界面）；</li>
 *   <li>安装时用 <b>Minecraft 安全退出</b> —— 原版 {@code MinecraftServer.halt} 在纯联机客户端
 *       是空操作，游戏不关，安装器只能等 120 秒超时硬换文件（边跑边删）。</li>
 * </ol>
 */
public final class UpdateManagerClient extends UpdateManager {

    @NotNull
    private final Minecraft mc;

    public UpdateManagerClient(@NotNull Minecraft mc) {
        this.mc = mc;
    }

    @Override
    @NotNull
    protected Path gameDir() {
        return this.mc.gameDirectory.toPath();
    }

    @Override
    protected void shutdown() {
        // 可能不在渲染线程（下载线程回调）：交给主线程执行
        ClassFrontMod.LOGGER.info("[Update] Stopping the client so the installer can replace the jar...");
        this.mc.execute(this.mc::stop);
    }

    @Override
    protected void onUpdateFound() {
        ClassFrontMod.LOGGER.info("[Update] New version '{}' available.", version());
        Notifications.push(builder -> builder
                .title(Component.translatable("classfrontmod.notice.update.title"))
                .message(Component.translatable("classfrontmod.notice.update.message", version()))
                .type(NotificationType.UPDATE)
                .duration(200)
                .action(Component.translatable("classfrontmod.notice.update.action"),
                        () -> ClientUpdateManager.openScreen(this.mc)));
    }

    /** 更新图标（通知与界面共用）。 */
    @NotNull
    public static ResourceLocation icon() {
        return ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID,
                "textures/gui/notifications/update.png");
    }
}
