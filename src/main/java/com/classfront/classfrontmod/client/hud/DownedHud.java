package com.classfront.classfrontmod.client.hud;

import com.classfront.classfrontmod.client.match.DownedClientInput;
import com.classfront.classfrontmod.client.match.DownedClientState;
import com.classfront.classfrontmod.client.match.DominationClientState;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.Locale;
import java.util.UUID;

/**
 * 倒地（DBNO）HUD —— 精简版，贴屏幕最底部（参考 3A 射击游戏的倒地交互条）：
 * <ul>
 *   <li><b>自己倒地</b>：底部只有一条细的挣扎倒计时条 + 秒数；有救援/拖动/呼救时才显示一行状态；
 *       最底下一条极小的按键提示。不再画大面板、倒地血格、长段说明。</li>
 *   <li><b>附近有倒地同队队友</b>：显示目标名字与一行操作提示（[F] 救援 / 按住右键拖动），
 *       救援中显示进度条。</li>
 * </ul>
 */
public final class DownedHud {

    private static final int COLOR_BAR = 0xFFF2F2F2;
    private static final int COLOR_BAR_BG = 0x55FFFFFF;
    private static final int COLOR_RED = 0xFFE05A4F;
    private static final int COLOR_TEXT = 0xFFF2F2F2;
    private static final int COLOR_DIM = 0x99FFFFFF;
    private static final int COLOR_NAME = 0xFFFFD37A;
    private static final int COLOR_GREEN = 0xFF3DDC84;
    private static final int COLOR_CALL = 0xFFFF6B5E;
    /** 随时间变暗的平滑进度（0=刚倒地，1=快死）。 */
    private static float darkness;

    private DownedHud() {
    }

