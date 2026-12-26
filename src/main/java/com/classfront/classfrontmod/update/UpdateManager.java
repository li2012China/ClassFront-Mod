package com.classfront.classfrontmod.update;

import com.classfront.classfrontmod.ClassFrontMod;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 更新总调度：检查 → 下载 → 校验 → 安装 → 清理（对应 BlockFront 的 {@code ky}）。
 *
 * <p><b>检查源是 Modrinth 公开 API</b>（{@link ModrinthConfig}），没有私有后端：
 * 客户端按固定节奏问一次版本列表，筛出「匹配当前加载器 + 游戏版本 + 接受通道」的最新版本，
 * 用<b>版本号解析比较</b>（不是字典序）判定有没有更新。</p>
 *
 * <p>安全三件套（缺一即失败，别放宽）：</p>
 * <ul>
 *   <li>下载链接必须 https 且主机在 {@link ModrinthConfig#ALLOWED_HOSTS}；</li>
 *   <li>体积 ≤ 512 MB；</li>
 *   <li>下载后算 SHA-512，与 Modrinth 给的 {@code hashes.sha512} 比对。</li>
 * </ul>
 *
 * <p>子类只负责三件事：游戏目录在哪（{@link #gameDir()}）、怎么退出（{@link #shutdown()}）、
 * 发现更新时怎么提示（{@link #onUpdateFound()}）。</p>
 */
public abstract class UpdateManager {

    /** 检查间隔（tick）：6000 tick ≈ 5 分钟。 */
    private static final int CHECK_INTERVAL = 6000;
    /** 单次检查/元数据请求的重试次数。 */
    private static final int RETRY_ATTEMPTS = 4;
    /** 下载体积上限 512 MB。 */
    private static final long MAX_FILE_SIZE = 512L * 1024L * 1024L;
    private static final int CONNECT_TIMEOUT = 8000;
    private static final int READ_TIMEOUT = 15000;
    private static final int BUFFER_SIZE = 64 * 1024;
    /** 版本号切分：一串数字 或 一串字母。 */
    private static final Pattern VERSION_TOKEN = Pattern.compile("(\\d+)|([a-zA-Z]+)");

    private final AtomicBoolean checking = new AtomicBoolean(false);
    private final AtomicBoolean working = new AtomicBoolean(false);

    private volatile UpdateState state = UpdateState.IDLE;
    private volatile long downloadedBytes;
    private volatile long totalBytes;
    @Nullable
    private volatile String failKey = null;
    @Nullable
    private volatile Path staged = null;

    private volatile boolean available = false;
    private volatile String newVersion = currentVersion();
    @Nullable
    private volatile String fileUrl = null;
    @Nullable
    private volatile String fileName = null;
    @Nullable
    private volatile String sha512 = null;
    private volatile long fileSize;

    /** 首检立即执行，之后每 {@value #CHECK_INTERVAL} tick 一次。 */
    private int checkCounter = 1;

    protected UpdateManager() {
        Thread cleanup = new Thread(this::cleanupLeftovers, "ClassFront-Update-Cleanup");
        cleanup.setDaemon(true);
        cleanup.start();
    }

    // ---------------------------------------------------------------- 查询

    public UpdateState state() {
        return this.state;
    }

    /** 是否已经检测到新版本（入口界面据此拦截）。 */
    public boolean isAvailable() {
        return this.available;
    }

    /** 最新版本号（没检测到时就是当前版本）。 */
    @NotNull
    public String version() {
        return this.newVersion;
    }

    public long downloadedBytes() {
        return this.downloadedBytes;
    }

    public long totalBytes() {
        return this.totalBytes;
    }

    @Nullable
    public String failKey() {
        return this.failKey;
    }

    public boolean busy() {
        UpdateState s = this.state;
        return s == UpdateState.PREPARING || s == UpdateState.DOWNLOADING || s == UpdateState.VERIFYING;
    }

    // ---------------------------------------------------------------- 检查

    /** 每 tick 调一次：到点就开一条后台线程去问 Modrinth。 */
    public void onUpdate() {
        if (this.checkCounter-- <= 0) {
            this.checkCounter = CHECK_INTERVAL;
            if (this.checking.compareAndSet(false, true)) {
                new Thread(new Checker(this), "ClassFront-Update-Check").start();
            }
        }
    }

    /** 手动触发一次检查（界面「重试」用）。 */
    public void checkNow() {
        this.checkCounter = CHECK_INTERVAL;
        if (this.checking.compareAndSet(false, true)) {
            new Thread(new Checker(this), "ClassFront-Update-Check").start();
        }
    }

    // ---------------------------------------------------------------- 下载

    /** 开始下载（对应 {@code ky#cm}）。 */
    public void prepare() {
        if (!this.working.compareAndSet(false, true)) {
            return;
        }
        this.failKey = null;
        this.downloadedBytes = 0L;
        this.totalBytes = 0L;
        this.setState(UpdateState.PREPARING);
        Thread thread = new Thread(this::download, "ClassFront-Update-Download");
        thread.setDaemon(true);
        thread.start();
    }

    private void download() {
        try {
            String url = this.fileUrl;
            String hash = this.sha512;
            long size = this.fileSize;
            // ① 参数完整性：缺一不可，且体积要在上限内
            if (url == null || url.isBlank() || hash == null || hash.isEmpty()
                    || size <= 0L || size > MAX_FILE_SIZE) {
                this.fail("classfrontmod.screen.update.fail.unverified");
                return;
            }
            // ② 链接白名单：https + cdn.modrinth.com + 文件名为干净的 .jar
            URI uri = new URI(url);
            String name = safeFileName(uri);
            if (name == null) {
                name = safeFileName(this.fileName);   // URL 路径不好取时用 API 给的 filename（同样要合规）
            }
            if (!isAllowedHost(uri) || name == null) {
                ClassFrontMod.LOGGER.warn("[Update] Refusing download from '{}'.", url);
                this.fail("classfrontmod.screen.update.fail.unverified");
                return;
            }

            Path dir = stagingDir();
            Files.createDirectories(dir);
            Path part = dir.resolve(name + ".part");
            this.totalBytes = size;
            this.setState(UpdateState.DOWNLOADING);

            // ③ 边下边算 SHA-512
            MessageDigest digest = MessageDigest.getInstance("SHA-512");
            long written = downloadToFile(uri, part, digest);
            this.setState(UpdateState.VERIFYING);
            String actual = hex(digest.digest());
            if (written == size && actual.equalsIgnoreCase(hash)) {
                Path target = dir.resolve(name);
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
                this.staged = target;
                this.setState(UpdateState.READY);
                ClassFrontMod.LOGGER.info("[Update] Downloaded and verified update jar '{}'.", name);
                return;
            }
            Files.deleteIfExists(part);
            ClassFrontMod.LOGGER.warn("[Update] Hash mismatch ({} bytes, {}).", written, actual);
            this.fail("classfrontmod.screen.update.fail.verify");
        } catch (Exception e) {
            ClassFrontMod.LOGGER.error("[Update] Failed to download the update.", e);
            this.fail("classfrontmod.screen.update.fail.download");
        } finally {
            this.working.set(false);
        }
    }

    // ---------------------------------------------------------------- 安装

    /** 安装已就绪的更新（对应 {@code ky#co}）：拉起安装器 → 退出游戏。 */
    public void install() {
        Path ready = this.staged;
        if (this.state != UpdateState.READY || ready == null) {
            return;
        }
        try {
            Path current = currentJar();
            if (current == null) {
                // 开发环境（classes 目录，不是 jar）：装不了，保留暂存包，直接退出
                ClassFrontMod.LOGGER.info("[Update] Not running from a mod jar (dev environment), "
                        + "shutting down without installing. Staged update left at '{}'.", ready);
                this.shutdown();
                return;
            }
            Process installer = launchInstaller(ready.getParent(), String.valueOf(ProcessHandle.current().pid()),
                    current.toString(), ready.toString(), current.getParent().toString(), ClassFrontMod.MODID);
            if (installer == null) {
                this.fail("classfrontmod.screen.update.fail.install");
                return;
            }
            ClassFrontMod.LOGGER.info("[Update] Installer launched (pid {}), shutting down to install...",
                    installer.pid());
            this.shutdown();
        } catch (Exception e) {
            ClassFrontMod.LOGGER.error("[Update] Failed to launch the update installer.", e);
            this.fail("classfrontmod.screen.update.fail.install");
        }
    }

    /**
     * 把 {@link UpdateInstaller} 从自己的 jar 里抽到一个临时目录，用游戏自带的 JVM 拉起它。
     *
     * <p>安装器只依赖 JDK，不依赖任何 MC / NeoForge 类 —— 这样它能在游戏进程退出之后独立干活。</p>
     */
    @Nullable
    private static Process launchInstaller(@NotNull Path parent, @NotNull String... args) throws IOException {
        Path installerDir = parent.resolve("installer");
        String className = UpdateInstaller.class.getName();
        String resource = className.replace('.', '/') + ".class";
        Path target = installerDir.resolve(resource);
        Files.createDirectories(target.getParent());

        try (InputStream in = UpdateManager.class.getResourceAsStream("/" + resource)) {
            if (in == null) {
                return null;
            }
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }

        boolean windows = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");
        Path bin = Path.of(System.getProperty("java.home"), "bin");
        Path java = bin.resolve(windows ? "javaw.exe" : "java");
        if (!Files.exists(java)) {
            java = bin.resolve(windows ? "java.exe" : "java");
        }

        List<String> command = new ArrayList<>();
        command.add(java.toString());
        command.add("-cp");
        command.add(installerDir.toString());
        command.add(className);
        command.addAll(List.of(args));
        return new ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(parent.resolve("installer.log").toFile())
                .start();
    }

    // ---------------------------------------------------------------- 清理

    /** 启动时跑一次：清掉上次没装完的下载残留，以及 mods 目录里重复的同名 mod jar。 */
    private void cleanupLeftovers() {
        try {
            removeOrphanedDownloads();
            removeDuplicateModJars();
        } catch (Exception e) {
            ClassFrontMod.LOGGER.error("[Update] Failed to clean up leftover update files.", e);
        }
    }

    private void removeOrphanedDownloads() throws IOException {
        Path dir = stagingDir();
        if (!Files.isDirectory(dir)) {
            return;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*.{jar,part}")) {
            for (Path file : stream) {
                if (!Files.isRegularFile(file)) {
                    continue;
                }
                try {
                    Files.delete(file);
                    ClassFrontMod.LOGGER.info("[Update] Removed orphaned download '{}'.", file.getFileName());
                } catch (IOException e) {
                    ClassFrontMod.LOGGER.info("[Update] Could not remove orphaned download '{}' ({}).",
                            file.getFileName(), e.getMessage());
                }
            }
        }
    }

    /** mods 目录里凡是「声明了同一个 modId 但不是当前这个 jar」的，都删掉。 */
    private void removeDuplicateModJars() throws IOException {
        Path current = currentJar();
        if (current == null || current.getParent() == null) {
            return;
        }
        Path modsDir = current.getParent();
        boolean inUse = false;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(modsDir, "*.jar")) {
            for (Path jar : stream) {
                if (!Files.isRegularFile(jar) || isSameFile(jar, current)
                        || !UpdateInstaller.declaresMod(jar, ClassFrontMod.MODID)) {
                    continue;
                }
                try {
                    Files.delete(jar);
                    ClassFrontMod.LOGGER.info("[Update] Removed leftover mod jar '{}'.", jar.getFileName());
                } catch (IOException e) {
                    inUse = true;
                    ClassFrontMod.LOGGER.info("[Update] Leftover mod jar '{}' is in use, "
                            + "it will be removed when the game exits.", jar.getFileName());
                }
            }
        }
        if (inUse) {
            // 正在被占用：注册一个 shutdown hook，等游戏退出后再让安装器清
            Path dir = stagingDir();
            String pid = String.valueOf(ProcessHandle.current().pid());
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try {
                    launchInstaller(dir, UpdateInstaller.MODE_CLEANUP, pid,
                            current.toString(), modsDir.toString(), ClassFrontMod.MODID);
                } catch (Exception ignored) {
                    // 退出阶段的清理失败不值得打扰玩家
                }
            }, "ClassFront-Update-Cleanup-Exit"));
        }
    }

    // ---------------------------------------------------------------- 子类钩子

    /** 游戏目录（{@code .minecraft} 或服务端目录）。 */
    @NotNull
    protected abstract Path gameDir();

    /** 退出游戏，让安装器能换文件。 */
    protected abstract void shutdown();

    /** 发现新版本时回调（客户端弹通知、服务端打日志）。 */
    protected abstract void onUpdateFound();

    /** 状态变化回调（界面刷新用）。 */
    protected void onStateChanged(@NotNull UpdateState newState) {
    }

    // ---------------------------------------------------------------- 内部

    private void setState(@NotNull UpdateState next) {
        this.state = next;
        this.onStateChanged(next);
    }

    private void fail(@NotNull String key) {
        this.failKey = key;
        this.setState(UpdateState.FAILED);
    }

    /** 下载暂存目录：{@code <gameDir>/classfront/updates}。 */
    @NotNull
    private Path stagingDir() {
        return this.gameDir().resolve("classfront").resolve("updates");
    }

    private long downloadToFile(@NotNull URI uri, @NotNull Path target, @NotNull MessageDigest digest)
            throws IOException {
        long written = 0L;
        HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection();
        connection.setRequestProperty("User-Agent", ModrinthConfig.USER_AGENT);
        connection.setConnectTimeout(CONNECT_TIMEOUT);
        connection.setReadTimeout(READ_TIMEOUT);
        try (InputStream in = connection.getInputStream()) {
            try (OutputStream out = Files.newOutputStream(target)) {
                byte[] buffer = new byte[BUFFER_SIZE];
                int read;
                while ((read = in.read(buffer)) > 0) {
                    out.write(buffer, 0, read);
                    digest.update(buffer, 0, read);
                    written += read;
                    this.downloadedBytes = written;
                }
            }
        }
        return written;
    }

    /** 主机白名单 + https（防投毒第一道闸）。 */
    private static boolean isAllowedHost(@NotNull URI uri) {
        String host = uri.getHost();
        return "https".equals(uri.getScheme()) && host != null && ModrinthConfig.ALLOWED_HOSTS.contains(host);
    }

    /** 从 URL 路径里取文件名：必须是干净的 {@code *.jar}。 */
    @Nullable
    private static String safeFileName(@NotNull URI uri) {
        String path = uri.getPath();
        if (path == null || path.isEmpty()) {
            return null;
        }
        return safeFileName(URLDecoder.decode(path.substring(path.lastIndexOf('/') + 1), StandardCharsets.UTF_8));
    }

    /** 文件名合规检查：{@code *.jar} 且不含路径分隔符 / 上级引用。 */
    @Nullable
    private static String safeFileName(@Nullable String name) {
        if (name == null || !name.endsWith(".jar")
                || name.contains("..") || name.contains("/") || name.contains("\\")) {
            return null;
        }
        return name;
    }

    private static boolean isSameFile(@NotNull Path a, @NotNull Path b) {
        try {
            return Files.exists(b) && Files.isSameFile(a, b);
        } catch (IOException e) {
            return a.toAbsolutePath().normalize().equals(b.toAbsolutePath().normalize());
        }
    }

    @NotNull
    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            out.append(String.format("%02x", b));
        }
        return out.toString();
    }

    // ---------------------------------------------------------------- 当前版本 / jar

    /**
     * 当前运行的 mod jar；开发环境（classes 目录）返回 {@code null}。
     *
     * <p>不用 {@code ModList} 是故意的：这里只要「自己这个文件在哪」，CodeSource 更直接，
     * 而且开发环境下它天然是目录，正好当作「不是 jar」的判定依据。</p>
     */
    @Nullable
    public static Path currentJar() {
        try {
            var source = UpdateManager.class.getProtectionDomain().getCodeSource();
            if (source == null || source.getLocation() == null) {
                return null;
            }
            Path path = Path.of(source.getLocation().toURI());
            return Files.isRegularFile(path) && path.toString().endsWith(".jar") ? path : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 当前版本号：从 {@code META-INF/neoforge.mods.toml} 里读（运行期解析，不是硬编码常量）。
     *
     * <p>jar 里读 zip 条目，开发环境读 classpath 资源，两条路都能拿到。读不到就退化成 {@code 0.0.0}
     * —— 那样任何正式版本都会比它新，宁可误报更新也不能卡住不更新。</p>
     */
    @NotNull
    public static String currentVersion() {
        String fromJar = readVersion(currentJar());
        if (fromJar != null) {
            return fromJar;
        }
        try (InputStream in = UpdateManager.class.getResourceAsStream("/META-INF/neoforge.mods.toml")) {
            return in == null ? "0.0.0" : parseVersion(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            return "0.0.0";
        }
    }

    @Nullable
    private static String readVersion(@Nullable Path jar) {
        if (jar == null) {
            return null;
        }
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry entry = zip.getEntry("META-INF/neoforge.mods.toml");
            if (entry == null) {
                return null;
            }
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8))) {
                return parseVersion(readAll(reader));
            }
        } catch (Exception e) {
            return null;
        }
    }

    @NotNull
    private static String parseVersion(@NotNull String toml) {
        for (String line : toml.split("\n")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("version")) {
                continue;
            }
            int eq = trimmed.indexOf('=');
            if (eq < 0) {
                continue;
            }
            String value = trimmed.substring(eq + 1).trim();
            if (value.length() >= 2 && (value.startsWith("\"") || value.startsWith("'"))) {
                value = value.substring(1, value.length() - 1);
            }
            if (!value.isEmpty()) {
                return value;
            }
        }
        return "0.0.0";
    }

    @NotNull
    private static String readAll(@NotNull BufferedReader reader) throws IOException {
        StringBuilder out = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) {
            out.append(line).append('\n');
        }
        return out.toString();
    }

    // ---------------------------------------------------------------- 版本号比较

    /**
     * 版本号比较：<b>按段解析，不是字典序</b>。
     *
     * <p>Modrinth 的版本号是 {@code 0.9.0.35b} 这种非 semver 字符串 —— 字典序会把 {@code 35}
     * 判成小于 {@code 9}，必须一段段拆开比。</p>
     *
     * @return &gt;0 表示 a 比 b 新
     */
    public static int compareVersion(@NotNull String a, @NotNull String b) {
        List<String> left = tokens(a);
        List<String> right = tokens(b);
        int n = Math.max(left.size(), right.size());
        for (int i = 0; i < n; i++) {
            String sa = i < left.size() ? left.get(i) : "0";
            String sb = i < right.size() ? right.get(i) : "0";
            boolean da = Character.isDigit(sa.charAt(0));
            boolean db = Character.isDigit(sb.charAt(0));
            if (da && db) {
                int x = Integer.parseInt(sa);
                int y = Integer.parseInt(sb);
                if (x != y) {
                    return Integer.compare(x, y);
                }
            } else if (da != db) {
                // 数字段（正式版）比字母段（预览版）新：35 > 35b
                return da ? 1 : -1;
            } else {
                int rank = channelRank(sa) - channelRank(sb);
                if (rank != 0) {
                    return Integer.compare(rank, 0);
                }
            }
        }
        return 0;
    }

    private static List<String> tokens(@NotNull String version) {
        List<String> out = new ArrayList<>();
        Matcher matcher = VERSION_TOKEN.matcher(version.trim());
        while (matcher.find()) {
            out.add(matcher.group());
        }
        return out;
    }

    /** 通道排序：正式 &gt; beta &gt; alpha &gt; 其它。 */
    private static int channelRank(@NotNull String letters) {
        return switch (letters.toLowerCase(Locale.ROOT)) {
            case "release", "" -> 3;
            case "beta", "b" -> 2;
            case "alpha", "a" -> 1;
            default -> 0;
        };
    }

    // ---------------------------------------------------------------- HTTP

    /** 带 UA 与超时的 GET，返回响应体（非 2xx 抛 {@link HttpStatusException}）。 */
    @NotNull
    private static String fetch(@NotNull URI uri) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection();
        connection.setRequestProperty("User-Agent", ModrinthConfig.USER_AGENT);
        connection.setConnectTimeout(CONNECT_TIMEOUT);
        connection.setReadTimeout(READ_TIMEOUT);
        int code = connection.getResponseCode();
        if (code < 200 || code >= 300) {
            throw new HttpStatusException(code, "Modrinth returned HTTP " + code + " for " + uri);
        }
        try (InputStream in = connection.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /**
     * 带重试的 GET：网络抖动 / 5xx / 429 限流时退避重来；
     * 4xx（项目不存在、请求参数不对）不重试 —— 重试也不会变好，只会白白挨限流。
     */
    @NotNull
    private static String fetchWithRetry(@NotNull URI uri) throws IOException, InterruptedException {
        IOException last = null;
        for (int attempt = 0; attempt < RETRY_ATTEMPTS; attempt++) {
            if (attempt > 0) {
                Thread.sleep(5000L + (long) (Math.random() * 25000.0));
            }
            try {
                return fetch(uri);
            } catch (IOException e) {
                last = e;
                if (e instanceof HttpStatusException status && status.code() < 500 && status.code() != 429) {
                    throw e;
                }
                ClassFrontMod.LOGGER.warn("[Update] Request attempt {}/{} failed ({}).",
                        attempt + 1, RETRY_ATTEMPTS, e.getMessage());
            }
        }
        throw last;
    }

    /** 带 HTTP 状态码的 IO 异常，用来区分「该重试」和「别再试了」。 */
    private static final class HttpStatusException extends IOException {
        private final int code;

        private HttpStatusException(int code, String message) {
            super(message);
            this.code = code;
        }

        private int code() {
            return this.code;
        }
    }

    // ---------------------------------------------------------------- 检查线程

    /** 拉取 Modrinth 版本列表并判定（对应 {@code ky$b}）。 */
    public static final class Checker implements Runnable {

        @NotNull
        private final UpdateManager manager;

        public Checker(@NotNull UpdateManager manager) {
            this.manager = manager;
        }

        @Override
        public void run() {
            try {
                String current = currentVersion();
                JsonArray versions = queryVersions();
                JsonObject best = pickLatest(versions);
                if (best == null) {
                    ClassFrontMod.LOGGER.info("[Update] No matching version on Modrinth for {} {}.",
                            ModrinthConfig.loader(), ModrinthConfig.gameVersion());
                    return;
                }
                JsonObject file = pickPrimary(best.getAsJsonArray("files"));
                if (file == null) {
                    return;
                }
                JsonObject hashes = file.getAsJsonObject("hashes");
                String latest = best.get("version_number").getAsString();
                String hash = hashes == null || !hashes.has("sha512")
                        ? null : hashes.get("sha512").getAsString();
                String url = file.has("url") ? file.get("url").getAsString() : null;
                long size = file.has("size") ? file.get("size").getAsLong() : 0L;
                String name = file.has("filename") ? file.get("filename").getAsString() : null;

                ClassFrontMod.LOGGER.info("[Update] Latest '{}' (current '{}').", latest, current);
                if (compareVersion(latest, current) <= 0) {
                    return;
                }
                this.manager.available = true;
                this.manager.newVersion = latest;
                this.manager.fileUrl = url;
                this.manager.fileName = name;
                this.manager.sha512 = hash;
                this.manager.fileSize = size;
                this.manager.onUpdateFound();
            } catch (HttpStatusException e) {
                // 404 基本等于「这个项目还没发布」：说清楚，别让日志看起来像网络故障
                ClassFrontMod.LOGGER.warn("[Update] Modrinth project '{}' is not reachable (HTTP {}).",
                        ModrinthConfig.PROJECT_SLUG, e.code());
            } catch (IOException e) {
                ClassFrontMod.LOGGER.warn("[Update] Failed to check for updates: {}", e.getMessage());
            } catch (InterruptedException e) {
                ClassFrontMod.LOGGER.warn("[Update] Update check was interrupted.");
            } catch (URISyntaxException e) {
                ClassFrontMod.LOGGER.warn("[Update] Invalid URI for update check.");
            } catch (RuntimeException e) {
                ClassFrontMod.LOGGER.warn("[Update] Unexpected response from Modrinth: {}", e.getMessage());
            } finally {
                this.manager.checking.set(false);
            }
        }

        @NotNull
        private static JsonArray queryVersions() throws URISyntaxException, IOException, InterruptedException {
            String loaders = encodeJsonList(List.of(ModrinthConfig.loader()));
            String gameVersions = encodeJsonList(List.of(ModrinthConfig.gameVersion()));
            URI uri = new URI(ModrinthConfig.API_BASE + "/project/" + ModrinthConfig.PROJECT_SLUG
                    + "/version?loaders=" + loaders + "&game_versions=" + gameVersions
                    + "&include_changelog=false");
            return JsonParser.parseString(fetchWithRetry(uri)).getAsJsonArray();
        }

        @NotNull
        private static String encodeJsonList(@NotNull List<String> values) {
            JsonArray array = new JsonArray();
            for (String value : values) {
                array.add(new JsonPrimitive(value));
            }
            return java.net.URLEncoder.encode(array.toString(), StandardCharsets.UTF_8);
        }

        /** 筛掉不匹配的版本，按 {@code date_published} 取最新。 */
        @Nullable
        private static JsonObject pickLatest(@NotNull JsonArray versions) {
            JsonObject best = null;
            for (JsonElement element : versions) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject version = element.getAsJsonObject();
                if (!hasValue(version.getAsJsonArray("loaders"), ModrinthConfig.loader())
                        || !hasValue(version.getAsJsonArray("game_versions"), ModrinthConfig.gameVersion())
                        || !ModrinthConfig.ACCEPT_CHANNELS.contains(version.get("version_type").getAsString())) {
                    continue;
                }
                if (best == null || version.get("date_published").getAsString()
                        .compareTo(best.get("date_published").getAsString()) > 0) {
                    best = version;
                }
            }
            return best;
        }

        private static boolean hasValue(@Nullable JsonArray array, @NotNull String value) {
            return array != null && array.contains(new JsonPrimitive(value));
        }

        /** 取 primary 文件，没有就取第一个。 */
        @Nullable
        private static JsonObject pickPrimary(@Nullable JsonArray files) {
            if (files == null || files.isEmpty()) {
                return null;
            }
            JsonObject fallback = null;
            for (JsonElement element : files) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject file = element.getAsJsonObject();
                if (fallback == null) {
                    fallback = file;
                }
                if (file.has("primary") && file.get("primary").getAsBoolean()) {
                    return file;
                }
            }
            return fallback;
        }
    }
}
