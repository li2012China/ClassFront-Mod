package com.classfront.classfrontmod.client.match;

import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 原来的「死亡镜头 + 重生倒计时」已移除：对局中玩家生命归零会先进入倒地（DBNO，见服务端
 * {@code DownedManager} 与客户端 {@link DownedClientState}），由 Sable 布娃娃把视角绑定到
 * 「尸体」；彻底死亡后客户端直接请求重生，不再播放镜头与倒计时。
 *
 * <p>这里只保留两样兼容入口：</p>
 * <ul>
 *   <li>{@link #hideHud()}：委托给 {@link DownedClientState#hideHud()}（倒地期间隐藏战斗 HUD）；</li>
 *   <li>{@link DeathSubPhase} / {@link #subPhase()} / {@link #deathPoint()}：旧布娃娃系统
 *       （{@code CorpsePart} 的回退渲染）仍引用这些符号，现在恒为「无」。</li>
 * </ul>
 */
public final class DeathCamController {

    /** 旧死亡镜头的子阶段；现在恒为 {@link #NONE}。 */
    public enum DeathSubPhase {
        NONE,
        FIRST_PERSON,
        CLOSEUP,
        ORBIT
    }

    private DeathCamController() {
    }

    /** 兼容旧调用：已无状态需要清理。 */
    public static void reset(Minecraft mc) {
    }

    /** 是否隐藏常规战斗 HUD：倒地期间为 true（倒地界面由 DownedHud 负责绘制）。 */
    public static boolean hideHud() {
        return DownedClientState.hideHud();
    }

    /** 旧死亡镜头子阶段：已删除，恒为 {@link DeathSubPhase#NONE}。 */
    public static DeathSubPhase subPhase() {
        return DeathSubPhase.NONE;
    }

    /** 旧死亡镜头圆心：已删除，恒为 null。 */
    @Nullable
    public static Vec3 deathPoint() {
        return null;
    }
}
