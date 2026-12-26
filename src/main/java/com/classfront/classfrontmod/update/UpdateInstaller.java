package com.classfront.classfrontmod.update;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 独立安装器：由 {@link UpdateManager} 从自身 jar 里抽出这个 class 文件，
 * 用游戏自带的 JVM 拉起子进程，等游戏进程退出后替换 mod jar 并清理多余的旧 jar。
 *
 * <p><b>为什么必须走子进程</b>：游戏自己删不掉正在被类加载器打开的 jar（Windows 上尤其如此），
 * 必须先让游戏退出，再由一个「跟 mod 无关」的进程来换文件。</p>
 *
 * <p>用法（照 BlockFront 的 {@code UpdateInstaller}）：</p>
 * <pre>
 *   UpdateInstaller &lt;pid&gt; &lt;oldJar&gt; &lt;stagedJar&gt; &lt;modsDir&gt; [modId]
 *   UpdateInstaller --cleanup &lt;pid&gt; &lt;keepJar&gt; &lt;modsDir&gt; &lt;modId&gt;
 * </pre>
 */
public final class UpdateInstaller {

    public static final String MODE_CLEANUP = "--cleanup";
    private static final String MODS_TOML = "META-INF/neoforge.mods.toml";
    private static final String MODS_TABLE = "[[mods]]";
    /** 等游戏进程退出的上限（毫秒）。超时也照装 —— 换文件总比卡在旧版本强。 */
    private static final long EXIT_WAIT_MILLIS = 120_000L;
    private static final int DELETE_RETRIES = 60;
    private static final long RETRY_DELAY_MILLIS = 500L;

    private UpdateInstaller() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 5 && MODE_CLEANUP.equals(args[0])) {
            cleanup(Long.parseLong(args[1]), Path.of(args[2]), Path.of(args[3]), args[4]);
            return;
        }
        if (args.length != 4 && args.length != 5) {
            log("Usage: UpdateInstaller <pid> <oldJar> <stagedJar> <modsDir> [modId]");
            log("       UpdateInstaller --cleanup <pid> <keepJar> <modsDir> <modId>");
            System.exit(2);
        }

        long pid = Long.parseLong(args[0]);
        Path oldJar = Path.of(args[1]);
        Path staged = Path.of(args[2]);
        Path modsDir = Path.of(args[3]);
        String modId = args.length == 5 ? args[4] : null;

        log("Waiting for game process " + pid + " to exit...");
        if (!waitForExit(pid)) {
            log("The game is still running after " + (EXIT_WAIT_MILLIS / 1000L) + "s, installing anyway.");
        }

        log("Removing old jar '" + oldJar + "'...");
        if (!Files.exists(oldJar)) {
            log("The old jar was not found at that path, nothing to remove.");
        } else if (!retryDelete(oldJar)) {
            log("Failed to remove the old jar. The staged update remains at '" + staged + "'.");
            System.exit(1);
        }

        Path target = modsDir.resolve(staged.getFileName());
        log("Installing '" + staged + "' to '" + target + "'...");
        // 先把新 jar 挪到位，再删多余的旧 jar —— 顺序反了会出现「旧的新都没了」
        Files.move(staged, target, StandardCopyOption.REPLACE_EXISTING);
        log("Update installed successfully.");
        if (modId != null) {
            removeOtherJars(modsDir, target, modId);
        }
    }

    private static void cleanup(long pid, Path keepJar, Path modsDir, String modId) throws InterruptedException {
        log("Waiting for game process " + pid + " to exit...");
        if (!waitForExit(pid)) {
            log("The game is still running after " + (EXIT_WAIT_MILLIS / 1000L) + "s, cleaning up anyway.");
        }
        removeOtherJars(modsDir, keepJar, modId);
    }

    /** 删掉 mods 目录里「声明了同一个 modId 但不是刚装上的那个」的 jar（重名残留）。 */
    public static int removeOtherJars(Path dir, Path keep, String modId) throws InterruptedException {
        int removed = 0;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*.jar")) {
            for (Path jar : stream) {
                if (!Files.isRegularFile(jar) || isSameFile(jar, keep) || !declaresMod(jar, modId)) {
                    continue;
                }
                log("Removing leftover jar '" + jar + "'...");
                if (retryDelete(jar)) {
                    removed++;
                } else {
                    log("Failed to remove leftover jar '" + jar + "'.");
                }
            }
        } catch (IOException e) {
            log("Failed to scan '" + dir + "' for leftover jars: " + e);
        }
        return removed;
    }

    /**
     * 这个 jar 是不是声明了指定 modId？读 {@code META-INF/neoforge.mods.toml}，
     * 找 {@code [[mods]]} 段下的 {@code modId}（值可能带 {@code #hash} 后缀，要剥掉）。
     */
    public static boolean declaresMod(Path jar, String modId) {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry entry = zip.getEntry(MODS_TOML);
            if (entry == null) {
                return false;
            }
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8))) {
                boolean inMods = false;
                String line;
                while ((line = reader.readLine()) != null) {
                    String trimmed = line.trim();
                    if (trimmed.startsWith("[")) {
                        inMods = trimmed.replace(" ", "").startsWith(MODS_TABLE);
                    } else if (inMods && trimmed.startsWith("modId")) {
                        int eq = trimmed.indexOf('=');
                        if (eq < 0) {
                            continue;
                        }
                        String value = trimmed.substring(eq + 1).trim();
                        int hash = value.indexOf('#');
                        if (hash >= 0) {
                            value = value.substring(0, hash).trim();
                        }
                        if (value.length() >= 2) {
                            value = value.substring(1, value.length() - 1);
                        }
                        if (value.equals(modId)) {
                            return true;
                        }
                    }
                }
            }
        } catch (RuntimeException | IOException e) {
            return false;
        }
        return false;
    }

    private static boolean isSameFile(Path a, Path b) {
        try {
            return Files.exists(b) && Files.isSameFile(a, b);
        } catch (IOException e) {
            return a.toAbsolutePath().normalize().equals(b.toAbsolutePath().normalize());
        }
    }

    private static boolean waitForExit(long pid) throws InterruptedException {
        long deadline = System.currentTimeMillis() + EXIT_WAIT_MILLIS;
        while (System.currentTimeMillis() < deadline) {
            Optional<ProcessHandle> handle = ProcessHandle.of(pid);
            if (handle.isEmpty() || !handle.get().isAlive()) {
                return true;
            }
            Thread.sleep(500L);
        }
        return false;
    }

    private static boolean retryDelete(Path path) throws InterruptedException {
        for (int i = 0; i < DELETE_RETRIES; i++) {
            try {
                Files.deleteIfExists(path);
                return true;
            } catch (IOException e) {
                Thread.sleep(RETRY_DELAY_MILLIS);
            }
        }
        return false;
    }

    private static void log(String message) {
        System.out.println("[ClassFront Updater] " + message);
    }
}
