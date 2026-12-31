package com.classfront.classfrontmod.client.hud;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.gun.client.GunClientEffects;
import com.classfront.classfrontmod.gun.client.GunClientState;
import com.classfront.classfrontmod.gun.item.GunItem;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.Util;
import net.minecraft.world.item.ItemStack;

/**
 * BlockFront 风格 HUD：动态准星（准星间隙随散布扩张）+ 弹药/换弹显示。
 *
 * <p>准星用 BF 的五张贴图（top/bottom/left/right/middle），命中反馈时切换成红色套。
 */
public final class GunHud {
    private static final int TEX_SIZE = 32;
    private static final int PART = 16;          // 准星每个部件的绘制尺寸
    private static final float MIN_GAP = 3.0F;
    private static final float MAX_GAP = 28.0F;

    // 弹药面板（右下角）
    private static final int MARGIN = 8;              // 距屏幕右下边缘
    private static final int PANEL_PAD = 5;           // 面板内边距
    private static final int BAR_GAP = 3;             // 文字与换弹进度条间距
    private static final int BAR_HEIGHT = 1;
    private static final int BG_COLOUR = 0xB4000000;  // 半透明黑（BF 同款）
    private static final int BORDER_COLOUR = 0x30FFFFFF;

    // 切枪时的“枪名 → 弹药”过渡
    private static final long NAME_HOLD_MS = 1400L;   // 枪名停留时长
    private static final long NAME_SCROLL_MS = 260L;  // 滚动切换时长
    private static final int SCROLL_GAP = 2;          // 两行之间的滚动间距
    private static final float CONTENT_W_RATIO = 0.11F;  // 面板宽 = 界面宽 × 该比例（随界面尺寸自动伸缩）
    private static final int MIN_CONTENT_W = 60;         // 下限（保证最短也装得下弹药数）
    private static final int MAX_CONTENT_W = 132;        // 上限（超长枪名截断，别把 HUD 撑爆）

    // 枪名过长时的左右滚动（跑马灯）：先停 HEAD，向左滚到末尾，停 TAIL，再滚回开头
    private static final long MARQUEE_HEAD_MS = 500L;      // 开头停留
    private static final long MARQUEE_TAIL_MS = 500L;      // 末尾停留
    private static final float MARQUEE_MS_PER_PX = 14.0F;  // 滚动速度（每像素耗时）
    private static final long MARQUEE_MIN_TRAVEL = 400L;   // 单程最短时间
    private static final long MARQUEE_MAX_TRAVEL = 1800L;  // 单程最长时间

    private static String lastGunId = "";
    private static long switchAt = Long.MIN_VALUE / 4;

    private GunHud() {
    }

    /**
     * 面板内容宽度：<b>只跟界面尺寸有关</b>，与拿哪把枪、数字几位数、是否在换弹都无关。
     * 用 GUI 缩放后的界面宽（{@code getGuiScaledWidth()}）计算，所以改窗口大小 / 改 GUI 缩放都会自动跟着变。
     */
    public static int contentWidth(int screenW) {
        return Mth.clamp(Math.round(screenW * CONTENT_W_RATIO), MIN_CONTENT_W, MAX_CONTENT_W);
    }

    /** 单程滚动时长：溢出越多越慢（总时长受限），保证长名也能读全。 */
    private static long marqueeTravel(int overflow) {
        return Mth.clamp(Math.round(overflow * MARQUEE_MS_PER_PX), MARQUEE_MIN_TRAVEL, MARQUEE_MAX_TRAVEL);
    }

    /**
     * 枪名停留时长：装得下就是 {@link #NAME_HOLD_MS}；装不下则延长到至少跑完一遍
     * 「开头 → 末尾」（不然刚滚一半就切走了）。
     */
    private static long nameHoldMs(int nameW, int contentW) {
        int overflow = nameW - contentW;
        if (overflow <= 0) {
            return NAME_HOLD_MS;
        }
        return Math.max(NAME_HOLD_MS, MARQUEE_HEAD_MS + marqueeTravel(overflow));
    }

    /**
     * 跑马灯水平偏移：{@code 0} = 名字右端贴面板右缘（看到末尾），
     * {@code overflow} = 名字左端贴面板左缘（看到开头）。left↔right 来回往复。
     */
    private static float marqueeOffset(int overflow, long elapsed) {
        if (overflow <= 0) {
            return 0F;
        }
        long travel = marqueeTravel(overflow);
        long cycle = MARQUEE_HEAD_MS + travel + MARQUEE_TAIL_MS + travel;
        long t = elapsed % cycle;
        if (t < 0) {
            t += cycle;
        }
        if (t < MARQUEE_HEAD_MS) {
            return overflow;                                   // 停：显示开头
        }
        if (t < MARQUEE_HEAD_MS + travel) {
            return overflow * (1F - ease((t - MARQUEE_HEAD_MS) / (float) travel));  // 向左滚到末尾
        }
        if (t < MARQUEE_HEAD_MS + travel + MARQUEE_TAIL_MS) {
            return 0F;                                         // 停：显示末尾
        }
        return overflow * ease((t - MARQUEE_HEAD_MS - travel - MARQUEE_TAIL_MS) / (float) travel); // 滚回开头
    }

