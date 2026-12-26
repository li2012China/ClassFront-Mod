package com.classfront.classfrontmod.friends;

import cool.muyucloud.netherlink.NliConstants;
import cool.muyucloud.netherlink.NliSetup;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

import java.util.Optional;

/**
 * 把 NetherLink（cool.muyucloud.netherlink，原作者 MUYU_Twilighter，MIT with Additional Terms）
 * 作为 ClassFront 的一部分启动。
 *
 * <p>原项目是多加载器多模块工程，NeoForge 侧只有一个 {@code @Mod} 入口。为了避免一个 jar 里出现两个
 * modId，这里去掉它的 {@code @Mod}，改由 ClassFront 的主类与 ClientEvents 调用；其余部分
 * （好友列表、NLI v1 后端、WebRTC P2P、mixin 注入）全部原样保留。</p>
 */
public final class NetherLinkBridge {
    public NetherLinkBridge() {
    }

    /** 在 ClassFrontMod 构造阶段调用。 */
    public static void init() {
        NliConstants.platform = "NeoForge";
        NliSetup.init();
    }

    @SubscribeEvent
    public void onServerStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        if (server.isDedicatedServer()) {
            // 专用服务器没有玩家视角的状态可用，实例名按服务端自己的监听地址写。
            String host = server.getLocalIp();
            host = host == null || host.isBlank() ? "0.0.0.0" : host;
            String address = server.getPort() > 0 ? host + ":" + server.getPort() : host;
            String name = "ClassFrontMod: Server\\" + address;
            NliConstants.windowTitle = () -> Optional.of(name);
        }
        NliSetup.onServerStarted(server);
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        NliSetup.onServerStopping(event.getServer());
        NliConstants.windowTitle = Optional::empty;
    }

    /** {@code /netherlink}（缩写 {@code /nli}）：P2P 账号与发布管理命令。 */
    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        NliConstants.SERVER_COMMAND.register(event.getDispatcher());
    }
}
