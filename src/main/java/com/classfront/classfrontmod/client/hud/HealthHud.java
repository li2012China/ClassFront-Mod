package com.classfront.classfrontmod.client.hud;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.client.match.DominationClientState;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/**
 * 生命值 HUD：屏幕<b>左下角</b>的 {@code 102×15} 面板 —— 图标 + 粗体血量数字 + 64×7 血条，
 * 顶部 1px 细线表示耐力。仅在征服模式进行中接管（离开对局后原版血量心照常显示）。
 *
 * <p>三条硬规则：① 血量取 {@code lerp(上一 tick, 本 tick, partialTick)} 平滑下降；
 * ② 兜底 {@code Math.max((int)hp, 1)} 永远 ≥ 1；③ 血量 ≤ 5（25%）时整条染 {@code #D15F4C}。</p>
 */
public final class HealthHud {

    /** 白色医疗十字图标（16×16，按 15×15 绘制）。 */
    private static final ResourceLocation ICON = ResourceLocation.fromNamespaceAndPath(
            ClassFrontMod.MODID, "textures/gui/hud/health.png");
    /** 64×7 血条边框贴图（透明内芯 + 1px 浅边）。 */
    private static final ResourceLocation BAR = ResourceLocation.fromNamespaceAndPath(
            ClassFrontMod.MODID, "textures/gui/hud/health_bar.png");

    private static final int ICON_SIZE = 15;
    /** 面板宽 / 高。 */
    private static final int W = 102;
    private static final int H = 15;
    /** 底框固定坐标。 */
    private static final int PX = 4;
    private static final int PANEL_TOP = -19;          // 相对屏幕高
    private static final int BASE_Y = -15;             // 血条 / 数字相对屏幕高

    /** 底框半透明黑。 */
    private static final int BG_COLOR = 0xB4000000;
    /** 血条填充：正常绿 / 低血红。 */
    private static final int FILL_NORMAL = 0xFF2ECC71;
    private static final int FILL_LOW = 0xFFD15F4C;
    /** 低血量阈值（25%）。 */
    private static final float LOW_HP = 5.0F;

    private static int cachedHp = -1;
    private static Component cachedText = Component.empty();

    private HealthHud() {
    }

    public static void render(GuiGraphics gfx, DeltaTracker delta) {
        if (com.classfront.classfrontmod.client.match.DeathCamController.hideHud()) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || player.isSpectator() || mc.options.hideGui) {
            return;
        }
        // 仅在征服模式进行中接管；离开对局后原版 HUD 原样回来（屏蔽也只在局内生效）。
        if (!DominationClientState.active()) {
            return;
        }

        float partial = delta.getGameTimeDeltaTicks();
        float stamina = MatchHud.getSmoothedStamina(partial);
        float hp = Mth.lerp(partial, ClientHealthTracker.previousHealth, ClientHealthTracker.currentHealth);
        hp = Mth.clamp(hp, 0.0F, player.getMaxHealth());

        int sh = mc.getWindow().getGuiScaledHeight();
        int top = sh + PANEL_TOP;          // 底框 y
        int baseY = sh + BASE_Y;           // 血条 / 数字 y

        // ---- 底框 102×15 ----
        gfx.fill(PX, top, PX + W, top + H, BG_COLOR);

        // ---- 图标 15×15（源图 16×16）----
        gfx.blit(ICON, PX, top, ICON_SIZE, ICON_SIZE, 0, 0, 16, 16, 16, 16);

        // ---- 血量数字：粗体，缓存复用 ----
        int shown = Math.max((int) hp, 1);                    // ★ 活着至少显示 1
        if (shown != cachedHp) {
            cachedHp = shown;
            cachedText = Component.literal(String.valueOf(shown)).withStyle(ChatFormatting.BOLD);
        }
        gfx.drawString(mc.font, cachedText, 24, top + 4, 0xFFFFFFFF, false);

        // ---- 血条（固定槽 + 比例填充，右端留 4px 余量不出面板）----
        int bx = 42, by = top + 4, bw = 60, bh = 7;
        float barW = (bw - 2) * hp / 20.0F;                   // 填充缩进边框 1px
        int fillColor = ClientHealthTracker.currentHealth <= LOW_HP ? FILL_LOW : FILL_NORMAL;
        gfx.fill(bx + 1, by + 1, bx + 1 + (int) barW, by + bh - 1, fillColor);

        // 边框贴图叠加（64→60 轻微压缩，scissor 限制在槽位内）
        gfx.enableScissor(bx, by, bx + bw, by + bh);
        gfx.blit(BAR, bx, by, bw, bh, 0, 0, 64, 7, 64, 7);
        gfx.disableScissor();

        // ---- 低血量叠层 ----
        if (ClientHealthTracker.currentHealth <= LOW_HP) {
            gfx.fill(bx + 1, by + 1, bx + 1 + (int) barW, by + bh - 1, 0x40D15F4C);
        }

        // ---- 耐力线（顶边 1px，满耐力时不绘制）----
        if (stamina < MatchHud.MAX) {
            int food = player.getFoodData().getFoodLevel();
            int color = food <= 1 ? 0xFF000000 : 0xFFFFFFFF;  // 力竭 → 变黑
            int lineW = (int) ((W - 2) * stamina / MatchHud.MAX);
            if (lineW > 0) {
                gfx.fill(PX + 1, top, PX + 1 + lineW, top + 1, color);
            }
        }

        // ---- 受伤闪烁（命中 + 血量差），全屏红晕 ----
        // 用 partialTick 在上一 tick / 本 tick 之间插值：原来直接拿 20Hz 的 tick 值去画全屏 alpha，
        // 中弹或连续掉血时整屏红晕会一阶一阶地跳（肉眼就是「闪烁」）。
        float pt = Mth.clamp(partial, 0.0F, 1.0F);
        float hit = Mth.lerp(pt, ClientHealthTracker.prevHitFlash, ClientHealthTracker.hitFlash);
        float dmg = Mth.lerp(pt, ClientHealthTracker.prevDamageFlash, ClientHealthTracker.damageFlash);
        float flash = Math.max(hit, dmg / 0.8F);
        if (flash > 0.01F) {
            int a = (int) (Math.min(flash, 1.0F) * 0.18F * 255.0F);
            gfx.fill(0, 0, gfx.guiWidth(), gfx.guiHeight(), (a << 24) | 0xFF0000);
        }
    }
}
