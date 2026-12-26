package com.classfront.classfrontmod.client.menu;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import com.classfront.classfrontmod.ClassFrontMod;
import com.mojang.blaze3d.systems.RenderSystem;

/**
 * BlockFront-style menu button: translucent dark panel with bold white text,
 * brightened on hover; optional textured variant (green/yellow BF buttons).
 */
public class ClassFrontMenuButton extends Button {

    public enum Style {
        PANEL(null, null, 0, 0),
        GREEN("textures/gui/menu/button_green.png", "textures/gui/menu/button_green_hover.png", 100, 24),
        YELLOW("textures/gui/menu/button_yellow.png", "textures/gui/menu/button_yellow_hover.png", 95, 16);

        final ResourceLocation normal;
        final ResourceLocation hover;
        final int texWidth;
        final int texHeight;

        Style(String normalPath, String hoverPath, int texWidth, int texHeight) {
            this.normal = normalPath == null ? null : ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, normalPath);
            this.hover = hoverPath == null ? null : ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, hoverPath);
            this.texWidth = texWidth;
            this.texHeight = texHeight;
        }
    }

    private static final int PANEL_FILL = 0x90000000;
    private static final int PANEL_HOVER_OVERLAY = 0x50FFFFFF;
    private static final int TEXT_COLOR = 0xFFFFFF;
    private static final int TEXT_DISABLED = 0xA0A0A0;
    /** 危险操作（退出游戏）用的文字色：常态偏暗的红，悬停时提亮。 */
    public static final int TEXT_DANGER = 0xFFE04B4B;
    public static final int TEXT_DANGER_HOVER = 0xFFFF6B6B;

    private final Style style;
    /** 文字左对齐（竖排列表用）；否则居中。 */
    private final boolean alignLeft;
    private int textColor = TEXT_COLOR;
    private int hoverTextColor = TEXT_COLOR;

    public ClassFrontMenuButton(int x, int y, int width, int height, Component message, OnPress onPress, Style style) {
        this(x, y, width, height, message, onPress, style, false);
    }

    public ClassFrontMenuButton(int x, int y, int width, int height, Component message, OnPress onPress, Style style,
                                boolean alignLeft) {
        super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
        this.style = style;
        this.alignLeft = alignLeft;
    }

    /** Width fitting the button text (bold) with horizontal padding. */
    public static int widthFor(Font font, Component message) {
        return font.width(message) + 14;
    }

    /** 自定义文字色（常态 / 悬停），用于「退出游戏」这类需要警示色的按钮。 */
    public ClassFrontMenuButton setTextColors(int normal, int hover) {
        this.textColor = normal;
        this.hoverTextColor = hover;
        return this;
    }

    @Override
    public void renderWidget(GuiGraphics gfx, int mouseX, int mouseY, float partialTick) {
        int x = this.getX();
        int y = this.getY();
        int w = this.getWidth();
        int h = this.getHeight();

        if (style.normal != null) {
            ResourceLocation tex = this.isHovered() ? style.hover : style.normal;
            gfx.blit(tex, x, y, w, h, 0.0F, 0.0F, style.texWidth, style.texHeight, style.texWidth, style.texHeight);
        } else {
            gfx.fill(x, y, x + w, y + h, PANEL_FILL);
            if (this.isHovered() && this.active) {
                gfx.fill(x, y, x + w, y + h, PANEL_HOVER_OVERLAY);
            }
        }

        Component msg = this.getMessage();
        Minecraft mc = Minecraft.getInstance();
        int color = !this.active ? TEXT_DISABLED : (this.isHovered() ? this.hoverTextColor : this.textColor);
        int tx = alignLeft ? x + 8 : x + (w - mc.font.width(msg)) / 2;
        int ty = y + (h - 8) / 2;
        gfx.drawString(mc.font, msg, tx, ty, color, false);
    }
}
