package com.classfront.classfrontmod.client.match;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.match.ServerboundCalloutPacket;
import com.classfront.classfrontmod.match.voices.CalloutType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;
import org.lwjgl.glfw.GLFW;

/**
 * 喊话径向轮（BlockFront 的 {@code CalloutScreen}）：10 个喊话沿圆环排布，鼠标指向谁点谁，
 * 中间是取消区。选中即发 {@link ServerboundCalloutPacket} 并关闭；正中是「前进」—— 触发战吼。
 *
 * <p>用 {@link Screen} 实现（与 BF 一致）：打开时游戏继续跑（不是暂停菜单），只是短暂接管鼠标。</p>
 */
public class CalloutWheelScreen extends Screen {

    /** 圆环半径（像素）。 */
    private static final int RING_RADIUS = 90;
    /** 每个喊话圆盘的半径（像素）。 */
    private static final int DISC_RADIUS = 26;
    /** 中心取消区半径（像素）。 */
    private static final int CENTER_RADIUS = 34;

    public CalloutWheelScreen() {
        super(Component.translatable("classfrontmod.screen.callout"));
    }

    @Override
    public void render(@NotNull GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int cx = this.width / 2;
        int cy = this.height / 2;

        // 半透明蒙版
        g.fill(0, 0, this.width, this.height, 0x66000000);
        // 中心取消区
        fillDisc(g, cx, cy, CENTER_RADIUS, 0x55444444);
        g.drawCenteredString(this.font, Component.translatable("classfrontmod.callout.cancel").getString(),
                cx, cy - this.font.lineHeight / 2, 0xCCCCCC);

        CalloutType[] types = CalloutType.values();
        int n = types.length;
        double mouseAngle = Math.atan2(mouseY - cy, mouseX - cx);
        double mouseDist = Math.hypot(mouseX - cx, mouseY - cy);

        for (int i = 0; i < n; i++) {
            CalloutType t = types[i];
            // 从正上方（-90°）顺时针均匀排布
            double ang = Math.toRadians(-90 + i * (360.0 / n));
            int dx = cx + (int) Math.round(Math.cos(ang) * RING_RADIUS);
            int dy = cy + (int) Math.round(Math.sin(ang) * RING_RADIUS);

            boolean hovered = Math.hypot(mouseX - dx, mouseY - dy) <= DISC_RADIUS * 1.3;
            int base = t.triggersWarcry() ? 0xCCAA3333 : 0xCC335577;
            int color = hovered ? 0xEEDDDD22 : base;
            fillDisc(g, dx, dy, DISC_RADIUS, color);
            // 标签
            g.drawCenteredString(this.font, t.shortName(), dx, dy - this.font.lineHeight / 2,
                    t.triggersWarcry() ? 0xFFEEEE44 : 0xFFFFFFFF);
        }

        // 标题
        g.drawCenteredString(this.font, this.title.getString(), cx, cy - RING_RADIUS - 30, 0xFFFFFF);

        // 鼠标悬停的圆盘高亮提示：显示完整翻译
        CalloutType hovered = discAt(mouseX, mouseY, cx, cy);
        if (hovered != null) {
            g.drawCenteredString(this.font, Component.translatable(hovered.translationKey()).getString(),
                    cx, cy + RING_RADIUS + 16, 0xFFFFFF);
        }
    }

    /** 命中哪个喊话圆盘（中心区返回 null = 取消）。 */
    private CalloutType discAt(int mouseX, int mouseY, int cx, int cy) {
        double dist = Math.hypot(mouseX - cx, mouseY - cy);
        if (dist < CENTER_RADIUS) {
            return null;
        }
        if (dist > RING_RADIUS + DISC_RADIUS) {
            return null;
        }
        CalloutType[] types = CalloutType.values();
        int n = types.length;
        CalloutType best = null;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            double ang = Math.toRadians(-90 + i * (360.0 / n));
            int dx = cx + (int) Math.round(Math.cos(ang) * RING_RADIUS);
            int dy = cy + (int) Math.round(Math.sin(ang) * RING_RADIUS);
            double d = Math.hypot(mouseX - dx, mouseY - dy);
            if (d < bestD) {
                bestD = d;
                best = types[i];
            }
        }
        return bestD <= DISC_RADIUS * 1.3 ? best : null;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int cx = this.width / 2;
        int cy = this.height / 2;
        CalloutType t = discAt((int) mouseX, (int) mouseY, cx, cy);
        if (t != null) {
            PacketDistributor.sendToServer(new ServerboundCalloutPacket(t.id()));
        }
        this.onClose();
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            this.onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    /** 用逐行 fill 画实心圆（GuiGraphics 没有画圆 API）。 */
    private static void fillDisc(GuiGraphics g, int cx, int cy, int r, int color) {
        for (int dy = -r; dy <= r; dy++) {
            int w = (int) Math.round(Math.sqrt(r * r - dy * dy));
            g.fill(cx - w, cy + dy, cx + w, cy + dy + 1, color);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
