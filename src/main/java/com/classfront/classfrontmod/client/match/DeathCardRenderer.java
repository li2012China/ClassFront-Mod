package com.classfront.classfrontmod.client.match;

import com.classfront.classfrontmod.match.MatchTeam;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.Locale;
import java.util.UUID;

/**
 * 淘汰者卡片：彻底死亡后等待 1 秒，从屏幕底部滑出；显示<b>淘汰你的那个人</b>——
 * 左侧为头像，右侧为名字、本场击杀、死亡与 K/D，一直显示到转场结束（{@link DeathCinematic#cardVisible()}）。
 *
 * <p>注册在 {@code death_fade} 之上的 GUI 层，因此转场末尾渐黑时卡片仍清晰可见。</p>
 */
public final class DeathCardRenderer {

    private static final int CARD_BG = 0xE6141418;
    private static final int CARD_BORDER = 0x33FFFFFF;
    private static final int AVATAR_BG = 0xFF26262C;
    private static final int DIVIDER = 0x22FFFFFF;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int LABEL = 0xFF9AA0A6;
    private static final int ACCENT_FALLBACK = 0xFFE05A4F;

    private static final int CARD_H = 66;
    private static final int AVATAR = 46;
    private static final int BOTTOM_MARGIN = 22;

    private DeathCardRenderer() {
    }

    public static void render(GuiGraphics gfx, DeltaTracker delta) {
        if (!DeathCinematic.cardVisible()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.options.hideGui) {
            return;
        }
        float pt = Mth.clamp(delta.getGameTimeDeltaPartialTick(false), 0.0F, 1.0F);
        float raw = DeathCinematic.cardSlide(pt);
        // ease-out cubic：快速滑出、末尾柔和停住
        float p = 1.0F - (float) Math.pow(1.0F - raw, 3.0);
        int w = gfx.guiWidth();
        int h = gfx.guiHeight();

        int cardW = Math.min(460, Math.max(200, w - 40));
        int x0 = (w - cardW) / 2;
        int yEnd = h - CARD_H - BOTTOM_MARGIN;
        int yStart = h + 2;
        int y0 = Math.round(Mth.lerp(p, yStart, yEnd));
        if (y0 >= h) {
            return;
        }
        int y1 = y0 + CARD_H;
        Font font = mc.font;

        // 卡片底 + 描边 + 左侧阵营色竖条
        gfx.fill(x0, y0, x0 + cardW, y1, CARD_BG);
        gfx.fill(x0, y0, x0 + cardW, y0 + 1, CARD_BORDER);
        gfx.fill(x0, y1 - 1, x0 + cardW, y1, CARD_BORDER);
        gfx.fill(x0, y0, x0 + 1, y1, CARD_BORDER);
        gfx.fill(x0 + cardW - 1, y0, x0 + cardW, y1, CARD_BORDER);
        MatchTeam team = DominationClientState.myTeam();
        int accent = ACCENT_FALLBACK;
        if (team != null) {
            accent = 0xFF000000 | (team.getColor() & 0xFFFFFF);
        }
        gfx.fill(x0, y0, x0 + 3, y1, accent);

        // ---- 左：淘汰者头像（在线玩家取真实皮肤，AI / 离线退回默认皮肤；无淘汰者退回本地玩家皮肤） ----
        int ax = x0 + 12;
        int ay = y0 + (CARD_H - AVATAR) / 2;
        gfx.fill(ax - 2, ay - 2, ax + AVATAR + 2, ay + AVATAR + 2, AVATAR_BG);
        PlayerSkin skin = killerSkin(mc, player);
        if (skin != null) {
            PlayerFaceRenderer.draw(gfx, skin, ax, ay, AVATAR);
        }

        // 头像与文字之间的分隔线
        int tx = ax + AVATAR + 16;
        gfx.fill(tx - 8, y0 + 12, tx - 7, y1 - 12, DIVIDER);

        // ---- 右：淘汰者名字 ----
        String name = DeathCinematic.cardName();
        if (name == null || name.isEmpty()) {
            name = player.getName().getString();
        }
        PoseStack ps = gfx.pose();
        ps.pushPose();
        ps.translate(tx, y0 + 9, 0.0F);
        ps.scale(1.2F, 1.2F, 1.0F);
        gfx.drawString(font, name, 0, 0, TEXT, false);
        ps.popPose();

        // ---- 右：本场击杀 / 死亡 / K/D ----
        int right = x0 + cardW - 14;
        int colW = Math.max(36, (right - tx) / 3);
        int kills = DeathCinematic.cardKills();
        int deaths = DeathCinematic.cardDeaths();
        String[] labels = {
                Component.translatable("classfrontmod.deathcard.kills").getString(),
                Component.translatable("classfrontmod.deathcard.deaths").getString(),
                Component.translatable("classfrontmod.deathcard.kd").getString()
        };
        String[] values = {
                String.valueOf(kills),
                String.valueOf(deaths),
                kdText(kills, deaths)
        };
        int labelY = y0 + 34;
        int valueY = y0 + 45;
        for (int i = 0; i < 3; i++) {
            int cx = tx + i * colW;
            gfx.drawString(font, labels[i], cx, labelY, LABEL, false);
            gfx.drawString(font, values[i], cx, valueY, TEXT, false);
        }
    }

    /** 淘汰者皮肤：在线玩家用 tab 列表里的真实皮肤，AI / 未上线用 UUID 对应的默认皮肤。 */
    private static PlayerSkin killerSkin(Minecraft mc, LocalPlayer fallback) {
        String raw = DeathCinematic.cardUuid();
        if (raw == null || raw.isEmpty()) {
            return fallback.getSkin();
        }
        UUID uuid;
        try {
            uuid = UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            return fallback.getSkin();
        }
        try {
            if (mc.getConnection() != null) {
                net.minecraft.client.multiplayer.PlayerInfo info = mc.getConnection().getPlayerInfo(uuid);
                if (info != null && info.getSkin() != null) {
                    return info.getSkin();
                }
            }
        } catch (Throwable ignored) {
        }
        return net.minecraft.client.resources.DefaultPlayerSkin.get(uuid);
    }

    /** K/D：无死亡时记击杀数，否则击杀/死亡（两位小数）。 */
    private static String kdText(int kills, int deaths) {
        if (deaths <= 0) {
            return String.format(Locale.ROOT, "%.2f", (double) kills);
        }
        return String.format(Locale.ROOT, "%.2f", (double) kills / deaths);
    }
}
