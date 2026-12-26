package com.classfront.classfrontmod.client.hud;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.client.match.DominationClientState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * 客户端耐力（stamina）系统：不另起 UI，只劫持原版<b>饥饿值</b>来门控疾跑 ——
 * 耐力耗尽 → 食物设为 1（原版禁止疾跑）；耐力 &gt; 5 → 食物设为 20（放开疾跑），
 * 中间的 0&lt;stamina≤5 缓冲带刻意不动食物。
 *
 * <p>HUD 上只在血量框顶边画一条 1px 细线（见 {@link HealthHud}）。</p>
 *
 * <p>⚠️ {@code FoodLevel} 的语义已被耐力完全接管，任何依赖饥饿的机制都不要再读它。</p>
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class MatchHud {

    /** 耐力上限。 */
    public static final float MAX = 20.0F;

    private static float stamina = MAX;
    /** 上 tick 耐力（插值用，初值=满）。 */
    private static float prevStamina = MAX;
    /** 上 tick 是否在地面（检测起跳用）。 */
    private static boolean wasOnGround = true;

    private MatchHud() {
    }

    public static float getStamina() {
        return stamina;
    }

    public static float getSmoothedStamina(float partialTick) {
        return Mth.lerp(partialTick, prevStamina, stamina);
    }

    /** 外部扣减接口（如下落伤害等），下限 0。 */
    public static void drain(float amount) {
        stamina -= amount;
        if (stamina < 0.0F) {
            stamina = 0.0F;
        }
    }

    /** 每次起跳消耗。 */
    public static final float JUMP_DRAIN = 0.3F;

    /** 疾跑消耗。 */
    private static float sprintDrain() {
        return 0.1F;
    }

    /** 恢复：站立 / 走动 0.15，蹲下 0.2（比原版节奏更慢）。 */
    private static float regen(LocalPlayer player) {
        return player.isShiftKeyDown() ? 0.2F : 0.15F;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) {
            stamina = MAX;
            prevStamina = MAX;
            return;
        }
        tickStamina(player);
    }

    private static void tickStamina(LocalPlayer player) {
        prevStamina = stamina;
        // ★ !creative && !spectator 才视为「真实玩家」
        boolean enabled = !player.isCreative() && !player.isSpectator();

        if (enabled && DominationClientState.active()) {
            // ── 用饥饿值门控原版疾跑 ───────────────────────
            if (stamina <= 0.0F) {
                player.setSprinting(false);
                player.getFoodData().setFoodLevel(1);            // 原版：食物不足 → 不能疾跑
            } else if (stamina > 5.0F) {
                player.getFoodData().setFoodLevel(20);           // 放开原版疾跑条件
            }
            // ⚠ 0 < stamina <= 5 区间：刻意不动 FoodLevel（缓冲带）

            // ── 起跳消耗：由地面离地且仍有向上速度 = 跳跃（非走落/跌落）──
            boolean onGround = player.onGround();
            if (!onGround && wasOnGround && player.getDeltaMovement().y > 0.0F) {
                drain(JUMP_DRAIN);
            }
            wasOnGround = onGround;

            if (player.isSprinting()) {
                if (stamina > 0.0F) {
                    stamina -= sprintDrain();
                }
            } else if (stamina < MAX) {
                stamina += regen(player);
            } else if (stamina > MAX) {
                stamina = MAX;
            }
        } else {
            stamina = MAX;                                       // ★ 不在局内/创造/旁观 → 恒满
            player.getFoodData().setFoodLevel(20);
            wasOnGround = player.onGround();
        }
    }
}
