package com.classfront.classfrontmod.client.hud;

import com.classfront.classfrontmod.client.match.BulletTracerManager;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/**
 * 子弹擦身而过的微弱屏闪（红晕）。强度由 {@code BulletTracerManager#whizzIntensity()}
 * 驱动，每 tick 衰减 —— 对应 BlockFront 受击追踪里的 {@code cl}（这里只取很小一份，
 * 不抢"真正受伤"那层红晕的戏）。
 */
public final class TracerHud {

    private TracerHud() {
    }

    public static void render(GuiGraphics gfx, DeltaTracker delta) {
        if (com.classfront.classfrontmod.client.match.DeathCamController.hideHud()) return;
        float i = BulletTracerManager.whizzIntensity(delta.getGameTimeDeltaTicks());
        if (i <= 0.01F) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui) {
            return;
        }
        int alpha = (int) (i * 55);
        int color = (alpha << 24) | 0xCC2222;   // 淡红全屏晕
        gfx.fill(0, 0, gfx.guiWidth(), gfx.guiHeight(), color);
    }
}
