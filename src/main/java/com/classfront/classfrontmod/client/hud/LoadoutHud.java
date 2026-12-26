package com.classfront.classfrontmod.client.hud;

import com.classfront.classfrontmod.item.ThrowableMarker;
import com.classfront.classfrontmod.item.client.GrenadeCooking;
import com.classfront.classfrontmod.client.match.DominationClientState;
import com.classfront.classfrontmod.match.loadout.Loadout;
import net.minecraft.Util;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * 战斗物品栏 HUD，对应 BlockFront 的 {@code HUDOverlay_cv}（第 415–515 行）。
 *
 * <p><b>不新建 UI 物品栏</b>：读的还是原版 {@link Inventory}，只是把固定槽位画出来 ——
 * 武器区（热键栏 0/1/2，纵向）+ 投掷物区（热键栏 3..6，横向 4 格，按键号 4~7）。</p>
 *
 * <p>原版快捷栏照常显示（它本身就是这 9 格），本层只是补上「哪格是什么」的信息。</p>
 */
public final class LoadoutHud {

    /** 右下角留给弹药面板的高度（{@link GunHud#renderAmmo} 占用），本层排在它上面。 */
    private static final int AMMO_PANEL_RESERVED = 38;
    private static final int MARGIN = 8;

    /** 武器格：间距 31px（纵向）。 */
    private static final int WEAPON_PITCH = 31;
    private static final int WEAPON_SLOT = 30;
    /**
     * 武器模型缩放：BF 是 3.5 / 2.5 / 3.1（主武器最大、副武器最小）。
     *
     * <p>本模组把它整体除以 2 —— MC 的 {@code renderItem} 基准是 16px，直接 ×3.5 会画成 56px，
     * 在 31px 的格子里彻底溢出。<b>三者的比例（1.4 : 1 : 1.24）与 BF 保持一致</b>。</p>
     */
    private static final float[] WEAPON_SCALE = {1.75F, 1.25F, 1.55F};

    /** 投掷物格：24×24，横向间距 25px。 */
    private static final int THROW_SLOT = 24;
    private static final int THROW_PITCH = 25;
    private static final float THROW_SCALE = 1.25F;
    /** 按键号标签：投掷物占热键栏 3..6 → 按键 4/5/6/7。 */
    private static final String[] THROW_LABELS = {"4", "5", "6", "7"};

    private static final int SLOT_BG = 0x66000000;
    private static final int SLOT_BORDER = 0x40FFFFFF;
    private static final int HIGHLIGHT = 0xFFFFFFFF;
    private static final int LABEL_COLOUR = 0xCCFFFFFF;
    private static final int COUNT_COLOUR = 0xFFFFFFFF;

    /** 切换物品后物品栏（格子）保持可见的时长（毫秒）。 */
    private static final long VISIBLE_MS = 3000L;
    private static long lastSwitchAt = Long.MIN_VALUE / 4;
    private static int prevSelected = -1;
    private static boolean prevActive = false;

    /** 烹饪进度条。 */
    private static final int BAR_WIDTH = 64;
    private static final int BAR_HEIGHT = 3;
    private static final int BAR_BG = 0x80333333;
    private static final int BAR_FILL = 0xFFDDDDDD;

    private LoadoutHud() {
    }

    public static void render(GuiGraphics gfx, DeltaTracker delta) {
        if (com.classfront.classfrontmod.client.match.DeathCamController.hideHud()) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.options.hideGui) {
            return;
        }
        // 只在对局里画：平时生存模式背包是空的，7 个空格子纯属噪音
        if (!DominationClientState.active()) {
            prevActive = false;
            prevSelected = -1;
            return;
        }
        Inventory inv = player.getInventory();
        int sw = gfx.guiWidth();
        int sh = gfx.guiHeight();

        // 切换物品（或刚进入对局）→ 重新展示物品栏 3 秒；之后自动隐藏以减少干扰
        if (!prevActive || inv.selected != prevSelected) {
            lastSwitchAt = Util.getMillis();
        }
        prevActive = true;
        prevSelected = inv.selected;
        boolean slotsVisible = (Util.getMillis() - lastSwitchAt) <= VISIBLE_MS;

