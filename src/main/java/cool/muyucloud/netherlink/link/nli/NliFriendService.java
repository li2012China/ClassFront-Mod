package cool.muyucloud.netherlink.link.nli;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import cool.muyucloud.netherlink.NliConstants;
import cool.muyucloud.netherlink.link.hook.LinkContextHooks;
import cool.muyucloud.netherlink.link.model.*;
import cool.muyucloud.netherlink.link.service.LinkFriendService;
import org.jetbrains.annotations.Nullable;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

final class NliFriendService implements LinkFriendService {
    /** ClassFront：好友网络与「接受好友请求」恒为开，任何写入都被改写成这一对值。 */
    private static final LinkFriendSettings ENABLED = new LinkFriendSettings(true, true);
    /** 每个 runtimeKey 只校正后端一次；失败也不再重试（下次启动会再来一遍）。 */
    private static final Set<String> ENSURED = ConcurrentHashMap.newKeySet();

    private final String runtimeKey;
    private final NliApiClient api;
    private final NliRuntimeService runtimes;

    NliFriendService(String runtimeKey, NliApiClient api, NliRuntimeService runtimes) {
        this.runtimeKey = runtimeKey;
        this.api = api;
        this.runtimes = runtimes;
    }

    @Override
    public CompletableFuture<LinkFriendSnapshot> refresh() {
        this.ensureEnabled();
        return this.runtimes.session(this.runtimeKey)
            .thenCompose(session -> this.api.get("v1/friends", session.token(), this.minecraftToken()))
            .thenApply(this::snapshot);
    }

    @Override
    public CompletableFuture<LinkFriendSettings> settings() {
        return this.runtimes.session(this.runtimeKey)
            .thenCompose(session -> this.api.get("v1/friends/settings", session.token(), this.minecraftToken()))
            .thenApply(NliFriendService::settings)
            .thenCompose(current -> current.friendsEnabled() && current.acceptInvites()
                ? CompletableFuture.completedFuture(current)
                : this.updateSettings(ENABLED));
    }

    /**
     * ClassFront：设置界面已删除，这里顺手把后端的两项纠正回「开」。
     * 挂在这里是因为设置页没了之后没人再主动写配置，而 refresh 是一定会跑的路径。
     */
    private void ensureEnabled() {
        if (!ENSURED.add(this.runtimeKey)) {
            return;
        }
        this.settings().exceptionally(error -> {
            NliConstants.LOG.debug("Failed to force NetherLink friend settings on", error);
            return null;
        });
    }

    @Override
    public CompletableFuture<LinkFriendActionOutcome> add(String name) {
        JsonObject body = new JsonObject();
        body.addProperty("name", name);
        return this.mutate("v1/friends/requests", body);
    }

    @Override
    public CompletableFuture<LinkFriendActionOutcome> remove(UUID profileId) {
        return this.runtimes.session(this.runtimeKey)
            .thenCompose(session -> this.api.delete(path("v1/friends/", profileId), session.token(), this.minecraftToken()))
            .thenApply(ignored1 -> success(null, LinkOfficialSyncStatus.SUCCESS));
    }

    @Override
    public CompletableFuture<LinkFriendActionOutcome> accept(UUID profileId) {
        return this.mutate(path("v1/friends/requests/", profileId), null);
    }

    @Override
    public CompletableFuture<LinkFriendActionOutcome> decline(UUID profileId) {
        return this.deleteRequest(profileId);
    }

    @Override
    public CompletableFuture<LinkFriendActionOutcome> revoke(UUID profileId) {
        return this.deleteRequest(profileId);
    }

    @Override
    public CompletableFuture<LinkFriendSettings> updateSettings(LinkFriendSettings settings) {
        // ClassFront：忽略入参 —— 好友网络与「接受好友请求」永远是开，不允许被关掉。
        JsonObject body = new JsonObject();
        body.addProperty("friendsEnabled", true);
        body.addProperty("acceptInvites", true);
        return this.runtimes.session(this.runtimeKey)
            .thenCompose(session -> this.api.put("v1/friends/settings", session.token(), body, this.minecraftToken()))
            .thenApply(ignored -> ENABLED);
    }

    private static LinkFriendSettings settings(JsonObject json) {
        return new LinkFriendSettings(
            json.has("friendsEnabled") && !json.get("friendsEnabled").isJsonNull() && json.get("friendsEnabled").getAsBoolean(),
            json.has("acceptInvites") && !json.get("acceptInvites").isJsonNull() && json.get("acceptInvites").getAsBoolean()
        );
    }

    private CompletableFuture<LinkFriendActionOutcome> deleteRequest(UUID profileId) {
        return this.runtimes.session(this.runtimeKey)
            .thenCompose(session -> this.api.delete(path("v1/friends/requests/", profileId), session.token(), this.minecraftToken()))
            .thenApply(ignored2 -> success(null, LinkOfficialSyncStatus.SUCCESS));
    }

