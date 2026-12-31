package com.classfront.classfrontmod.client.hud;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * 客户端血量追踪器：在每个 client tick 末维护「上一 tick / 本 tick」的血量快照，
 * 供 HUD 渲染做平滑插值；同时维护两条受伤反馈通道 ——
 * <ul>
 *   <li>{@code damageFlash}：由<b>血量差</b>驱动（每损失 1 点血累积 0.1，上限 0.8，约 8 秒衰减完毕）；</li>
 *   <li>{@code hitFlash}：由<b>事件</b>驱动（中弹 = 满闪 1.0，子弹擦身 = +0.05），随时间平滑归零。</li>
 * </ul>
 *
 * <p>「中弹」信号来自 {@link DamageDirectionHud#onDamage}（服务端受击方向包），「擦弹」来自
 * {@code BulletTracerManager} 的近距离呼啸判定。</p>
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class ClientHealthTracker {

    /** 伤害闪烁上限。 */
    private static final float MAX_FLASH = 0.8F;
    /** 每 tick 衰减量：0.8 ÷ 0.005 = 160 tick ≈ 8 秒。 */
    private static final float DECAY_STEP = 0.005F;
    /** 每损失 1 点血累积的闪烁量。 */
    private static final float PER_HP_LOST = 0.1F;

    /** 本 tick 血量快照。 */
    public static float currentHealth;
    /** 上 tick 血量快照（插值用）。 */
    public static float previousHealth = 0.0F;
    /** 伤害闪烁 0..0.8。 */
    public static float damageFlash;
    /** 上 tick 伤害闪烁（插值用）。 */
    public static float prevDamageFlash = 0.0F;
    /** 命中 / 擦弹闪烁。 */
    public static float hitFlash;
    /** 上 tick 命中闪烁（插值用）。 */
    public static float prevHitFlash = 0.0F;

    private ClientHealthTracker() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) {
            clearCaches();
            return;
        }
        // 阵亡 / 死亡镜头期间清空受击红晕：否则死亡时累积的 damageFlash 要衰减 8 秒，
        // 整个转场镜头都会蒙上一层全屏红色。
        if (player.isDeadOrDying()
                || com.classfront.classfrontmod.client.match.DeathCinematic.active()) {
            damageFlash = 0.0F;
            prevDamageFlash = 0.0F;
            hitFlash = 0.0F;
            prevHitFlash = 0.0F;
            previousHealth = 0.0F;
            currentHealth = 0.0F;
            return;
        }

        prevDamageFlash = damageFlash;
        // ★ 血量下降 = 受伤：按差值累积伤害闪烁
        if (previousHealth > currentHealth) {
            damageFlash += PER_HP_LOST * (previousHealth - currentHealth);
        }

        previousHealth = currentHealth;
        currentHealth = player.getHealth();                 // ★ 刷新快照

        if (damageFlash > MAX_FLASH) {
            damageFlash = MAX_FLASH;
        } else if (damageFlash > 0.0F) {
            damageFlash -= DECAY_STEP;
            if (damageFlash < 0.0F) {
                damageFlash = 0.0F;
            }
        }

        prevHitFlash = hitFlash;
        hitFlash = Mth.lerp(0.05F, hitFlash, 0.0F);        // 命中闪烁平滑归零
    }

    /** 切世界 / 玩家消失时把缓存全部归零，避免回到主菜单或新世界时残留上一局的闪烁。 */
    public static void clearCaches() {
        currentHealth = 0.0F;
        previousHealth = 0.0F;
        damageFlash = 0.0F;
        prevDamageFlash = 0.0F;
        hitFlash = 0.0F;
        prevHitFlash = 0.0F;
    }
}
