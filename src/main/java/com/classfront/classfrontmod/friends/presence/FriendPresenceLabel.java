package com.classfront.classfrontmod.friends.presence;

import cool.muyucloud.netherlink.client.ClientFriendService;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 把 NetherLink 的实例清单翻译成好友列表里那一行看得懂的副标题。
 *
 * <p>原始 NetherLink 只给「离线」或「n 个活跃实例」，但本项目的实例名是由
 * {@link InstanceNameResolver} 动态生成的，里面直接写明了玩家在干什么，于是可以按名字反推状态：</p>
 * <ul>
 *   <li>没有实例 → {@code 离线}</li>
 *   <li>有实例但都不是 {@code ClassFrontMod:} 开头 → {@code 正在玩其他Minecraft整合包}</li>
 *   <li>{@code ClassFrontMod: Online} → {@code ClassFront在线}</li>
 *   <li>{@code ClassFrontMod: Local World\存档名} → {@code ClassFront单人世界}</li>
 *   <li>{@code ClassFrontMod: World\存档名\入口} → {@code ClassFront共享世界}</li>
 *   <li>{@code ClassFrontMod: Server\IP} → {@code ClassFront服务器}</li>
 * </ul>
 */
public final class FriendPresenceLabel {
    /** 所有班级前线实例名的公共前缀。 */
    public static final String PREFIX = InstanceNameResolver.PREFIX + ": ";
    private static final String LOCAL_WORLD = PREFIX + "Local World\\";
    private static final String SHARED_WORLD = PREFIX + "World\\";
    private static final String SERVER = PREFIX + "Server\\";

    private FriendPresenceLabel() {
    }

    /** 好友行要显示的那一句状态。 */
    public static Component describe(List<ClientFriendService.Instance> instances) {
        return state(instances).text();
    }

    public static State state(List<ClientFriendService.Instance> instances) {
        if (instances.isEmpty()) {
            return State.OFFLINE;
        }
        ClientFriendService.Instance picked = classfrontInstance(instances);
        if (picked == null) {
            return State.OTHER_MODPACK;
        }
        String display = picked.displayText();
        if (display == null) {
            return State.OTHER_MODPACK;
        }
        if (display.startsWith(LOCAL_WORLD)) {
            return State.SINGLEPLAYER;
        }
        if (display.startsWith(SHARED_WORLD)) {
            return State.SHARED_WORLD;
        }
        if (display.startsWith(SERVER)) {
            return State.SERVER;
        }
        return State.ONLINE;
    }

    /** 选出最有代表性的一个班级前线实例；不在班级前线里返回 {@code null}。 */
    @Nullable
    public static ClientFriendService.Instance classfrontInstance(List<ClientFriendService.Instance> instances) {
        return instances.stream()
            .filter(instance -> isClassFront(instance.displayText()))
            // 快照里的实例已按 presence 状态排过序（HOSTING > ⋯ > OFFLINE），取第一个即可
            .findFirst()
            .orElse(null);
    }

    /** 不看实例列表也能判断某个 presence 是不是班级前线。 */
    public static boolean isClassFront(@Nullable String displayText) {
        return displayText != null && displayText.startsWith(PREFIX);
    }

    /** 「加入」按钮用：挑第一个真正能连进去的实例。 */
    @Nullable
    public static ClientFriendService.Instance joinTarget(List<ClientFriendService.Instance> instances) {
        return instances.stream()
            .filter(instance -> instance.joinable() && instance.presenceId() != null)
            .findFirst()
            .orElse(null);
    }

    public enum State {
        OFFLINE("netherlink.friends.status.offline", ChatFormatting.DARK_GRAY),
        OTHER_MODPACK("classfrontmod.friends.status.other_modpack", ChatFormatting.GRAY),
        ONLINE("classfrontmod.friends.status.online", ChatFormatting.GREEN),
        SINGLEPLAYER("classfrontmod.friends.status.singleplayer", ChatFormatting.GREEN),
        SHARED_WORLD("classfrontmod.friends.status.shared_world", ChatFormatting.AQUA),
        SERVER("classfrontmod.friends.status.server", ChatFormatting.YELLOW);

        private final String key;
        private final ChatFormatting color;

        State(String key, ChatFormatting color) {
            this.key = key;
            this.color = color;
        }

        public Component text() {
            return Component.translatable(this.key).withStyle(this.color);
        }
    }
}
