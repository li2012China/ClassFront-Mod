package com.classfront.classfrontmod.friends.presence;

import com.classfront.classfrontmod.ClassFrontMod;
import cool.muyucloud.netherlink.NliConstants;
import cool.muyucloud.netherlink.link.LinkServices;
import cool.muyucloud.netherlink.link.hook.LinkContextHooks;
import cool.muyucloud.netherlink.link.service.LinkRuntimeService;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.Optional;

/**
 * 让 NetherLink 的实例名跟着玩家的实时状态变。
 *
 * <p>NetherLink 每次对齐 presence 都会走 {@link NliConstants#resolveInstanceName()}，而它的优先级是
 * {@code 设置里手填的实例名 > windowTitle supplier > 服务端 MOTD > 兜底}，所以只要把这个 supplier
 * 换成"缓存的最新状态串"，取名的所有调用点（好友界面、开放好友访问、命令、计费心跳）都会自动生效。</p>
 *
 * <p>这里在客户端主线程每 20 tick 重新算一次名字；名字变化时同步给已打开的 NetherLink runtime：
 * 改 {@code LinkRuntimeContext} 的 displayText，并让后端立刻重发一次 presence
 * （不改 HOSTING/ONLINE 状态，只换文案）。</p>
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class PresenceNameSync {
    /** 检查间隔（tick）。e4mc 域名通常在开放局域网后一两秒内出现，1 秒足够。 */
    private static final int INTERVAL = 20;

    private static volatile String lastName = InstanceNameResolver.ONLINE;
    private static int countdown = 0;

    private PresenceNameSync() {
    }

    /** 客户端初始化时调用一次，接管 NetherLink 的实例名来源。 */
    public static void install() {
        NliConstants.windowTitle = () -> {
            String name = lastName;
            return name == null || name.isBlank() ? Optional.empty() : Optional.of(name);
        };
    }

    /** 当前显示给好友的实例名。 */
    public static String current() {
        return lastName;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (--countdown > 0) {
            return;
        }
        countdown = INTERVAL;
        Minecraft client = Minecraft.getInstance();
        IntegratedServer local = client.getSingleplayerServer();
        if (local == null || !local.isPublished()) {
            // 离开世界 / 收起局域网 → 忘掉上一次 e4mc 分配的域名
            E4mcDomainTracker.forget();
        }
        String name = InstanceNameResolver.resolve(client);
        if (name.equals(lastName)) {
            return;
        }
        lastName = name;
        push(name);
    }

    /** 把新名字同步给已经打开的 NetherLink runtime（没打开就什么都不做）。 */
    private static void push(String name) {
        String key = LinkRuntimeService.CLIENT_KEY;
        try {
            LinkContextHooks.setDisplayText(key, name);
            var service = LinkServices.current();
            if (service.runtime().current(key) == null) {
                return;
            }
            service.runtime().refreshPresence(key).exceptionally(error -> {
                NliConstants.LOG.debug("NetherLink presence refresh failed", error);
                return null;
            });
        } catch (RuntimeException error) {
            // 后端正在切换 / runtime 未注册 —— 名字已经缓存，下次心跳会带上
            NliConstants.LOG.debug("Unable to push instance name to NetherLink", error);
        }
    }
}
