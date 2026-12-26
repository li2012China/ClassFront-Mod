package cool.muyucloud.netherlink.client;

import cool.muyucloud.netherlink.NliConstants;
import cool.muyucloud.netherlink.link.LinkService;
import cool.muyucloud.netherlink.link.LinkServices;
import cool.muyucloud.netherlink.link.hook.LinkContextHooks;
import cool.muyucloud.netherlink.link.model.*;
import cool.muyucloud.netherlink.link.official.OfficialFriendService;
import cool.muyucloud.netherlink.link.service.LinkFriendService;
import cool.muyucloud.netherlink.link.service.LinkRuntimeService;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

public final class ClientFriendService {
    private final LinkFriendService backend;
    private final CompletableFuture<LinkRuntimeIdentity> runtimeReady;
    private final boolean selfPresenceSupported;
    /**
     * ClassFront：官方 Mojang 好友 API 的伴侣视图，与主后端（NLI）**并行**跑。
     *
     * <p>NLI 只能看到同样装了 NetherLink 的好友；官方 API 能看到 Mojang 社交里的全部好友，
     * 包括只装了别的整合包的人。两份列表在 {@link #refresh()} 里合并。<br>
     * 它只作为「好友名单 + 在线状态」的来源：加删好友、接受请求、加入游戏仍然只走主后端。
     * 离线 / 未登录的启动器没有 access token，这里为 {@code null}，直接降级成只用 NLI。</p>
     */
    @Nullable
    private final LinkFriendService officialBackend;

    /** 官方后端不可用时的空快照，用于 failure 兜底。 */
    private static final LinkFriendSnapshot EMPTY_OFFICIAL = new LinkFriendSnapshot(List.of(), List.of(), List.of());

    public ClientFriendService(Minecraft minecraft) {
        this(minecraft, LinkServices.current());
    }

    ClientFriendService(Minecraft minecraft, LinkService service) {
        LauncherSessionAccount account = new LauncherSessionAccount(minecraft.getUser());
        LinkContextHooks.setClientConnection(
            LinkRuntimeService.CLIENT_KEY,
            account,
            NliConstants.resolveInstanceName(),
            new MinecraftClientConnectionBridge(minecraft)
        );
        this.selfPresenceSupported = service.supports(LinkService.Capability.SELF_PRESENCE);
        this.runtimeReady = service.runtime().open(LinkRuntimeService.CLIENT_KEY);
        this.backend = service.createFriendService(LinkRuntimeService.CLIENT_KEY);
        this.officialBackend = officialView(account);
    }

    @Nullable
    private static LinkFriendService officialView(LauncherSessionAccount account) {
        if (!account.isUsable()) {
            NliConstants.LOG.debug("ClassFront skips official friend API: no Minecraft access token");
            return null;
        }
        try {
            return new OfficialFriendService(account);
        } catch (RuntimeException error) {
            NliConstants.LOG.debug("ClassFront unable to open official friend service", error);
            return null;
        }
    }

    public CompletableFuture<Snapshot> refresh() {
        return this.runtimeReady.thenCompose(identity -> {
            CompletableFuture<Snapshot> netherlink = this.backend.refresh()
                .thenApply(snapshot -> snapshot(snapshot, this.selfPresenceSupported, identity));
            LinkFriendService official = this.officialBackend;
            if (official == null) {
                return netherlink;
            }
            // 官方 API 抽风（限流 / token 过期 / 网络）不该拖垮整份好友列表 —— 出错就当没这个人。
            CompletableFuture<LinkFriendSnapshot> mojang = official.refresh()
                .exceptionally(error -> {
                    NliConstants.LOG.debug("ClassFront official friend refresh failed", error);
                    return EMPTY_OFFICIAL;
                });
            return netherlink.thenCombine(mojang, ClientFriendService::mergeOfficial);
        });
    }

    /**
     * ClassFront：把官方好友列表并进主后端的快照，按 profileId 去重。
     *
     * <p>官方来源的实例只用于展示，所以 {@code presenceId} 置空、{@code joinable} 恒 false ——
     * 走官方信令加入需要另开 {@code OfficialLinkServiceProvider} 整套 runtime，主后端仍是 NLI；
     * 让它们出现在可加入候选里只会得到一个必然失败的加入。<br>
     * 请示列表（incoming / outgoing）不合并：接受 / 拒绝都要走主后端，塞进去只会点不动。</p>
     */
    private static Snapshot mergeOfficial(Snapshot base, LinkFriendSnapshot official) {
        Map<UUID, Friend> merged = new LinkedHashMap<>();
        base.friends().forEach(friend -> merged.put(friend.profileId(), friend));
        for (LinkFriendEntry entry : official.friends()) {
            String label = displayName(entry);
            List<Instance> presences = entry.presences().stream()
                .filter(presence -> presence.status() != LinkPresenceStatus.OFFLINE)
                .map(presence -> new Instance(null, presence.status(), false, label))
                .toList();
            Friend existing = merged.get(entry.profileId());
            if (existing == null) {
                merged.put(entry.profileId(), new Friend(entry.profileId(), label, presences));
                continue;
            }
            if (presences.isEmpty()) {
                continue;
            }
            List<Instance> instances = Stream.concat(existing.instances().stream(), presences.stream())
                .sorted(INSTANCE_ORDER)
                .toList();
            merged.put(entry.profileId(), new Friend(existing.profileId(), existing.name(), instances));
        }
        List<Friend> friends = merged.values().stream().sorted(FRIEND_ORDER).toList();
        return new Snapshot(base.selfInstances(), base.selfProfileId(), base.selfName(), friends, base.incoming(), base.outgoing());
    }

