package com.classfront.classfrontmod.client.notification;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

import java.util.List;

/**
 * 通知面板的绘制逻辑，逐层还原 BlockFront 的画法并做了一轮观感优化。
 *
 * <p>绘制顺序：背景整幅 → 四条边框（不重叠，避免半透明时叠色）→ 入场类型色蒙版 → 点击白闪 →
 * 底部剩余时间条 → 左侧徽标（边框 + 内底 + 图标/转圈）→ 标题（类型色）→ 正文 → 按钮。<br>
 * 进出场时整个面板连带文字一起淡入淡出（{@link Notification#panelAlpha(float)} 乘进每一层的 alpha）。</p>
 */
public final class NotificationRenderer {
    /** 面板底色（BlockFront COLOR_NOTIFICATION_BACKGROUND）。 */
    public static final int BACKGROUND = 0xFF212121;
    /** 悬停时略微提亮的背景 —— 提示"这一整块可以点"。 */
    public static final int BACKGROUND_HOVER = 0xFF2A2A2A;
    /** 边框色（COLOR_NOTIFICATION_BORDER）。 */
    public static final int BORDER = 0xFF3A3A3A;
    /** 悬停时的边框色（COLOR_NOTIFICATION_BORDER_HOVER）。 */
    public static final int BORDER_HOVER = 0xFF8A8A8A;
    /** 正文文字色（COLOR_NOTIFICATION_MESSAGE）。 */
    public static final int MESSAGE = 0xFFC4C4C4;
    /** 徽标内底（COLOR_NOTIFICATION_BADGE）。 */
    public static final int BADGE = 0xFF2E2E2E;
    /** 徽标外框（COLOR_NOTIFICATION_BADGE_BORDER）。 */
    public static final int BADGE_BORDER = 0xFF4A4A4A;

    private static final int TIMER_HEIGHT = 2;

    private NotificationRenderer() {
    }

    public static void render(Minecraft client, GuiGraphics gfx, Font font, Notification notice, float partialTick, boolean hovered) {
        PoseStack pose = gfx.pose();
        pose.pushPose();
        // top() 是整数像素、每 tick 才更新一次；这里补上 tick 内插值的亚像素偏移，
        // 否则多条通知互相挤压时整块面板会以 20Hz 整数像素跳动（明显卡顿）。
        float subY = notice.top(partialTick) - notice.top();
        pose.translate(notice.slideOffset(partialTick), subY, 0.0F);

        int width = Notification.WIDTH;
        int height = notice.height();
        int top = notice.top();
        int left = notice.left();

        float alpha = notice.panelAlpha(partialTick);
        if (alpha <= 0.002F) {
            pose.popPose();
            return;
        }
        int right = left + width;
        int bottom = top + height;

        // 背景一整幅 + 四条边分别画，互不重叠：淡入淡出时不会叠加出更深的边
        gfx.fill(left, top, right, bottom, withAlpha(hovered ? BACKGROUND_HOVER : BACKGROUND, alpha));
        int border = hovered ? BORDER_HOVER : BORDER;
        gfx.fill(left, top, right, top + 1, withAlpha(border, alpha));
        gfx.fill(left, bottom - 1, right, bottom, withAlpha(border, alpha));
        gfx.fill(left, top + 1, left + 1, bottom - 1, withAlpha(border, alpha));
        gfx.fill(right - 1, top + 1, right, bottom - 1, withAlpha(border, alpha));

        float flash = notice.entryFlash(partialTick);
        if (flash > 0.0F) {
            gfx.fill(left, top, right, bottom, withAlpha(notice.tintColor(), 0.35F * flash * alpha));
        }

        float click = notice.clickFlash(partialTick);
        if (click > 0.0F) {
            gfx.fill(left, top, right, bottom, withAlpha(0xFFFFFF, 0.10F * click * alpha));
        }

        float remaining = notice.remainingRatio(partialTick);
        if (remaining > 0.0F) {
            int barWidth = Math.round((width - 2) * remaining);
            gfx.fill(left + 1, bottom - 1 - TIMER_HEIGHT, left + 1 + barWidth, bottom - 1, withAlpha(notice.tintColor(), alpha));
        }

        int cursor = top + Notification.PADDING;
        if (notice.hasBadge()) {
            renderBadge(client, gfx, left + Notification.PADDING, cursor, notice, alpha);
        }
        int textX = notice.textX();
        for (FormattedCharSequence line : notice.titleLines()) {
            gfx.drawString(font, line, textX, cursor, withAlpha(notice.type().titleColor(), alpha));
            cursor += font.lineHeight + Notification.GROUP_GAP;
        }
        for (FormattedCharSequence line : notice.messageLines()) {
            gfx.drawString(font, line, textX, cursor, withAlpha(MESSAGE, alpha));
            cursor += font.lineHeight + Notification.GROUP_GAP;
        }

        renderActions(gfx, font, notice, alpha);
        pose.popPose();
    }

