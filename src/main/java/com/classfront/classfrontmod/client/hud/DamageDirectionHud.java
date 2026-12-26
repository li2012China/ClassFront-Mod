package com.classfront.classfrontmod.client.hud;

import com.mojang.math.Axis;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;

/**
 * 受击方向提示：被击中时在准星周围画一个指向攻击者的红色箭头，随时间淡出。
 *
 * <p>方向由服务端算好（相对受害者视角的水平偏航角 + 俯仰角），见
 * {@code ClientboundDamagePacket}。这里只负责把箭头摆在准星周围的对应方位。</p>
 */
public final class DamageDirectionHud {

    private static final List<Indicator> ACTIVE = new ArrayList<>();
    /** 箭头从出现到完全淡出（毫秒）。 */
    private static final long FADE_MS = 1400L;
    /** 箭头离准星的半径（像素）。 */
    private static final float RADIUS = 52F;

    private DamageDirectionHud() {
    }

    /** 收到服务端受击方向包。 */
    public static void onDamage(float relYaw, float pitch) {
        ACTIVE.add(new Indicator(relYaw, pitch, System.currentTimeMillis()));
        // ★ 中弹：满闪（命中 / 擦弹闪烁通道）
        ClientHealthTracker.hitFlash = 1.0F;
    }

    public static void render(GuiGraphics gfx, DeltaTracker delta) {
        if (com.classfront.classfrontmod.client.match.DeathCamController.hideHud()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) {
            return;
        }
        long now = System.currentTimeMillis();
        int cx = gfx.guiWidth() / 2;
        int cy = gfx.guiHeight() / 2;
        ACTIVE.removeIf(ind -> now - ind.spawn > FADE_MS);

        for (Indicator ind : ACTIVE) {
            float life = (now - ind.spawn) / (float) FADE_MS;   // 0..1
            float alpha = 1.0F - life;
            int a = (int) (alpha * 235);
            int color = (a << 24) | 0xFF3333;                    // 红 + alpha
            // 俯仰：攻击者偏上时指示应往屏幕上方挪（cy 减小），偏下时往下（cy 增大）。
            // 原写法 cy + pitchOff 把上下也反了。
            float pitchOff = Mth.clamp(ind.pitch * 0.4F, -42F, 42F);
            gfx.pose().pushPose();
            gfx.pose().translate(cx, cy - pitchOff, 0);
            gfx.pose().mulPose(Axis.ZP.rotationDegrees(ind.relYaw));
            // 箭头指向"上"（= 受害者正前方）：杆 + 箭头头部，旋转后即指向攻击者方位
            gfx.fill(-2, (int) (-RADIUS), 2, (int) (-RADIUS + 16), color);        // 杆
            gfx.fill(-9, (int) (-RADIUS - 13), 9, (int) (-RADIUS + 3), color);    // 头
            gfx.pose().popPose();
        }
    }

    private record Indicator(float relYaw, float pitch, long spawn) {
    }
}
