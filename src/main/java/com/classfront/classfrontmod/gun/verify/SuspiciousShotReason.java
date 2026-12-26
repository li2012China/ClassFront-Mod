package com.classfront.classfrontmod.gun.verify;

/**
 * 射击被服务端拒绝的原因枚举。
 * countsTowardsKick() 区分两类：
 * - 真作弊指标（客户端无法通过正常网络抖动触发）→ 计入踢出阈值；
 * - 预测/同步抖动常见来源 → 只写日志，不计数（否则正常玩家会被误踢）。
 */
public enum SuspiciousShotReason {
    FIRE_RATE(true),            // 射速超限
    INVALID_SPREAD(true),       // 散布超过武器合法区间
    INVALID_PELLET_SET(true),   // 弹丸数量不符
    PREDICTION_TOO_FAR(false),  // 预测 tick 超限（延迟抖动可触发）
    INVALID_POSITION(false),    // 眼睛位置偏差（传送/同步抖动可触发）
    CANNOT_SHOOT(false),        // 换弹中 / 无枪 / 无弹（客户端预测与服务端状态短暂不一致）
    INVALID_TRAJECTORY(false);  // 弹道不一致（伤害按服务端重放应用，虚报无收益）

    private final boolean counts;

    SuspiciousShotReason(boolean counts) {
        this.counts = counts;
    }

    /** 是否计入踢出阈值。 */
    public boolean countsTowardsKick() {
        return counts;
    }
}
