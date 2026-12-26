package com.classfront.classfrontmod.friends.presence;

import cool.muyucloud.netherlink.client.NetherLinkIntegratedServer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.Connection;
import org.jetbrains.annotations.Nullable;

import java.net.InetSocketAddress;
import java.net.SocketAddress;

/**
 * 把客户端的实时状态翻译成 NetherLink 的实例名（presence displayText）。
 *
 * <p>规则（only client side）：</p>
 * <ul>
 *   <li>没有实际连接（主菜单 / 世界加载界面等）：{@code ClassFrontMod: Online}</li>
 *   <li>单人存档，未开放网络：{@code ClassFrontMod: Local World\存档名}</li>
 *   <li>单人存档且已开放到网络：{@code ClassFrontMod: World\存档名\入口}，
 *       入口优先 e4mc 分配的公网域名，其次 {@code NetherLink}，都没有则 {@code LAN}</li>
 *   <li>连在别人的服务器 / Realm 上：{@code ClassFrontMod: Server\IP地址}</li>
 * </ul>
 *
 * <p>本类只在客户端主线程被调用（见 {@link PresenceNameSync}），不要从 NetherLink 的后台线程直接调用。</p>
 */
public final class InstanceNameResolver {
    /** 实例名前缀。 */
    public static final String PREFIX = "ClassFrontMod";
    public static final String ONLINE = PREFIX + ": Online";
    /** 已开放到 LAN 但没有检测到外网入口时的占位。 */
    public static final String LAN_ROUTE = "LAN";
    public static final String NETHERLINK_ROUTE = "NetherLink";
    private static final String UNKNOWN_SERVER = "未知服务器";

    private InstanceNameResolver() {
    }

    public static String resolve(Minecraft client) {
        try {
            IntegratedServer local = client.getSingleplayerServer();
            if (local != null) {
                return singleplayer(local);
            }
            if (client.getConnection() != null) {
                return PREFIX + ": Server\\" + serverAddress(client);
            }
            return ONLINE;
        } catch (RuntimeException error) {
            // 任何取值异常都不该影响好友系统的其余部分
            return ONLINE;
        }
    }

    private static String singleplayer(IntegratedServer local) {
        String world = worldName(local);
        String route = exposedRoute(local);
        return route == null
            ? PREFIX + ": Local World\\" + world
            : PREFIX + ": World\\" + world + "\\" + route;
    }

    private static String worldName(IntegratedServer local) {
        String name = local.getWorldData().getLevelName();
        return name == null || name.isBlank() ? "存档" : name;
    }

    /** 返回外网入口；返回 null 表示这个存档没有对外开放。 */
    private static @Nullable String exposedRoute(IntegratedServer local) {
        if (!local.isPublished()) {
            return null;
        }
        String domain = E4mcDomainTracker.current().orElse(null);
        if (domain != null) {
            return domain;
        }
        return netherLinkOpen(local) ? NETHERLINK_ROUTE : LAN_ROUTE;
    }

    private static boolean netherLinkOpen(IntegratedServer local) {
        try {
            return local instanceof NetherLinkIntegratedServer link && link.nli$isFriendsOpen();
        } catch (RuntimeException error) {
            return false;
        }
    }

    /** 服务器地址：优先 {@link ServerData#ip}，取不到就用 socket 远端地址。 */
    private static String serverAddress(Minecraft client) {
        ServerData data = client.getCurrentServer();
        if (data != null && data.ip != null && !data.ip.isBlank()) {
            return trimDefaultPort(data.ip);
        }
        String peer = peerAddress(client);
        return peer != null ? peer : UNKNOWN_SERVER;
    }

    private static @Nullable String peerAddress(Minecraft client) {
        try {
            ClientPacketListener listener = client.getConnection();
            if (listener == null) {
                return null;
            }
            Connection connection = listener.getConnection();
            SocketAddress address = connection == null ? null : connection.getRemoteAddress();
            if (address instanceof InetSocketAddress socket) {
                String host = socket.getHostString();
                return socket.getPort() <= 0 ? host : trimDefaultPort(host + ":" + socket.getPort());
            }
            String text = String.valueOf(address);
            return text.isBlank() ? null : trimDefaultPort(text.replaceFirst("^/", ""));
        } catch (RuntimeException error) {
            return null;
        }
    }

    /** {@code host:25565} 这种默认端口没必要显示，其余显式端口保留。 */
    private static String trimDefaultPort(String address) {
        if (address.endsWith(":25565")) {
            return address.substring(0, address.length() - ":25565".length());
        }
        return address;
    }
}