    public static void render(GuiGraphics gfx, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.options.hideGui || !DominationClientState.active()
                || com.classfront.classfrontmod.client.match.DeathCinematic.active()) {
            return;
        }
        DownedClientState.View self = DownedClientState.selfView();
        if (self != null) {
            renderSelf(gfx, mc, self);
            return;
        }
        darkness = 0.0F;
        DownedClientState.View target = DownedClientState.nearestDownedTeammate(mc, 3.0);
        if (target == null) {
            return;
        }
        renderTarget(gfx, mc, target);
    }

    // ------------------------------------------------------------------ 自己倒地

    private static void renderSelf(GuiGraphics gfx, Minecraft mc, DownedClientState.View self) {
        Font font = mc.font;
        int w = gfx.guiWidth();
        int h = gfx.guiHeight();
        // 随时间流逝逐渐变暗的全屏遮罩（配合后处理黑白滤镜；面板仍清晰）
        float target = self.totalTicks() <= 0 ? 0.0F
                : Mth.clamp(1.0F - self.ticksLeft() / (float) self.totalTicks(), 0.0F, 1.0F);
        darkness = Mth.lerp(0.12F, darkness, target);
        int darkA = (int) (Mth.lerp(darkness, 0.10F, 0.62F) * 255.0F);
        gfx.fill(0, 0, w, h, (darkA << 24));
        // 屏幕边缘极淡的静态红晕
        int edge = 0x2AB00000;
        gfx.fill(0, 0, w, 3, edge);
        gfx.fill(0, h - 3, w, h, edge);
        gfx.fill(0, 0, 3, h, edge);
        gfx.fill(w - 3, 0, w, h, edge);

        int cx = w / 2;
        int barW = 240;
        int barX = cx - barW / 2;
        int barY = h - 26;

        // 挣扎倒计时：一条细横条（写实射击游戏风格，只在屏幕最底部）
        float ratio = self.totalTicks() <= 0 ? 0.0F : Mth.clamp(self.ticksLeft() / (float) self.totalTicks(), 0.0F, 1.0F);
        gfx.fill(barX - 1, barY - 1, barX + barW + 1, barY + 3, 0x66000000);
        gfx.fill(barX, barY, barX + barW, barY + 2, COLOR_BAR_BG);
        int fillW = Math.round(barW * ratio);
        if (fillW > 0) {
            gfx.fill(barX, barY, barX + fillW, barY + 2, ratio < 0.3F ? COLOR_RED : COLOR_BAR);
        }
        // 剩余秒数：贴条右端、小字
        float seconds = Math.max(0.0F, self.ticksLeft() / 20.0F);
        String time = String.format(Locale.ROOT, "%.1fs", seconds);
        gfx.drawString(font, time, barX + barW - font.width(time), barY - 12, COLOR_DIM, false);

        // 状态行：只在有内容时显示（救援中 / 被拖动 / 呼救中）
        int statusY = barY - 26;
        if (!self.reviverName().isEmpty()) {
            Component line = Component.translatable("hud.classfrontmod.downed.reviving.by", self.reviverName());
            gfx.drawCenteredString(font, line, cx, statusY, COLOR_GREEN);
            // 救援进度：紧贴倒计时条上方的一根细绿条
            int pY = barY - 4;
            gfx.fill(barX, pY, barX + barW, pY + 2, 0x44000000);
            int fw = Math.round(barW * Mth.clamp(self.reviveProgress(), 0.0F, 1.0F));
            if (fw > 0) {
                gfx.fill(barX, pY, barX + fw, pY + 2, COLOR_GREEN);
            }
        } else if (!self.draggerName().isEmpty()) {
            gfx.drawCenteredString(font,
                    Component.translatable("hud.classfrontmod.downed.dragged.by", self.draggerName()),
                    cx, statusY, COLOR_TEXT);
        } else if (self.helpCalling()) {
            gfx.drawCenteredString(font, Component.translatable("hud.classfrontmod.downed.calling"),
                    cx, statusY, COLOR_CALL);
        }

        // 最底部一条极小的按键提示（不占地方）
        gfx.drawCenteredString(font, Component.translatable("hud.classfrontmod.downed.tip.self"),
                cx, h - 12, COLOR_DIM);
    }

    // ------------------------------------------------------------------ 附近倒地队友

    private static void renderTarget(GuiGraphics gfx, Minecraft mc, DownedClientState.View target) {
        Font font = mc.font;
        int w = gfx.guiWidth();
        int h = gfx.guiHeight();
        int cx = w / 2;
        int baseY = h - 74;
        UUID id = target.id();
        String name = DownedClientState.nameOf(mc, id);
        gfx.drawCenteredString(font, Component.literal(name), cx, baseY, COLOR_NAME);

        boolean reviving = DownedClientInput.isReviving() && id.equals(DownedClientInput.reviveTarget());
        boolean dragging = DownedClientInput.isDragging() && id.equals(DownedClientInput.dragTarget());
        if (reviving) {
            int barW = 140;
            int barX = cx - barW / 2;
            int barY = baseY + 15;
            float progress = target.reviverName().isEmpty() ? 0.0F : Mth.clamp(target.reviveProgress(), 0.0F, 1.0F);
            gfx.fill(barX, barY, barX + barW, barY + 3, 0x70000000);
            gfx.fill(barX, barY, barX + Math.round(barW * progress), barY + 3, COLOR_GREEN);
            gfx.drawCenteredString(font, Component.translatable("hud.classfrontmod.downed.reviving"), cx, barY + 7, COLOR_TEXT);
        } else if (dragging) {
            gfx.drawCenteredString(font, Component.translatable("hud.classfrontmod.downed.dragging"), cx, baseY + 15, COLOR_TEXT);
            gfx.drawCenteredString(font, Component.translatable("hud.classfrontmod.downed.hint.release"), cx, baseY + 27, COLOR_DIM);
        } else {
            gfx.drawCenteredString(font, Component.translatable("hud.classfrontmod.downed.hint.revive"), cx, baseY + 15, COLOR_TEXT);
            gfx.drawCenteredString(font, Component.translatable("hud.classfrontmod.downed.hint.drag"), cx, baseY + 27, COLOR_DIM);
        }
    }
}