    private static void renderBadge(Minecraft client, GuiGraphics gfx, int x, int y, Notification notice, float alpha) {
        int size = Notification.ICON_SIZE;
        gfx.fill(x, y, x + size, y + size, withAlpha(BADGE_BORDER, alpha));
        gfx.fill(x + 1, y + 1, x + size - 1, y + size - 1, withAlpha(BADGE, alpha));
        gfx.setColor(1.0F, 1.0F, 1.0F, alpha);
        if (notice.isSpinner()) {
            int frame = (client.gui.getGuiTicks() / NotificationType.SPINNER_TICKS_PER_FRAME) % NotificationType.SPINNER_FRAMES;
            int offset = frame * NotificationType.SPINNER_SIZE;
            gfx.blit(NotificationType.SPINNER, x, y, size, size,
                0.0F, offset, NotificationType.SPINNER_SIZE, NotificationType.SPINNER_SIZE,
                NotificationType.SPINNER_SIZE, NotificationType.SPINNER_TEXTURE_HEIGHT);
            gfx.setColor(1.0F, 1.0F, 1.0F, 1.0F);
            return;
        }
        ResourceLocation icon = notice.icon();
        if (icon == null) {
            gfx.setColor(1.0F, 1.0F, 1.0F, 1.0F);
            return;
        }
        if (notice.iconTinted()) {
            int color = notice.tintColor();
            gfx.setColor(rgb(color, 16), rgb(color, 8), rgb(color, 0), alpha);
        }
        gfx.blit(icon, x, y, size, size, 0.0F, 0.0F, size, size, size, size);
        gfx.setColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private static void renderActions(GuiGraphics gfx, Font font, Notification notice, float alpha) {
        List<Notification.Rect> rects = notice.actionRects();
        if (rects.isEmpty()) {
            return;
        }
        List<NotificationAction> actions = notice.actions();
        int color = notice.type().titleColor();
        for (int i = 0; i < rects.size(); i++) {
            Notification.Rect rect = rects.get(i);
            NotificationAction action = actions.get(i);
            gfx.fill(rect.x(), rect.y(), rect.x() + rect.width(), rect.y() + rect.height(), withAlpha(color, 0.18F * alpha));
            gfx.fill(rect.x(), rect.y(), rect.x() + rect.width(), rect.y() + 1, withAlpha(color, alpha));
            gfx.fill(rect.x(), rect.y() + rect.height() - 1, rect.x() + rect.width(), rect.y() + rect.height(), withAlpha(color, alpha));
            int labelX = rect.x() + (rect.width() - font.width(action.label())) / 2;
            int labelY = rect.y() + (rect.height() - font.lineHeight) / 2;
            gfx.drawString(font, action.label(), labelX, labelY, withAlpha(color, alpha));
        }
    }

    private static float rgb(int argb, int shift) {
        return ((argb >> shift) & 0xFF) / 255.0F;
    }

    /** 把 alpha（0..1）写回 ARGB 高位，用于半透明填充。 */
    public static int withAlpha(int argb, float alpha) {
        int value = Math.round(Mth.clamp(alpha, 0.0F, 1.0F) * 255.0F);
        return (value << 24) | (argb & 0x00FFFFFF);
    }
}
