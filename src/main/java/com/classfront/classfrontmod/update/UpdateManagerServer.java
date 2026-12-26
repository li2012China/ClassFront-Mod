package com.classfront.classfrontmod.update;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;

/**
 * 服务端自动更新（对应 BlockFront 的 {@code yQ}）：发现更新后自己下载、广播倒计时、重启安装。
 *
 * <p>开关来自系统属性 {@code classfront.autoUpdate=true}（默认关闭）—— 自动重启服务器是件大事，
 * 不能默认替服主做主。</p>
 *
 * <p>节奏（服务端 tick）：</p>
 * <ul>
 *   <li>{@code IDLE} + 有更新 → 随机 2~10 秒后开始下载；</li>
 *   <li>{@code FAILED} → 每 600 秒重试；</li>
 *   <li>{@code READY} → 广播「30 秒后重启」，倒计时结束安装并停服。</li>
 * </ul>
 */
public final class UpdateManagerServer extends UpdateManager {

    /** 是否自动下载 + 重启（系统属性 {@code classfront.autoUpdate}）。 */
    public static final boolean AUTO_UPDATE =
            Boolean.parseBoolean(System.getProperty("classfront.autoUpdate", "false"));

    private static final int REBOOT_TICKS = 600;
    private static final int RETRY_TICKS = 12000;
    private static final int MIN_DELAY = 40;
    private static final int DELAY_SPREAD = 160;

    @Nullable
    private final MinecraftServer server;
    private final boolean autoUpdate;

    private int downloadDelay = -1;
    private int retryCounter = 0;
    private int rebootCounter = -1;

    public UpdateManagerServer(@Nullable MinecraftServer server, boolean autoUpdate) {
        this.server = server;
        this.autoUpdate = autoUpdate;
        if (autoUpdate) {
            ClassFrontMod.LOGGER.info("[Update] Automatic server updates are enabled.");
        }
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        if (!this.autoUpdate || !this.isAvailable()) {
            return;
        }
        switch (this.state()) {
            case IDLE -> {
                if (this.downloadDelay < 0) {
                    this.downloadDelay = MIN_DELAY + (int) (Math.random() * DELAY_SPREAD);
                    ClassFrontMod.LOGGER.info("[Update] New version '{}' found, downloading in {} seconds...",
                            this.version(), this.downloadDelay / 20);
                } else if (--this.downloadDelay <= 0) {
                    this.prepare();
                }
            }
            case FAILED -> {
                this.rebootCounter = -1;
                if (++this.retryCounter >= RETRY_TICKS) {
                    this.retryCounter = 0;
                    ClassFrontMod.LOGGER.info("[Update] Retrying the update download...");
                    this.prepare();
                }
            }
            case READY -> this.tickReboot();
            default -> {
                // 下载中：什么都不做，等它跑完
            }
        }
    }

    private void tickReboot() {
        if (this.rebootCounter < 0) {
            this.rebootCounter = REBOOT_TICKS;
            ClassFrontMod.LOGGER.info("[Update] Update '{}' staged, rebooting in {} seconds...",
                    this.version(), REBOOT_TICKS / 20);
            this.broadcast(Component.literal("A new update (")
                    .append(Component.literal(this.version()).withStyle(ChatFormatting.YELLOW))
                    .append(") is available! This server will reboot in ")
                    .append(Component.literal(String.valueOf(REBOOT_TICKS / 20)).withStyle(ChatFormatting.YELLOW))
                    .append(" seconds."));
            return;
        }
        this.rebootCounter--;
        if (this.rebootCounter <= 0) {
            ClassFrontMod.LOGGER.info("[Update] Rebooting to install update '{}'.", this.version());
            this.install();
            return;
        }
        if (this.rebootCounter % 20 == 0) {
            int seconds = this.rebootCounter / 20;
            if (seconds <= 10) {
                this.broadcast(Component.literal("Server rebooting in ")
                        .append(Component.literal(String.valueOf(seconds)).withStyle(ChatFormatting.YELLOW))
                        .append(" seconds..."));
            }
        }
    }

    private void broadcast(@NotNull Component message) {
        MinecraftServer current = this.server;
        if (current == null) {
            return;
        }
        for (ServerPlayer player : current.getPlayerList().getPlayers()) {
            player.sendSystemMessage(message);
        }
    }

    @Override
    @NotNull
    protected Path gameDir() {
        MinecraftServer current = this.server;
        return current == null ? Path.of("").toAbsolutePath() : current.getServerDirectory();
    }

    @Override
    protected void shutdown() {
        MinecraftServer current = this.server;
        if (current != null) {
            current.halt(false);
        }
    }

    @Override
    protected void onUpdateFound() {
        ClassFrontMod.LOGGER.info("[Update] New version '{}' available (current '{}').",
                this.version(), UpdateManager.currentVersion());
    }
}
