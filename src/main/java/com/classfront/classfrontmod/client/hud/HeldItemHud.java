package com.classfront.classfrontmod.client.hud;

import com.classfront.classfrontmod.client.match.DominationClientState;
import com.classfront.classfrontmod.gun.item.GunItem;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * 右下角「当前手持物名称」面板：对局中<b>始终显示</b>（不受 {@link LoadoutHud} 的 3 秒自动隐藏影响）。
 *
 * <p>语义：枪走 {@link GunHud} 的弹药面板（那里会先显示枪名再切到弹药数），
 * 所以本层只在<b>非枪</b>时显示物品名（近战、手雷、方块等），取代被我们压下原版的
 * {@code SELECTED_ITEM_NAME} 层。空手则不画（没有可显示的物名）。</p>
 */
public final class HeldItemHud {

    private static final int MARGIN = 8;
    private static final int PANEL_PAD = 5;
    private static final int BG_COLOUR = 0xB4000000;
    private static final int BORDER_COLOUR = 0x30FFFFFF;
    private static final int NAME_COLOUR = 0xFFE0E0E0;

    private HeldItemHud() {
    }

    public static void render(GuiGraphics gfx, DeltaTracker delta) {
        if (com.classfront.classfrontmod.client.match.DeathCamController.hideHud()) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.options.hideGui) {
            return;
        }
        if (!DominationClientState.active()) {
            return;
        }
        ItemStack stack = player.getMainHandItem();
        if (stack.isEmpty() || stack.getItem() instanceof GunItem) {
            return;   // 空手不画；枪交给 GunHud 弹药面板
        }
        int sw = gfx.guiWidth();
        int sh = gfx.guiHeight();
        Component name = stack.getHoverName();
        int w = mc.font.width(name);
        int lineH = mc.font.lineHeight;
        // 与 GunHud 弹药面板共用同一套“只跟屏幕宽有关”的固定宽度，框长不再随物品名变化
        int contentW = GunHud.contentWidth(sw);
        int panelW = contentW + PANEL_PAD * 2;
        int panelH = lineH + PANEL_PAD * 2;
        int px = sw - MARGIN - panelW;
        int py = sh - MARGIN - panelH;
        gfx.fill(px, py, px + panelW, py + panelH, BG_COLOUR);
        gfx.fill(px, py, px + panelW, py + 1, BORDER_COLOUR);
        gfx.fill(px, py + panelH - 1, px + panelW, py + panelH, BORDER_COLOUR);
        gfx.fill(px, py, px + 1, py + panelH, BORDER_COLOUR);
        gfx.fill(px + panelW - 1, py, px + panelW, py + panelH, BORDER_COLOUR);
        // 右对齐（与弹药面板一致）；名字超长则裁剪，不撑框
        int tx = px + PANEL_PAD;
        int ty = py + PANEL_PAD;
        gfx.enableScissor(tx, ty - 1, tx + contentW, ty + lineH + 1);
        gfx.drawString(mc.font, name, tx + contentW - w, ty, NAME_COLOUR, false);
        gfx.disableScissor();
    }
}
