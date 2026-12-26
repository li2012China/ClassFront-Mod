package com.classfront.classfrontmod.client.match;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * 对局 HUD 上的「弹出提示」，照 BlockFront 的 popup message（{@code tY} / {@code qj}）做。
 *
 * <p>BF 里<b>爆头、守住据点、远射、首杀</b>这类瞬时反馈<b>不走通知卡片</b>，而是在 HUD 上
 * 堆一条小横条，样子是这样的：</p>
 * <ul>
 *   <li>高 13 像素，宽 = 文字宽 + 内边距，文字画在 +3 / +3；</li>
 *   <li>出现的瞬间整条是文字色的高亮，随后高亮褪掉，剩暗底 + 亮字；</li>
 *   <li>持续 40 tick（约 2 秒），到点淡出；多条叠在一起，间隔 2 像素，最多 8 条。</li>
 * </ul>
 *
 * <p><b>位置：准星右上方</b>（不是屏幕顶部）。屏幕顶部居中那块留给「据点被夺」这类结果通报，
 * 而计分反馈要跟着视线走 —— 玩家开枪、占点时眼睛就在准星上，提示摆在准星右上才不用挪视线。</p>
 *
 * <p>偏移量按界面尺寸算（{@link #OFFSET_X_RATIO} / {@link #OFFSET_Y_RATIO} 两个比例 + 上下限），
 * 这样 427×240 的小窗口和 4K 全屏下都落在同一块相对位置上，不会贴边也不会压到准星。
 * 多条<b>向上生长</b>（最新的在最下面、紧贴锚点），堆到顶了整块往下让，绝不越过准星。</p>
 */
public final class MatchPopups {

    /** 同时最多显示几条（BF 也是 8，超了丢最旧的）。 */
    private static final int MAX = 8;
    /** 每条的高度（像素，和 BF 的 {@code tY#getHeight()} 一致）。 */
    private static final int HEIGHT = 13;
    private static final int SPACING = 2;
    private static final int PAD_X = 3;
    /** 锚点相对准星（屏幕中心）往右偏多少：界面宽度的比例，再钳到 [MIN, MAX] 像素。 */
    private static final float OFFSET_X_RATIO = 0.075F;
    private static final int OFFSET_X_MIN = 24;
    private static final int OFFSET_X_MAX = 96;
    /** 锚点相对准星往上偏多少：界面高度的比例，再钳到 [MIN, MAX] 像素。 */
    private static final float OFFSET_Y_RATIO = 0.16F;
    private static final int OFFSET_Y_MIN = 28;
    private static final int OFFSET_Y_MAX = 84;
    /** 整块提示的上边界：不让开顶部 HUD 横条（它占到 y≈26）就会糊在一起。 */
    private static final int MIN_TOP = 30;
    private static final int EDGE_MARGIN = 2;
    /** 默认持续 tick（服务端没指定时用）。 */
    private static final int DEFAULT_TICKS = 40;
    /** 最后这几 tick 用来淡出。 */
    private static final int FADE_OUT_TICKS = 6;
    /** 可见度逼近目标的速度（0.45 → 三四帧到位，跟 BF 的 0.6 手感接近）。 */
    private static final float APPROACH = 0.45F;
    /** 暗底。 */
    private static final int BACKDROP = 0x000000;
    /** 暗底的最大不透明度（0.55 ≈ BF 那种半透明黑）。 */
    private static final float BACKDROP_ALPHA = 0.55F;
    /** 文字色高亮的最大不透明度（刚弹出时最浓，随后褪掉）。 */
    private static final float HIGHLIGHT_ALPHA = 0.45F;

    private static final List<Popup> POPUPS = new ArrayList<>();

    private MatchPopups() {
    }

    /**
     * 弹一条提示。
     *
     * @param color 文字色（也是刚弹出时那层高亮的颜色），0xRRGGBB
     * @param ticks 持续 tick，≤0 用 {@value #DEFAULT_TICKS}
     */
    public static void push(@NotNull Component text, int color, int ticks) {
        POPUPS.add(new Popup(text, color & 0xFFFFFF, ticks > 0 ? ticks : DEFAULT_TICKS));
        while (POPUPS.size() > MAX) {
            POPUPS.removeFirst();
        }
    }

    /** 每客户端 tick 推进：倒计时 + 淡入淡出，到点移除。 */
    public static void tick() {
        POPUPS.removeIf(Popup::tick);
    }

    public static void clear() {
        POPUPS.clear();
    }

    public static boolean isEmpty() {
        return POPUPS.isEmpty();
    }

    /** 画在准星右上方：左边缘贴锚点，向上生长。 */
    public static void render(@NotNull GuiGraphics gfx, @NotNull Minecraft mc) {
        if (POPUPS.isEmpty()) {
            return;
        }
        Font font = mc.font;
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();

        // 锚点：准星（屏幕中心）右上方，偏移随界面尺寸缩放
        int anchorLeft = sw / 2 + Mth.clamp(Math.round(sw * OFFSET_X_RATIO), OFFSET_X_MIN, OFFSET_X_MAX);
        int anchorBottom = sh / 2 - Mth.clamp(Math.round(sh * OFFSET_Y_RATIO), OFFSET_Y_MIN, OFFSET_Y_MAX);

        // 整块向上堆：最新的那条贴着锚点，旧的往上顶；堆不下就整块往下让
        int block = POPUPS.size() * (HEIGHT + SPACING) - SPACING;
        int y = Mth.clamp(anchorBottom - block, MIN_TOP, Math.max(MIN_TOP, anchorBottom - HEIGHT));
        for (Popup popup : POPUPS) {
            int width = font.width(popup.text) + PAD_X * 2;
            // 左边缘贴锚点；太长时整体左移，别顶出屏幕右边
            int x = Math.min(anchorLeft, sw - width - EDGE_MARGIN);
            float vis = popup.visible;
            if (vis > 0.01F) {
                int backdrop = ((int) (vis * BACKDROP_ALPHA * 255.0F) << 24) | BACKDROP;
                gfx.fill(x, y, x + width, y + HEIGHT, backdrop);
                int highlight = ((int) (vis * HIGHLIGHT_ALPHA * 255.0F) << 24) | popup.color;
                gfx.fill(x, y, x + width, y + HEIGHT, highlight);
                // 快消失时字才跟着淡，正常显示期间保持全亮（字一透明就看不清了）
                int textAlpha = (int) (Mth.clamp(vis * 1.6F, 0.0F, 1.0F) * 255.0F);
                gfx.drawString(font, popup.text, x + PAD_X, y + PAD_X,
                        (textAlpha << 24) | popup.color, false);
            }
            y += HEIGHT + SPACING;
        }
    }

    private static final class Popup {
        @NotNull
        private final Component text;
        private final int color;
        private int remaining;
        /** 可见度 0..1，向目标值逼近，用来做淡入淡出。 */
        private float visible;

        private Popup(@NotNull Component text, int color, int ticks) {
            this.text = text;
            this.color = color;
            this.remaining = ticks;
        }

        /** @return 该移除了返回 {@code true}。 */
        private boolean tick() {
            remaining--;
            float target = remaining <= 0 ? 0.0F
                    : (remaining < FADE_OUT_TICKS ? remaining / (float) FADE_OUT_TICKS : 1.0F);
            visible = Mth.lerp(APPROACH, visible, target);
            return remaining <= 0 && visible <= 0.02F;
        }
    }
}
