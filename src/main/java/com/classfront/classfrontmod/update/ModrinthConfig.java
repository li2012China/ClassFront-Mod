package com.classfront.classfrontmod.update;

import net.minecraft.SharedConstants;

import java.util.List;

/**
 * 更新检查源的配置：Modrinth 公开 API。
 *
 * <p>对应 BlockFront 里 {@code ky.a(String)} 那个「私有云基址」的角色 —— 这里没有私有云，
 * 权威判定完全交给 Modrinth 的版本列表：项目 slug、User-Agent、接受的发布通道、当前运行环境。</p>
 *
 * <p><b>User-Agent 是硬性要求</b>：Modrinth API 对没有 UA 的请求会返回 403 或直接限流，
 * 检查请求必须带上 {@link #USER_AGENT}。</p>
 */
public final class ModrinthConfig {

    /** 项目 slug（项目页 {@code https://modrinth.com/mod/classfront}）。 */
    public static final String PROJECT_SLUG = "classfront";
    /** Modrinth v2 API 基址。 */
    public static final String API_BASE = "https://api.modrinth.com/v2";
    /** Modrinth 要求每个请求都带 UA，否则 403 / 限流。 */
    public static final String USER_AGENT = "ClassFront-Updater/1.0 (mod: classfrontmod; +https://modrinth.com/mod/classfront)";
    /** 接受的发布通道：release / beta / alpha（想只收正式版就去掉后两个）。 */
    public static final List<String> ACCEPT_CHANNELS = List.of("release", "beta", "alpha");
    /**
     * 下载主机的白名单：Modrinth 的文件 CDN 就这一个。
     *
     * <p>凡不在这个名单里的下载链接一律拒收（{@code fail.unverified}）—— 这是防投毒的第一道闸，
     * 跟 SHA-512 校验一起构成完整性保证，不要为了「省事」放宽。</p>
     */
    public static final List<String> ALLOWED_HOSTS = List.of("cdn.modrinth.com");

    private ModrinthConfig() {
    }

    /** 当前加载器（本项目只有 NeoForge 版）。 */
    public static String loader() {
        return "neoforge";
    }

    /** 当前游戏版本，例如 {@code 1.21.1}（运行期取，不硬编码）。 */
    public static String gameVersion() {
        return SharedConstants.getCurrentVersion().getName();
    }
}
