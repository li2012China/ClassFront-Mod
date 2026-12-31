package com.classfront.classfrontmod.client.hud;

import com.mojang.math.Axis;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;

/**
 * 受击方向提示（重制版）：准星周围一圈平滑的弧形方向指示。
 *
 * <p>视觉：在准星周围以攻击者方位为中心画一段由亮到淡的弧线（外发光 + 主弧 + 亮芯），
 * 出现时略微向外扩散并快速淡出；同方向短时间内的多次命中合并为一次，避免叠成一坨。</p>
 *
 * <p>方向由服务端算好（相对受害者视角的水平偏航角 + 俯仰角），见
 * {@code ClientboundDamagePacket}。</p>
 */
public final class DamageDirectionHud {

    private static final List<Indicator> ACTIVE = new ArrayList<>();
    /** 指示存活时间（毫秒）。 */
    private static final long DURATION_MS = 1500L;
    /** 弧形半张角（度）。 */
    private static final float ARC_HALF_SPAN = 24.0F;
    /** 分段数：每段约 2° 并互相重叠，旋转后的矩形拼成一条顺滑弧线。 */
    private static final int SEGMENTS = 24;

    private DamageDirectionHud() {
    }

    /** 收到服务端受击方向包。 */
    public static void onDamage(float relYaw, float pitch) {
        long now = System.currentTimeMillis();
        // 同方向 0.35 秒内的重复命中：刷新时间并更新角度，不新增一条
        for (Indicator ind : ACTIVE) {
            float diff = Mth.wrapDegrees(ind.relYaw - relYaw);
            if (now - ind.spawn < 350L && Math.abs(diff) < 14.0F) {
                ind.relYaw = relYaw;
                ind.pitch = pitch;
                ind.spawn = now;
                ClientHealthTracker.hitFlash = 1.0F;
                return;
            }
        }
        ACTIVE.add(new Indicator(relYaw, pitch, now));
        ClientHealthTracker.hitFlash = 1.0F;
    }

    public static void render(GuiGraphics gfx, DeltaTracker delta) {
        if (com.classfront.classfrontmod.client.match.DeathCamController.hideHud()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) {
            return;
        }
        long now = System.currentTimeMillis();
        ACTIVE.removeIf(ind -> now - ind.spawn > DURATION_MS);
        if (ACTIVE.isEmpty()) {
            return;
        }
        int cx = gfx.guiWidth() / 2;
        int cy = gfx.guiHeight() / 2;
        // 半径随窗口高度自适应：高分屏/大窗口下离准星更远，不挡视野
        float radius = Mth.clamp(Math.min(gfx.guiWidth(), gfx.guiHeight()) * 0.14F + 18.0F, 46.0F, 96.0F);

        for (Indicator ind : ACTIVE) {
            float life = Mth.clamp((now - ind.spawn) / (float) DURATION_MS, 0.0F, 1.0F);
            // 出现瞬间的淡入 + 剩余时间的淡出（平滑曲线）
            float alpha = Math.min(Mth.clamp(life / 0.08F, 0.0F, 1.0F), Mth.clamp((1.0F - life) / 0.45F, 0.0F, 1.0F));
            if (alpha <= 0.01F) {
                continue;
            }
            // 轻微向外扩散
            float r = radius + 10.0F * life;
            float pitchOff = Mth.clamp(ind.pitch * 0.55F, -36.0F, 36.0F);
            float centerY = cy - pitchOff;

            // 外发光层
            drawArc(gfx, cx, centerY, r, ind.relYaw, 9.0F, 0xFFB32020, alpha * 0.16F);
            // 主弧
            drawArc(gfx, cx, centerY, r, ind.relYaw, 4.2F, 0xFFE03636, alpha * 0.78F);
            // 亮芯
            drawArc(gfx, cx, centerY, r, ind.relYaw, 1.5F, 0xFFFFDDDD, alpha * 0.92F);
        }
    }

    /**
     * 画一段以 {@code centerAngle} 为中心、半张角 {@link #ARC_HALF_SPAN} 的弧。
     * 每段的透明度按距中心的归一化距离做平滑衰减（中间最亮、两端淡出）。
     */
    private static void drawArc(GuiGraphics gfx, float cx, float cy, float radius,
                                float centerAngle, float thickness, int rgb, float alpha) {
        float step = (ARC_HALF_SPAN * 2.0F) / SEGMENTS;
        for (int i = 0; i < SEGMENTS; i++) {
            float t = (i + 0.5F) / SEGMENTS;            // 0..1
            float angle = centerAngle - ARC_HALF_SPAN + t * ARC_HALF_SPAN * 2.0F;
            // 平滑窗：中间 1，两端 0（sin(pi*t) 的平方让边缘更柔和）
            float window = Mth.sin(t * Mth.PI);
            window = window * window;
            int a = (int) (alpha * window * 255.0F);
            if (a <= 2) {
                continue;
            }
            int color = (a << 24) | (rgb & 0xFFFFFF);
            // 每段沿切向的宽度：覆盖 step 对应的弦长并略微重叠
            float halfWidth = (float) (radius * Math.tan(Math.toRadians(step * 0.55)) ) + 0.6F;
            float halfThick = thickness * (0.65F + 0.35F * window);
            gfx.pose().pushPose();
            gfx.pose().translate(cx, cy, 0.0F);
            gfx.pose().mulPose(Axis.ZP.rotationDegrees(angle));
            gfx.fill((int) Math.floor(-halfWidth), (int) Math.floor(-radius - halfThick),
                    (int) Math.ceil(halfWidth), (int) Math.ceil(-radius + halfThick), color);
            gfx.pose().popPose();
        }
    }

    private static final class Indicator {
        float relYaw;
        float pitch;
        long spawn;

        Indicator(float relYaw, float pitch, long spawn) {
            this.relYaw = relYaw;
            this.pitch = pitch;
            this.spawn = spawn;
        }
    }
}