    public CompletableFuture<LinkFriendSettings> settings() {
        return this.runtimeReady.thenCompose(ignored2 -> this.backend.settings());
    }

    public CompletableFuture<LinkFriendActionOutcome> add(String name) {
        return this.runtimeReady.thenCompose(ignored3 -> this.backend.add(name));
    }

    public CompletableFuture<LinkFriendActionOutcome> remove(UUID profileId) {
        return this.runtimeReady.thenCompose(ignored4 -> this.backend.remove(profileId));
    }

    public CompletableFuture<LinkFriendActionOutcome> accept(UUID profileId) {
        return this.runtimeReady.thenCompose(ignored5 -> this.backend.accept(profileId));
    }

    public CompletableFuture<LinkFriendActionOutcome> decline(UUID profileId) {
        return this.runtimeReady.thenCompose(ignored6 -> this.backend.decline(profileId));
    }

    public CompletableFuture<LinkFriendActionOutcome> revoke(UUID profileId) {
        return this.runtimeReady.thenCompose(ignored7 -> this.backend.revoke(profileId));
    }

    public CompletableFuture<LinkFriendSettings> updateSettings(LinkFriendSettings settings) {
        return this.runtimeReady.thenCompose(ignored8 -> this.backend.updateSettings(settings));
    }

    private static Snapshot snapshot(LinkFriendSnapshot snapshot, boolean includeSelfPresences, LinkRuntimeIdentity identity) {
        return new Snapshot(
            includeSelfPresences
                ? snapshot.selfPresences().stream()
                .filter(presence -> !Objects.equals(presence.presenceId(), identity.presenceId()))
                .map(ClientFriendService::instance)
                .sorted(INSTANCE_ORDER)
                .toList()
                : List.of(),
            identity.profileId(),
            identity.name(),
            friends(snapshot.friends()),
            requests(snapshot.incoming()),
            requests(snapshot.outgoing())
        );
    }

    private static List<Friend> friends(List<LinkFriendEntry> entries) {
        return entries.stream()
            .map(entry -> new Friend(
                entry.profileId(),
                displayName(entry),
                entry.presences().stream().map(ClientFriendService::instance).sorted(INSTANCE_ORDER).toList()
            ))
            .sorted(FRIEND_ORDER)
            .toList();
    }

    private static List<Request> requests(List<LinkFriendEntry> entries) {
        return entries.stream()
            .map(entry -> new Request(entry.profileId(), displayName(entry), entry.relationship()))
            .sorted(Comparator.comparing(Request::name, String.CASE_INSENSITIVE_ORDER))
            .toList();
    }

    private static String displayName(LinkFriendEntry entry) {
        return entry.name() != null && !entry.name().isBlank() ? entry.name() : entry.profileId().toString();
    }

    private static Instance instance(LinkPresence presence) {
        return new Instance(
            presence.presenceId(),
            presence.status(),
            presence.joinable(),
            presence.displayText()
        );
    }

    public record Snapshot(List<Instance> selfInstances, @Nullable UUID selfProfileId, String selfName, List<Friend> friends, List<Request> incoming, List<Request> outgoing) {
        public Snapshot(List<Friend> friends, List<Request> incoming, List<Request> outgoing) {
            this(List.of(), null, "", friends, incoming, outgoing);
        }

        public Snapshot {
            selfInstances = List.copyOf(selfInstances);
            selfName = selfName != null ? selfName : "";
            friends = List.copyOf(friends);
            incoming = List.copyOf(incoming);
            outgoing = List.copyOf(outgoing);
        }
    }

    public record Friend(UUID profileId, String name, List<Instance> instances) {
        public Friend {
            instances = List.copyOf(instances);
        }
    }

    public record Instance(@Nullable String presenceId, LinkPresenceStatus status, boolean joinable, String displayText) {
    }

    public record Request(UUID profileId, String name, LinkFriendRelationship relationship) {
    }

    private static final Comparator<Friend> FRIEND_ORDER = Comparator
        .comparingInt(ClientFriendService::friendRank)
        .thenComparing(Friend::name, String.CASE_INSENSITIVE_ORDER)
        .thenComparing(Friend::name)
        .thenComparing(Friend::profileId);

    private static final Comparator<Instance> INSTANCE_ORDER = Comparator
        .comparingInt((Instance instance) -> presenceRank(instance.status()))
        .thenComparing(instance -> instance.presenceId() != null ? instance.presenceId() : "");

    private static int friendRank(Friend friend) {
        if (friend.instances().stream().anyMatch(Instance::joinable)) {
            return 0;
        }
        return friend.instances().isEmpty() ? 2 : 1;
    }

    private static int presenceRank(LinkPresenceStatus status) {
        return switch (status) {
            case HOSTING -> 0;
            case PLAYING_REALMS -> 1;
            case PLAYING_SERVER -> 2;
            case PLAYING_OFFLINE -> 3;
            case ONLINE -> 4;
            case OFFLINE -> 5;
            case UNKNOWN -> 6;
        };
    }

}