package cool.muyucloud.netherlink.link;

import cool.muyucloud.netherlink.link.nli.NliLinkService;

import java.util.concurrent.CompletableFuture;

/** Global backend selection point used by game-facing code. */
public final class LinkServices {
    private static volatile LinkService service = NliLinkService.INSTANCE;
    private static volatile CompletableFuture<Void> transition = CompletableFuture.completedFuture(null);

    private LinkServices() {
    }

    /**
     * Returns the active service.
     *
     * @throws IllegalStateException while an asynchronous backend transition is in progress
     */
    public static LinkService current() {
        if (!transition.isDone()) {
            throw new IllegalStateException("LinkService is switching backends");
        }
        return service;
    }

    /**
     * Shuts down the active backend and installs {@code nextService} after cleanup succeeds.
     * Concurrent transitions are rejected; callers should wait for the returned future before
     * starting operations on the new backend.
     *
     * <p>ClassFront：原先这里会把任何非 NLI 的请求都抛异常（当年为了彻底锁死后端）。
     * 现在官方 API 与主后端并行工作，锁已经取消 —— 不过客户端仍然默认出 NLI，
     * 因为只有它支持开房间 / P2P 加入。</p>
     */
    public static synchronized CompletableFuture<Void> use(LinkService nextService) {
        LinkService previous = service;
        if (previous == nextService) {
            return transition;
        }
        if (!transition.isDone()) {
            return CompletableFuture.failedFuture(new IllegalStateException("A LinkService transition is already in progress"));
        }
        transition = previous.shutdown().thenRun(() -> service = nextService);
        return transition;
    }
}
