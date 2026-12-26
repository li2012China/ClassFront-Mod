package com.classfront.classfrontmod.friends.presence;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.client.notification.Notification;
import com.classfront.classfrontmod.client.notification.NotificationType;
import com.classfront.classfrontmod.client.notification.Notifications;
import cool.muyucloud.netherlink.NliConstants;
import cool.muyucloud.netherlink.client.ClientFriendService;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 每 30 秒比对一次好友在线状态，发现切换就弹通知。
 *
 * <p>只关心「实例名以 {@value #INSTANCE_PREFIX} 开头」的好友 —— 也就是同样在用班级前线、
 * 并且实例名由 {@link InstanceNameResolver} 动态生成的玩家；用别的名称（含其他 NetherLink 用户）
 * 不会打扰玩家。首次成功拿到列表时只记录基准状态，避免一进游戏就把全部在线好友刷一遍。</p>
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class FriendActivityWatcher {
    /** 轮询间隔（tick）。NetherLink 的 presence TTL 是 90 秒，30 秒足够跟上。 */
    public static final int INTERVAL = 30 * 20;
    public static final String INSTANCE_PREFIX = FriendPresenceLabel.PREFIX;
    private static final int NOTICE_DURATION = 6 * 20;

    private static final Map<UUID, Boolean> STATES = new HashMap<>();
    @Nullable
    private static ClientFriendService service;
    private static int countdown = INTERVAL;
    private static boolean busy;

    private FriendActivityWatcher() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (--countdown > 0) {
            return;
        }
        countdown = INTERVAL;
        poll();
    }

    private static void poll() {
        if (busy) {
            return;
        }
        ClientFriendService friendService = service();
        if (friendService == null) {
            return;
        }
        busy = true;
        friendService.refresh().whenComplete((snapshot, error) -> {
            Minecraft client = Minecraft.getInstance();
            if (error != null) {
                NliConstants.LOG.debug("ClassFront friend polling failed", error);
                // 后端可能还在切换 / 会话过期 —— 丢掉服务，下轮重建
                service = null;
                busy = false;
                return;
            }
            client.execute(() -> {
                busy = false;
                if (snapshot != null) {
                    apply(snapshot.friends());
                }
            });
        });
    }

    @Nullable
    private static ClientFriendService service() {
        ClientFriendService existing = service;
        if (existing != null) {
            return existing;
        }
        try {
            // 这一步会打开 NetherLink 的客户端 runtime（幂等），顺便让 PresenceNameSync 有东西可刷新
            service = new ClientFriendService(Minecraft.getInstance());
        } catch (RuntimeException error) {
            NliConstants.LOG.debug("ClassFront unable to open NetherLink friend service", error);
            service = null;
            return null;
        }
        return service;
    }

    private static void apply(List<ClientFriendService.Friend> friends) {
        Set<UUID> seen = new HashSet<>();
        for (ClientFriendService.Friend friend : friends) {
            ClientFriendService.Instance instance = classfrontInstance(friend);
            boolean online = instance != null;
            Boolean previous = STATES.put(friend.profileId(), online);
            seen.add(friend.profileId());
            if (previous == null || previous == online) {
                continue;
            }
            notifyChange(friend.name(), instance, online);
        }
        STATES.keySet().retainAll(seen);
    }

    /** 选出该好友正在跑的一个班级前线实例；不在班级前线里时返回 {@code null}（视为离线）。 */
    @Nullable
    private static ClientFriendService.Instance classfrontInstance(ClientFriendService.Friend friend) {
        return FriendPresenceLabel.classfrontInstance(friend.instances());
    }

    private static void notifyChange(String name, @Nullable ClientFriendService.Instance instance, boolean online) {
        Notification.Builder builder = Notification.builder()
            .type(online ? NotificationType.SUCCESS : NotificationType.INFO)
            .title(Component.translatable(online
                ? "classfrontmod.notification.friend.online"
                : "classfrontmod.notification.friend.offline", name))
            .duration(NOTICE_DURATION);
        if (online && instance != null) {
            String display = instance.displayText();
            if (display != null) {
                builder.message(Component.literal(display));
            }
        }
        Notifications.push(builder.build());
    }
}
