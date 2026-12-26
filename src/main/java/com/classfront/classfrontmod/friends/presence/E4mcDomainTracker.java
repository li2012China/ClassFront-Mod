package com.classfront.classfrontmod.friends.presence;

import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 记住当前这次开放到的 e4mc 公网域名。
 *
 * <p>e4mc（{@code link.e4mc}）把分配到的域名（形如 {@code unclip-drench.jp.e4mc.link}）只作为一条
 * 聊天消息发给玩家，源码里没有暴露它的公共字段或 getter（6.x 的 {@code QuiclimeSession}
 * 把 {@code domain} 用在了局部变量上）。所以这里用两条路：</p>
 * <ol>
 *   <li>聊天消息捕获：{@link #note} 由 mixin 在 {@code ChatComponent#addMessage} 上回调，正则抓域名；</li>
 *   <li> {@code /e4mc stop}、关闭世界后主动忘记（{@link #forget}）。</li>
 * </ol>
 *
 * <p>如果玩家在 e4mc 配置里打开了 {@code hideDomainInChat}，聊天里就不会出现域名，抓不到时
 * 实例名会回落到 {@code NetherLink} / {@code LAN}。</p>
 */
public final class E4mcDomainTracker {
    /** {@code xxx.yy.e4mc.link} */
    private static final Pattern DOMAIN = Pattern.compile("[a-zA-Z0-9-]+(?:\\.[a-zA-Z0-9-]+)*\\.e4mc\\.link");
    private static volatile String domain;

    private E4mcDomainTracker() {
    }

    /** 从一条聊天文本里尝试提取 e4mc 域名。 */
    public static void note(@Nullable String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        Matcher matcher = DOMAIN.matcher(text);
        if (matcher.find()) {
            domain = matcher.group();
        }
    }

    /** 当前已知的域名。 */
    public static Optional<String> current() {
        String value = domain;
        return value == null || value.isBlank() ? Optional.empty() : Optional.of(value);
    }

    /** 停止联机 / 退出世界时调用，避免把上一次的域名算进新状态。 */
    public static void forget() {
        domain = null;
    }
}