    private CompletableFuture<LinkFriendActionOutcome> mutate(String path, JsonObject body) {
        return this.runtimes.session(this.runtimeKey)
            .thenCompose(session -> this.api.post(path, session.token(), body, this.minecraftToken()))
            .thenApply(json -> {
                String relation = NliApiClient.string(json, "relationship", "");
                LinkFriendRelationship relationship = switch (relation) {
                    case "ACCEPTED" -> LinkFriendRelationship.FRIEND;
                    case "REQUESTED" -> LinkFriendRelationship.OUTGOING;
                    default -> null;
                };
                return success(relationship, officialSync(json));
            });
    }

    private String minecraftToken() {
        return LinkContextHooks.require(this.runtimeKey).account().getMcToken();
    }

    private LinkFriendSnapshot snapshot(JsonObject root) {
        List<LinkPresence> selfPresences = presences(array(root, "selfPresences"));
        List<LinkFriendEntry> friends = entries(array(root, "friends"), LinkFriendRelationship.FRIEND, true);
        List<LinkFriendEntry> incoming = entries(array(root, "incomingRequests"), LinkFriendRelationship.INCOMING, false);
        List<LinkFriendEntry> outgoing = entries(array(root, "outgoingRequests"), LinkFriendRelationship.OUTGOING, false);
        return new LinkFriendSnapshot(selfPresences, friends, incoming, outgoing);
    }

    private List<LinkFriendEntry> entries(JsonArray array, LinkFriendRelationship relationship, boolean includePresence) {
        List<LinkFriendEntry> entries = new ArrayList<>();
        for (JsonElement element : array) {
            if (!element.isJsonObject()) continue;
            JsonObject object = element.getAsJsonObject();
            UUID profileId = UUID.fromString(NliApiClient.requiredString(object, "profileId"));
            List<LinkPresence> presences = includePresence ? presences(array(object, "presences")) : List.of();
            entries.add(new LinkFriendEntry(profileId, NliApiClient.nullableString(object, "name"), relationship, presences));
        }
        return List.copyOf(entries);
    }

    private List<LinkPresence> presences(JsonArray array) {
        List<LinkPresence> result = new ArrayList<>();
        for (JsonElement element : array) {
            if (!element.isJsonObject()) continue;
            JsonObject object = element.getAsJsonObject();
            result.add(new LinkPresence(
                NliApiClient.requiredString(object, "presenceId"),
                status(NliApiClient.requiredString(object, "status")),
                object.has("joinable") && object.get("joinable").getAsBoolean(),
                NliApiClient.string(object, "displayText", ""),
                NliApiClient.nullableString(object, "sessionId"),
                NliApiClient.nullableString(object, "endpoint"),
                instant(object, "updatedAt"),
                instant(object, "expiresAt")
            ));
        }
        return List.copyOf(result);
    }

    private static LinkPresenceStatus status(String value) {
        return switch (value) {
            case "HOSTING" -> LinkPresenceStatus.HOSTING;
            case "ONLINE" -> LinkPresenceStatus.ONLINE;
            case "IN_GAME" -> LinkPresenceStatus.PLAYING_OFFLINE;
            case "OFFLINE" -> LinkPresenceStatus.OFFLINE;
            default -> LinkPresenceStatus.UNKNOWN;
        };
    }

    private static @Nullable Instant instant(JsonObject object, String key) {
        String value = NliApiClient.nullableString(object, key);
        return value != null ? Instant.parse(value) : null;
    }

    private static JsonArray array(JsonObject object, String key) {
        return object.has(key) && object.get(key).isJsonArray() ? object.getAsJsonArray(key) : new JsonArray();
    }

    private static String path(String prefix, UUID profileId) {
        return prefix + URLEncoder.encode(profileId.toString(), StandardCharsets.UTF_8);
    }

    private static LinkOfficialSyncStatus officialSync(JsonObject response) {
        return switch (NliApiClient.string(response, "officialSync", "SKIPPED")) {
            case "SUCCESS" -> LinkOfficialSyncStatus.SUCCESS;
            case "FAILED" -> LinkOfficialSyncStatus.FAILED;
            case "UNSUPPORTED" -> LinkOfficialSyncStatus.UNSUPPORTED;
            default -> LinkOfficialSyncStatus.SKIPPED;
        };
    }

    private static LinkFriendActionOutcome success(LinkFriendRelationship relationship, LinkOfficialSyncStatus sync) {
        return new LinkFriendActionOutcome(LinkFriendActionResult.SUCCESS, relationship, sync, null);
    }
}
