package cool.muyucloud.netherlink.client;

import com.google.gson.JsonObject;
import cool.muyucloud.netherlink.NetherLinkConfig;
import cool.muyucloud.netherlink.link.LinkService;
import cool.muyucloud.netherlink.link.LinkServices;
import cool.muyucloud.netherlink.link.model.LinkFriendSettings;
import cool.muyucloud.netherlink.link.nli.NliLinkService;
import cool.muyucloud.netherlink.link.nli.NliV1Config;
import cool.muyucloud.netherlink.link.official.OfficialLinkServiceProvider;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;

final class ClientLinkSettings {
    /**
     * ClassFront：两个后端都是候选。但「活跃后端」恒为 NetherLink API v1 ——
     * 只有它支持开房间 / P2P 加入；官方 Mojang 好友 API 由 {@code ClientFriendService}
     * 并行单独调用，只贡献好友名单与在线状态，所以这里不需要切换。
     */
    static final List<ResourceLocation> AVAILABLE_SERVICES = List.of(
        NliLinkService.ID,
        OfficialLinkServiceProvider.ID
    );

    private ClientLinkSettings() {
    }

    /**
     * ClassFront：始终返回 NetherLink API v1 —— 开房间、P2P 加入、hosting 都依赖它。
     * 官方 Mojang 好友 API 不通过这里切换，而是在 {@code ClientFriendService#refresh()}
     * 里并行调用，用于补全只看得到 Mojang 社交关系的好友及其在线状态。
     * 旧存档里若残留 {@code activeService=netherlink:official}，只会被忽略并在
     * {@link #applyConfiguredService(Minecraft)} 里被清掉。
     */
    static ResourceLocation activeService(Minecraft minecraft) {
        return NliLinkService.ID;
    }

    static Component serviceName(ResourceLocation serviceId) {
        return Component.translatable(serviceId.getNamespace() + ".link." + serviceId.getPath());
    }

    static CompletableFuture<Void> selectService(Minecraft minecraft, LinkService service) {
        // ClassFront：后端已锁定，不再把选择结果写回 config.json。
        return LinkServices.use(service);
    }

    static void applyConfiguredService(Minecraft minecraft) {
        purgeLockedKeys(minecraft);
        ResourceLocation serviceId = activeService(minecraft);
        LinkService current = LinkServices.current();
        if (current.id().equals(serviceId) && !requiresReload(minecraft, current)) {
            return;
        }
        LinkServices.use(create(minecraft, serviceId)).join();
    }

    static List<ResourceLocation> availableServiceIds() {
        return AVAILABLE_SERVICES;
    }

    static void updateMinecraftSocialManager(Minecraft minecraft, LinkFriendSettings settings) {
        Object manager = minecraft.getPlayerSocialManager();
        invoke(manager, "setFriendListEnabled", settings.friendsEnabled());
        invoke(manager, "setAllowFriendRequests", settings.acceptInvites());
    }

    /**
     * ClassFront：实例名现在是只读的（跟随玩家状态），所以直接删掉
     * {@code configuredInstanceName} / {@code saveInstanceName} 两个入口；
     * 解析侧 {@link cool.muyucloud.netherlink.NliConstants#resolveInstanceName()} 也已不再读这个键。
     */

    /**
     * ClassFront：官方分支恢复可用（不再被硬锁），但 {@link #activeService(Minecraft)}
     * 不会指向它 —— 只有 NLI 支持开房间 / P2P 加入。
     */
    static LinkService create(Minecraft minecraft, ResourceLocation serviceId) {
        if (OfficialLinkServiceProvider.ID.equals(serviceId)) {
            return OfficialLinkServiceProvider.INSTANCE;
        }
        Path path = nliPath(minecraft);
        return new NliLinkService(NliV1Config.serverUri(path), path);
    }

    static boolean requiresReload(Minecraft minecraft, LinkService current) {
        return current instanceof NliLinkService nli
            && !nli.baseUri().equals(NliV1Config.serverUri(nliPath(minecraft)));
    }

    /**
     * ClassFront：实例名现在是只读的（跟随玩家状态），活跃后端也固定在 NLI，
     * 这里把旧版 config.json 里残留的 activeService / instanceName 清掉，
     * 免得手改配置的人以为还能生效。官方好友 API 不需要配置项 —— 它恒开。
     */
    private static void purgeLockedKeys(Minecraft minecraft) {
        Path path = path(minecraft);
        JsonObject config = NetherLinkConfig.read(path);
        if (!config.has(NetherLinkConfig.ACTIVE_SERVICE_KEY) && !config.has(NetherLinkConfig.INSTANCE_NAME_KEY)) {
            return;
        }
        config.remove(NetherLinkConfig.ACTIVE_SERVICE_KEY);
        config.remove(NetherLinkConfig.INSTANCE_NAME_KEY);
        NetherLinkConfig.write(path, config);
    }

    private static void invoke(Object target, String name, boolean value) {
        try {
            Method method = target.getClass().getMethod(name, boolean.class);
            method.invoke(target, value);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
    }

    private static Path path(Minecraft minecraft) {
        return NetherLinkConfig.path(minecraft.gameDirectory.toPath());
    }

    private static Path nliPath(Minecraft minecraft) {
        return NliV1Config.path(minecraft.gameDirectory.toPath());
    }

}