    /** 平滑起停，避免匀速滚动的机械感。 */
    private static float ease(float t) {
        float f = Mth.clamp(t, 0F, 1F);
        return f * f * (3F - 2F * f);
    }

    private static ResourceLocation part(String set, String name) {
        return ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID,
                "textures/crosshairs/" + set + "/" + name + ".png");
    }

    /** 替换原版 CROSSHAIR 层：持枪时画 BF 准星，否则回退成原版风格十字。 */
    public static void renderCrosshair(GuiGraphics gfx, DeltaTracker delta) {
        if (com.classfront.classfrontmod.client.match.DeathCamController.hideHud()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) {
            return;
        }
        int cx = mc.getWindow().getGuiScaledWidth() / 2;
        int cy = mc.getWindow().getGuiScaledHeight() / 2;

        ItemStack stack = mc.player.getMainHandItem();
        if (!(stack.getItem() instanceof GunItem gun)) {
            renderVanillaCrosshair(gfx, cx, cy);
            return;
        }
        if (mc.options.getCameraType().isFirstPerson() == false) {
            return; // 第三人称不画准星
        }

        // 机瞄（按住右键）时准星让位给机械瞄具：随举枪进度淡出，完全举枪后彻底不画。
        float aim = GunClientState.aimProgress(delta.getGameTimeDeltaPartialTick(false));
        if (aim >= 0.995F) {
            return;
        }

        float spread = gun.poseSpreadScale(mc.player, GunClientState.isAiming());
        float gap = Mth.clamp(3.0F + spread * 1.4F, MIN_GAP, MAX_GAP);
        String set = GunClientEffects.isHitmarkerActive() ? "red" : "default";

        float alpha = 1.0F - aim;
        if (alpha < 1.0F) {
            gfx.setColor(1.0F, 1.0F, 1.0F, alpha);
        }
        drawPart(gfx, part(set, "middle"), cx - PART / 2, cy - PART / 2);
        drawPart(gfx, part(set, "top"), cx - PART / 2, Math.round(cy - PART / 2 - gap));
        drawPart(gfx, part(set, "bottom"), cx - PART / 2, Math.round(cy - PART / 2 + gap));
        drawPart(gfx, part(set, "left"), Math.round(cx - PART / 2 - gap), cy - PART / 2);
        drawPart(gfx, part(set, "right"), Math.round(cx - PART / 2 + gap), cy - PART / 2);
        if (alpha < 1.0F) {
            gfx.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }

    /**
     * 弹药 / 换弹状态：**屏幕右下角**，半透明黑色面板（BlockFront 风格）。
     *
     * <p>显示语义（BlockFront 两段式）：<b>弹匣内剩余 / 备弹池剩余</b>。
     * 换弹时从备弹池取弹压满弹匣，换弹完成后弹匣数回到容量、备弹相应减少。
     * 数值以服务端同步为准（ClientboundAmmoPacket），避免客户端本地预测漂移。
     */
    public static void renderAmmo(GuiGraphics gfx, DeltaTracker delta) {
        if (com.classfront.classfrontmod.client.match.DeathCamController.hideHud()) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.options.hideGui) {
            return;
        }
        ItemStack stack = player.getMainHandItem();
        if (!(stack.getItem() instanceof GunItem gun)) {
            lastGunId = "";
            return;
        }
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();
        int mag = gun.getMagSize();
        int ammo = Mth.clamp(gun.getAmmo(stack), 0, mag);
        long fin = gun.getReloadFinish(stack);
        boolean reloading = fin > 0;

        // ---- 切枪：先显示枪名，停留后滚动切换成弹药数 ----
        long nowMs = Util.getMillis();
        if (!gun.getGunId().equals(lastGunId)) {
            lastGunId = gun.getGunId();
            switchAt = nowMs;
        }

        // ---- 内容尺寸：按「最大可能内容」算，保证面板宽度始终不变 ----
        Component reloadText = Component.translatable("hud.classfrontmod.reloading");
        Component nameText = stack.getHoverName();
        int nameW = mc.font.width(nameText);
        int contentW = contentWidth(sw);   // 随界面尺寸伸缩：换枪时面板长度不变
        // 名字装不下 → 停留时间延长到够跑完一遍跑马灯
        long hold = nameHoldMs(nameW, contentW);
        float scroll = reloading ? 1.0F
                : Mth.clamp((nowMs - switchAt - hold) / (float) NAME_SCROLL_MS, 0.0F, 1.0F);

        String cur = String.valueOf(ammo);
        String rest = " / " + Math.max(0, gun.getReserve(stack));
        int wCur = mc.font.width(cur);
        int lineH = mc.font.lineHeight;
        // 面板高度只跟一行文字有关，与是否换弹无关（换弹条吸附在顶边，不占内容高度）
        int contentH = lineH;

        // ---- 右下角面板 ----
        int panelW = contentW + PANEL_PAD * 2;
        int panelH = contentH + PANEL_PAD * 2;
        int px = sw - MARGIN - panelW;
        int py = sh - MARGIN - panelH;
        gfx.fill(px, py, px + panelW, py + panelH, BG_COLOUR);
        // 1px 描边，让面板在亮背景上也看得清
        gfx.fill(px, py, px + panelW, py + 1, BORDER_COLOUR);
        gfx.fill(px, py + panelH - 1, px + panelW, py + panelH, BORDER_COLOUR);
        gfx.fill(px, py, px + 1, py + panelH, BORDER_COLOUR);
        gfx.fill(px + panelW - 1, py, px + panelW, py + panelH, BORDER_COLOUR);

        int tx = px + PANEL_PAD;
        int ty = py + PANEL_PAD;

        if (reloading) {
            gfx.drawString(mc.font, reloadText, tx + contentW - mc.font.width(reloadText), ty, 0xFFAAAAAA, false);
            long now = mc.level == null ? 0 : mc.level.getGameTime();
            float total = Math.max(1.0F, gun.getReloadTotal(stack));
            float left = Mth.clamp(fin - now, 0.0F, total);
            float prog = (total - left) / total;
            // 照搬耐力条：1px 白线，吸附在弹药面板顶边
            int barY = py + 1;
            gfx.fill(tx, barY, tx + contentW, barY + BAR_HEIGHT, 0x40202020);
            int fillW = Math.round(contentW * prog);
            if (fillW > 0) {
                gfx.fill(tx, barY, tx + fillW, barY + BAR_HEIGHT, 0xFFFFFFFF);
            }
            return;
        }

        // BlockFront 两段式：弹匣内（高亮） / 备弹池（灰）
        int reserve = Math.max(0, gun.getReserve(stack));
        int colour = ammo == 0 ? 0xFFFF5555 : (ammo * 4 <= mag ? 0xFFFFAA55 : 0xFFFFFFFF);
        int reserveColour = reserve == 0 ? 0xFFCC5555 : 0xFF999999;

        // 内容右对齐（面板宽度是全局固定的，靠右排才不会显得空一大块）
        int ammoX = tx + contentW - (wCur + mc.font.width(rest));
        int nameX = tx + contentW - nameW;

        if (scroll >= 1.0F) {
            gfx.drawString(mc.font, cur, ammoX, ty, colour, false);
            gfx.drawString(mc.font, rest, ammoX + wCur, ty, reserveColour, false);
            return;
        }

        // 滚动过渡：枪名向上滚出，弹药数从下方滚入（裁剪到内容行，避免溢出面板）
        int step = lineH + SCROLL_GAP;
        float off = scroll * step;
        int nameY = ty - Math.round(off);
        int ammoY = nameY + step;
        // 名字装不下时左右滚动（跑马灯），水平方向靠 scissor 裁掉溢出部分
        int nameScrollX = Math.round(marqueeOffset(nameW - contentW, nowMs - switchAt));
        gfx.enableScissor(tx, ty - 1, tx + contentW, ty + lineH + 1);
        gfx.drawString(mc.font, nameText, nameX + nameScrollX, nameY, 0xFFE0E0E0, false);
        gfx.drawString(mc.font, cur, ammoX, ammoY, colour, false);
        gfx.drawString(mc.font, rest, ammoX + wCur, ammoY, reserveColour, false);
        gfx.disableScissor();
    }

    private static void drawPart(GuiGraphics gfx, ResourceLocation tex, int x, int y) {
        gfx.blit(tex, x, y, PART, PART, 0.0F, 0.0F, TEX_SIZE, TEX_SIZE, TEX_SIZE, TEX_SIZE);
    }

    /** 原版准星近似（两条白色短线），未持枪时使用。 */
    private static void renderVanillaCrosshair(GuiGraphics gfx, int cx, int cy) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.getCameraType().isFirstPerson() == false) {
            return;
        }
        gfx.fill(cx - 4, cy, cx - 1, cy + 1, 0x80FFFFFF);
        gfx.fill(cx + 1, cy, cx + 4, cy + 1, 0x80FFFFFF);
        gfx.fill(cx, cy - 4, cx + 1, cy - 1, 0x80FFFFFF);
        gfx.fill(cx, cy + 1, cx + 1, cy + 4, 0x80FFFFFF);
    }
}