        if (slotsVisible) {
            int bottom = sh - AMMO_PANEL_RESERVED;
            int throwY = bottom - THROW_SLOT;
            int throwW = THROW_PITCH * Loadout.MAX_THROWABLES - (THROW_PITCH - THROW_SLOT);
            int throwX = sw - MARGIN - throwW;
            int weaponX = sw - MARGIN - WEAPON_SLOT;
            int weaponBottomY = throwY - 6 - WEAPON_SLOT;
            int weaponTopY = weaponBottomY - (Loadout.THROWABLE_FIRST_SLOT - 1) * WEAPON_PITCH;

            // ---- 武器区（热键栏 0/1/2）----
            for (int i = 0; i < 3; i++) {
                int y = weaponTopY + i * WEAPON_PITCH;
                boolean selected = inv.selected == i;
                drawSlot(gfx, weaponX, y, WEAPON_SLOT, selected);
                ItemStack stack = inv.getItem(i);
                if (!stack.isEmpty()) {
                    renderScaled(gfx, stack, WEAPON_SCALE[i], weaponX + WEAPON_SLOT / 2.0F, y + WEAPON_SLOT / 2.0F);
                }
            }
            // ---- 投掷物区（热键栏 3..6）----
            for (int i = 0; i < Loadout.MAX_THROWABLES; i++) {
                int slot = Loadout.THROWABLE_FIRST_SLOT + i;
                int x = throwX + i * THROW_PITCH;
                boolean selected = inv.selected == slot;
                drawSlot(gfx, x, throwY, THROW_SLOT, selected);
                ItemStack stack = inv.getItem(slot);
                float scale = (!stack.isEmpty() && stack.getItem() instanceof ThrowableMarker)
                        ? THROW_SCALE : 1.0F;
                if (!stack.isEmpty()) {
                    renderScaled(gfx, stack, scale, x + THROW_SLOT / 2.0F, throwY + THROW_SLOT / 2.0F);
                }
                gfx.drawString(mc.font, THROW_LABELS[i], x + 2, throwY + 2, LABEL_COLOUR, false);
                if (stack.getCount() > 1) {
                    String count = String.valueOf(stack.getCount());
                    gfx.drawString(mc.font, count,
                            x + THROW_SLOT - 2 - mc.font.width(count),
                            throwY + THROW_SLOT - 9, COUNT_COLOUR, false);
                }
            }
        }
        // 捏雷进度条与物品栏格子独立：烹饪期间始终显示（不受 3 秒自动隐藏影响）
        renderCookingBar(gfx, sw, sh);
    }

    /** 捏雷进度条：屏幕底部居中（快捷栏上方）。 */
    private static void renderCookingBar(GuiGraphics gfx, int sw, int sh) {
        if (!GrenadeCooking.isCooking()) {
            return;
        }
        int x = (sw - BAR_WIDTH) / 2;
        int y = sh - AMMO_PANEL_RESERVED - BAR_HEIGHT - 4;
        gfx.fill(x, y, x + BAR_WIDTH, y + BAR_HEIGHT, BAR_BG);
        float progress = GrenadeCooking.progress();
        int filled = Math.round(BAR_WIDTH * progress);
        if (filled > 0) {
            int colour = progress >= 1.0F ? 0xFFFF5555 : BAR_FILL;
            gfx.fill(x, y, x + filled, y + BAR_HEIGHT, colour);
        }
    }

    private static void drawSlot(GuiGraphics gfx, int x, int y, int size, boolean selected) {
        gfx.fill(x, y, x + size, y + size, SLOT_BG);
        if (selected) {
            gfx.fill(x, y, x + size, y + 1, HIGHLIGHT);
            gfx.fill(x, y + size - 1, x + size, y + size, HIGHLIGHT);
            gfx.fill(x, y, x + 1, y + size, HIGHLIGHT);
            gfx.fill(x + size - 1, y, x + size, y + size, HIGHLIGHT);
        } else {
            gfx.fill(x, y, x + size, y + 1, SLOT_BORDER);
            gfx.fill(x, y + size - 1, x + size, y + size, SLOT_BORDER);
            gfx.fill(x, y, x + 1, y + size, SLOT_BORDER);
            gfx.fill(x + size - 1, y, x + size, y + size, SLOT_BORDER);
        }
    }

    /** 以格子中心为锚点缩放绘制物品图标。 */
    private static void renderScaled(GuiGraphics gfx, ItemStack stack, float scale, float cx, float cy) {
        gfx.pose().pushPose();
        gfx.pose().translate(cx, cy, 100.0F);
        gfx.pose().scale(scale, scale, 1.0F);
        gfx.pose().translate(-8.0F, -8.0F, 0.0F);
        gfx.renderItem(stack, 0, 0);
        gfx.pose().popPose();
    }
}
