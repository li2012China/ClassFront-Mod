package com.classfront.classfrontmod.item.client;

import com.classfront.classfrontmod.item.GrenadeItem;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;

/**
 * 客户端「拉栓烹饪」状态机，对应 BlockFront 的 {@code eQ}。
 *
 * <p>右键按住 → {@link #start} 并记录起始；每 tick {@link #tick} 累加；松手 → 投出后
 * {@link #reset}。取消条件（照 {@code eQ.f}）：手上不再是那颗雷 / 死亡 / 正在换弹 /
 * 烹饪满引信（握爆，直接复位，不投也不消耗）。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class GrenadeCooking {

    private static boolean cooking = false;
    private static boolean underhand = false;
    private static int cookedTicks = 0;
    @Nullable
    private static GrenadeItem current = null;

    private GrenadeCooking() {
    }

    public static boolean isCooking() {
        return cooking;
    }

    /** {@code true} = 下手轻抛，{@code false} = 上手重抛。 */
    public static boolean isUnderhand() {
        return underhand;
    }

    public static int cookedTicks() {
        return cookedTicks;
    }

    @Nullable
    public static GrenadeItem current() {
        return current;
    }

    public static void start(GrenadeItem grenade, boolean underhandMode) {
        cooking = true;
        current = grenade;
        underhand = underhandMode;
        cookedTicks = 0;
    }

    /** 取消 / 投出后复位（不消耗手雷）。 */
    public static void reset() {
        cooking = false;
        current = null;
        cookedTicks = 0;
    }

    /** 烹饪进度 0..1，HUD 进度条用。 */
    public static float progress() {
        if (!cooking || current == null) {
            return 0.0F;
        }
        int fuse = current.fuseTicks();
        return fuse <= 0 ? 0.0F : Mth.clamp((float) cookedTicks / fuse, 0.0F, 1.0F);
    }

    /**
     * 每客户端 tick 调用（对应 {@code eQ.f}）。
     *
     * @param reloading 玩家是否正在换弹（换弹中不能捏雷）
     */
    public static void tick(LocalPlayer player, boolean reloading) {
        if (!cooking) {
            return;
        }
        ItemStack held = player.getMainHandItem();
        if (player.isDeadOrDying() || current == null || held.getItem() != current || reloading) {
            reset();
            return;
        }
        cookedTicks++;
        if (cookedTicks >= current.fuseTicks()) {
            reset();   // 握爆：超时直接复位（手雷留在手里，下一次重新捏）
        }
    }
}
