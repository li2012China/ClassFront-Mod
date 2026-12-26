package com.classfront.classfrontmod.match;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * 征服模式的占领点，对应 BlockFront 的 {@code sK}。
 *
 * <p>只覆写三处，而这三点决定了整个模式的攻防手感：</p>
 * <ol>
 *   <li>{@link #canCapture} —— 不过滤任何实体（原版会过滤掉某些兵种）；</li>
 *   <li>{@link #onNoContest} —— <b>渐进回退</b>：每 2 <b>ST</b>（≈2.1 秒）减 1，
 *       满进度 12 需要 24 ST ≈ <b>25.2 秒</b>退完。
 *       基类的「立即归零」会让夺回一半的点瞬间丢失，攻防完全没有拉锯感；</li>
 *   <li>{@link #getCurrentOwner} —— 渲染/HUD 上显示的占领者是「正在争夺的队 > 有进度的推进队」。</li>
 * </ol>
 */
public class CapturePoint extends CapturePointBase {

    /** 回退间隔：每 2 ST（≈2.1 秒）减 1 —— 满进度 12 退完要 24 ST ≈ 25.2 秒。 */
    private static final int DECAY_INTERVAL = 2;
    private int decayCounter;

    public CapturePoint(Vec3 center, String title) {
        super(center, title);
    }

    @Override
    protected boolean canCapture(@NotNull LivingEntity entity) {
        return true;
    }

    /**
     * ★ 渐进回退。
     *
     * <p>{@code team != null && team.equals(owner)} 表示守方还在点里（没占到优势但也没被赶走）——
     * 这种情况进度直接归零；点内空无一人时每 2 ST（≈2.1 秒）掉 1 点，给对方留下回防窗口。</p>
     */
    @Override
    protected void onNoContest(@Nullable MatchTeam team) {
        if (team != null && team.equals(owner)) {
            progress = 0;
            decayCounter = 0;
        } else if (progress > 0 && ++decayCounter >= DECAY_INTERVAL) {
            decayCounter = 0;
            progress--;
        }
    }

    @Override
    @Nullable
    public MatchTeam getCurrentOwner() {
        MatchTeam t = capturing;
        return t != null ? t : (progress > 0 ? lastProgressTeam : null);
    }
}
