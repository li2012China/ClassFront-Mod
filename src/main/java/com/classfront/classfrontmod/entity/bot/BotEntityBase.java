package com.classfront.classfrontmod.entity.bot;

import com.classfront.classfrontmod.entity.RecruitEntity;
import com.classfront.classfrontmod.match.DominationGameMode;
import com.classfront.classfrontmod.match.MatchManager;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * AI 实体的基类（BlockFront 的 {@code nF}）。
 *
 * <p>职责就两件：</p>
 * <ol>
 *   <li><b>持有对局引用</b> —— Bot 的一切「去哪、打谁」都由所属对局决定。</li>
 *   <li><b>生命周期托管</b> —— 由对局生成的 Bot，在对局结束后必须自动消失，
 *       否则重进存档 / chunk 重载时会留下一堆无主的兵站在地图上。</li>
 * </ol>
 *
 * <p><b>与 BF 的一处有意偏离</b>：BF 的 {@code nF.c()} 是「在专用服务器上，只要
 * {@code match == null} 就 {@code discard()}」。我们不行 —— 本模组的 Bot 也能用刷怪蛋
 * 在自由玩法里放出来（那时根本没有对局）。所以这里改成<b>只对「由对局生成的」生效</b>：
 * {@link #bindMatch} 时记一个 {@code bound} 标记，没绑过的 Bot 永不自毁。</p>
 *
 * <p>另外 {@link #knockback} 被重写为空（照 BF）：Bot 被打不后退，站得更稳，
 * 也让「压枪走位」的表现不会被击退打断。</p>
 */
public abstract class BotEntityBase extends PathfinderMob {

    @Nullable
    private DominationGameMode match;
    /** 是否由对局生成（决定要不要在对局结束后自毁）。 */
    private boolean bound;

    protected BotEntityBase(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
    }

    // ---------------------------------------------------------------- 导航

    /**
     * 用 {@link BotPathNavigation} 换掉默认导航 —— 只有它把「关着的门」当成可通行节点。
     *
     * <p>原版 {@code GroundPathNavigation} 的 {@code canOpenDoors} 恒为 false，
     * 导致门不进路径、AI 也就不可能开门。详见 {@link BotPathNavigation} 的类注释。</p>
     */
    @Override
    protected PathNavigation createNavigation(Level level) {
        return new BotPathNavigation(this, level);
    }

    // ---------------------------------------------------------------- 对局绑定

    @Nullable
    public DominationGameMode match() {
        return match;
    }

    /**
     * 绑定到一场对局。传 null = 解绑。
     *
     * @param mode 对局；非 null 时同时置 {@code bound = true}
     */
    public void bindMatch(@Nullable DominationGameMode mode) {
        this.match = mode;
        if (mode != null) {
            this.bound = true;
        }
    }

    public boolean boundToMatch() {
        return bound;
    }

    /** 绑定的对局是否还活着（对局可能被手动停掉，manager 里的实例也会换）。 */
    public boolean matchActive() {
        if (match == null) {
            return false;
        }
        MatchManager manager = MatchManager.get();
        return manager.isRunning() && manager.mode() == match;
    }

    // ---------------------------------------------------------------- 生命周期

    @Override
    public void baseTick() {
        super.baseTick();
        if (!(this.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        if (bound && !matchActive()) {
            // 对局没了：别留残兵（BF 是 logError + discard）
            this.discard();
            return;
        }
        this.tickBot(serverLevel);
    }

    /** 服务端每 tick 的 Bot 自身逻辑；子类可覆写（{@link RecruitEntity} 用它推进感知与记忆）。 */
    protected void tickBot(@Nullable ServerLevel level) {
    }

    /** Bot 不自然消失（BF 的 {@code checkDespawn()} 是空的）。 */
    @Override
    public void checkDespawn() {
    }

    /** Bot 不击退（BF 的 {@code nK.knockback} 是空的）。 */
    @Override
    public void knockback(double strength, double x, double z) {
    }

    @Override
    public boolean isPickable() {
        return super.isPickable() && !this.isDeadOrDying();
    }

    @Override
    protected void pushEntities() {
        if (!this.isDeadOrDying()) {
            super.pushEntities();
        }
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("BotBoundToMatch", bound);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        // 对局引用没法从 NBT 还原（对局是内存对象），只恢复「曾由对局生成」这个事实 ——
        // 下一次 baseTick 会因为 matchActive() 为 false 而自毁，正是我们想要的行为。
        this.bound = tag.getBoolean("BotBoundToMatch");
    }
}
