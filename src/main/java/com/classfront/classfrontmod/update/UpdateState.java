package com.classfront.classfrontmod.update;

/**
 * 更新流程的状态机（对应 BlockFront 的 {@code ky$a}）。
 *
 * <pre>
 * IDLE ──开始下载──&gt; PREPARING ──&gt; DOWNLOADING ──&gt; VERIFYING ──校验通过──&gt; READY ──安装──&gt; (关游戏)
 *                        │              │              │
 *                        └──────────────┴──────────────┴──────────────&gt; FAILED ──重试──&gt; PREPARING
 * </pre>
 */
public enum UpdateState {
    /** 空闲：还没开始下载（可能已经检测到新版本，也可能没有）。 */
    IDLE,
    /** 正在取下载参数 / 准备落盘。 */
    PREPARING,
    /** 正在下载。 */
    DOWNLOADING,
    /** 下载完成，正在算 SHA-512 比对。 */
    VERIFYING,
    /** 校验通过，可以安装了。 */
    READY,
    /** 失败：原因见 {@code UpdateManager#failKey()}。 */
    FAILED
}
