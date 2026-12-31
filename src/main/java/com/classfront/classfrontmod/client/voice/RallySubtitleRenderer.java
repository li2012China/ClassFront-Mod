package com.classfront.classfrontmod.client.voice;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.ArrayList;
import java.util.List;

/**
 * 屏幕中下方的战前动员字幕（带半透明底条 + 淡入淡出 + 自动换行）。
 */
@OnlyIn(Dist.CLIENT)
public final class RallySubtitleRenderer {

    private static final int LINE_HEIGHT = 11;
    private static final int PAD_X = 8;
    private static final int PAD_Y = 5;

    private RallySubtitleRenderer() {
    }

    public static void render(GuiGraphics gfx, Minecraft mc) {
        if (!RallyClientState.active()) {
            return;
        }
        var text = RallyClientState.text();
        if (text == null) {
            return;
        }
        int alpha = (int) (RallyClientState.alpha() * 255.0F);
        if (alpha <= 3) {
            return;
        }
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();
        Font font = mc.font;
        int maxW = Math.max(120, Math.min(sw - 40, 440));
        List<String> lines = wrap(font, text.getString(), maxW);
        if (lines.isEmpty()) {
            return;
        }
        int textW = 0;
        for (String line : lines) {
            textW = Math.max(textW, font.width(line));
        }
        int boxW = textW + PAD_X * 2;
        int boxH = lines.size() * LINE_HEIGHT + PAD_Y * 2;
        int x0 = (sw - boxW) / 2;
        // 中下方（避开底部热键栏）
        int y1 = (int) (sh * 0.82F);
        int y0 = y1 - boxH;

        int bgAlpha = (int) (alpha * 0.55F);
        gfx.fill(x0, y0, x0 + boxW, y1, (bgAlpha << 24) | 0x000000);

        int color = (alpha << 24) | 0xFFFFFF;
        int ty = y0 + PAD_Y;
        for (String line : lines) {
            gfx.drawCenteredString(font, line, sw / 2, ty, color);
            ty += LINE_HEIGHT;
        }
    }

    /** 按像素宽度逐字折行（中英文混排都能断）。 */
    private static List<String> wrap(Font font, String raw, int maxWidth) {
        List<String> lines = new ArrayList<>();
        if (raw == null || raw.isEmpty()) {
            return lines;
        }
        StringBuilder cur = new StringBuilder();
        int curW = 0;
        for (int i = 0; i < raw.length(); ) {
            int cp = raw.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == '\n') {
                lines.add(cur.toString());
                cur.setLength(0);
                curW = 0;
                continue;
            }
            String ch = new String(Character.toChars(cp));
            int w = font.width(ch);
            if (curW + w > maxWidth && cur.length() > 0) {
                lines.add(cur.toString());
                cur.setLength(0);
                curW = 0;
            }
            cur.append(ch);
            curW += w;
        }
        if (cur.length() > 0) {
            lines.add(cur.toString());
        }
        return lines;
    }
}
