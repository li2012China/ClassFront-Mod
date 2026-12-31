package com.classfront.classfrontmod.client.match;

import com.classfront.classfrontmod.gun.item.GunItem;
import com.classfront.classfrontmod.item.ModGuns;
import com.classfront.classfrontmod.match.ClientboundMatchSummaryPacket;
import com.classfront.classfrontmod.match.MatchStage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import com.mojang.blaze3d.platform.Lighting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionf;

/**
 * 每局结束屏（结算阶段进入时由 {@code ClientMatchHandler#onSummary} 打开）。
 *
 * <p>表现：锁住视角、禁止操作（{@code Screen} 天然拦截游戏输入），全屏暗化，
 * 左侧渲染<b>持本局最佳枪、走路动画</b>的玩家（复用原版 {@code InventoryScreen} 的角色渲染套路 +
 * {@code PlayerModelGunPoseMixin} 端枪姿势 + GeoItem 持枪渲染），右侧 3×2 展示战绩
 * （文字在上、数字更大）。对局真正结束（状态包阶段变回 none）或点「继续」即关闭。</p>
 */
public final class MatchSummaryScreen extends Screen {

    /** 面板配色（与其他 HUD 统一）。 */
    private static final int BG_COLOUR = 0xB4000000;
    private static final int BORDER_COLOUR = 0x30FFFFFF;
    private static final int TEXT = 0xFFF2F2F2;
    private static final int SUBTEXT = 0xFFC8C8C8;

    private final String gunId;
    private final int kills;
    private final int assists;
    private final int deaths;
    private final int score;
    private final int bullets;

    /** 开场时记住玩家原本主手物品，关屏还原（避免污染真实背包）。 */
    private ItemStack savedMainHand = ItemStack.EMPTY;
    /** 原本主手可能为空，单独记标记才能把空手也还原回去。 */
    private boolean hasSavedMainHand;
    /** 角色展示缓慢转动的角（弧度），让持枪侧来回可见。 */
    private float spin;
    /** 兜底自关帧计数（极端情况下阶段包没收到的保险）。 */
    private int frames;

    public MatchSummaryScreen(ClientboundMatchSummaryPacket packet) {
        super(Component.translatable("classfrontmod.summary.title"));
        this.gunId = packet.gunId();
        this.kills = packet.kills();
        this.assists = packet.assists();
        this.deaths = packet.deaths();
        this.score = packet.score();
        this.bullets = packet.bullets();
    }

    @Override
    protected void init() {
        // 把玩家主手临时换成「本局最佳枪」，让左侧人物端着正确的枪（关屏还原）。
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && !gunId.isEmpty()) {
            var holder = ModGuns.GUNS.get(gunId);
            if (holder != null) {
                savedMainHand = player.getMainHandItem().copy();
                hasSavedMainHand = true;
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(holder.value()));
            }
        }
        int by = (int) (this.height * 0.84);
        this.addRenderableWidget(Button.builder(Component.translatable("classfrontmod.summary.continue"),
                        b -> Minecraft.getInstance().setScreen(null))
                .pos(this.width / 2 - 70, by + 12).size(140, 24).build());
    }

    @Override
    public void onClose() {
        // 还原主手物品，免得残留最佳枪模型
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && hasSavedMainHand) {
            player.setItemInHand(InteractionHand.MAIN_HAND, savedMainHand);
            savedMainHand = ItemStack.EMPTY;
            hasSavedMainHand = false;
        }
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        // 不暂停：让世界继续渲染、走路动画自然流动（视角仍被 Screen 锁住）。
        return false;
    }

    /** 我们自己画暗化 + 面板，关掉原版菜单背景。 */
    @Override
    public void renderBackground(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
    }

    @Override
    public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        // 对局真正结束（阶段回到 none）→ 收屏
        if (MatchStage.ID_NONE.equals(DominationClientState.stage()) || ++frames > 2000) {
            Minecraft.getInstance().setScreen(null);
            return;
        }
        // 驱动平缓的走路动画：speed 同时决定摆幅与每帧相位增量，0.35F/0.6F 会导致相位飞速推进，
        // 这里降到 0.09F 并放缓收敛，让角色以自然的慢步展示持枪姿势。
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) {
            player.walkAnimation.update(0.09F, 0.12F);
        }
        this.spin += 0.012F;

        int W = this.width, H = this.height;
        gui.fill(0, 0, W, H, 0xD0000000);

        gui.drawCenteredString(this.font, Component.translatable("classfrontmod.summary.title"),
                W / 2, (int) (H * 0.055), TEXT);

        int padX = (int) (W * 0.06);
        int topY = (int) (H * 0.14);
        int botY = (int) (H * 0.82);
        int panelH = botY - topY;
        int leftW = (int) ((W - 3 * padX) * 0.46);
        int rightX = padX * 2 + leftW;
        int rightW = W - padX - rightX;

        drawPanel(gui, padX, topY, leftW, panelH);
        drawPanel(gui, rightX, topY, rightW, panelH);

        // ---- 左：持枪人物 ----
        int cx = padX + leftW / 2;
        int cy = topY + panelH / 2;
        if (player != null) {
            float scale = (panelH * 0.74F) / Math.max(0.5F, player.getBbHeight());
            renderCharacter(gui, cx, cy, scale);
        }
        // 角色名 + 最佳枪名
        if (player != null) {
            gui.drawCenteredString(this.font, player.getName(), cx, topY + 8, SUBTEXT);
        }
        gui.drawCenteredString(this.font, Component.translatable("classfrontmod.summary.bestgun"),
                cx, topY + panelH - 42, SUBTEXT);
        gui.drawCenteredString(this.font, gunName(), cx, topY + panelH - 26, TEXT);

        // ---- 右：3×2 战绩 ----
        gui.drawCenteredString(this.font, Component.translatable("classfrontmod.summary.stats"),
                rightX + rightW / 2, topY + 8, SUBTEXT);
        drawStatsGrid(gui, rightX, topY, rightW, panelH);

        super.render(gui, mouseX, mouseY, partialTick);
    }

    // ---------------------------------------------------------------- 绘制工具

    private void drawPanel(GuiGraphics gui, int x, int y, int w, int h) {
        gui.fill(x, y, x + w, y + h, BG_COLOUR);
        drawBorder(gui, x, y, w, h, BORDER_COLOUR);
    }

    private void drawBorder(GuiGraphics gui, int x, int y, int w, int h, int c) {
        gui.fill(x, y, x + w, y + 1, c);
        gui.fill(x, y + h - 1, x + w, y + h, c);
        gui.fill(x, y, x + 1, y + h, c);
        gui.fill(x + w - 1, y, x + w, y + h, c);
    }

    private void drawStatsGrid(GuiGraphics gui, int x, int y, int w, int h) {
        String[] labelKeys = {
                "classfrontmod.summary.stat.kd", "classfrontmod.summary.stat.kills",
                "classfrontmod.summary.stat.assists", "classfrontmod.summary.stat.deaths",
                "classfrontmod.summary.stat.score", "classfrontmod.summary.stat.bullets"
        };
        String[] values = {
                kdText(), String.valueOf(kills), String.valueOf(assists),
                String.valueOf(deaths), String.valueOf(score), String.valueOf(bullets)
        };
        int cols = 3, rows = 2;
        int cw = w / cols, ch = h / rows;
        int m = 8;
        for (int i = 0; i < 6; i++) {
            int c = i % cols, r = i / cols;
            int cellX = x + c * cw, cellY = y + r * ch;
            // 单元格内描边
            drawBorder(gui, cellX + m, cellY + m, cw - 2 * m, ch - 2 * m, 0x18FFFFFF);
            int cellCx = cellX + cw / 2;
            // 标签（上）
            gui.drawCenteredString(this.font, Component.translatable(labelKeys[i]),
                    cellCx, cellY + (int) (ch * 0.24), SUBTEXT);
            // 数字（放大，下）
            String val = values[i];
            int textW = this.font.width(val);
            float sH = (ch * 0.36F) / 9.0F;
            float sW = (cw * 0.84F) / Math.max(1, textW);
            float s = Math.min(sH, sW);
            PoseStack ps = gui.pose();
            ps.pushPose();
            ps.translate(cellCx, cellY + (int) (ch * 0.42), 0.0);
            ps.scale(s, s, 1.0F);
            gui.drawCenteredString(this.font, Component.literal(val), 0, 0, TEXT);
            ps.popPose();
        }
    }

    /** K/D：无死亡时记击杀数，否则击杀/死亡（两位小数）。 */
    private String kdText() {
        if (deaths == 0) {
            return String.format("%.2f", (double) kills);
        }
        return String.format("%.2f", (double) kills / deaths);
    }

    private Component gunName() {
        if (gunId.isEmpty()) {
            return Component.literal("—");
        }
        var holder = ModGuns.GUNS.get(gunId);
        if (holder == null) {
            return Component.literal(gunId);
        }
        ItemStack stack = new ItemStack(holder.value());
        return stack.getHoverName();
    }

    /**
     * 渲染左侧人物（照 {@code InventoryScreen#renderEntityInInventory} 的套路）。
     * 关键：Z 轴用负缩放把模型掰向相机；临时把玩家朝向设为 180° 正面 + 轻微转动。
     */
    private void renderCharacter(GuiGraphics gui, int cx, int cy, float scale) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        PoseStack pose = gui.pose();
        pose.pushPose();
        pose.translate(cx, cy, 50.0);
        pose.scale(scale, scale, -scale);
        pose.translate(0.0F, player.getBbHeight() / 2.0F, 0.0F);
        Quaternionf q = new Quaternionf().rotateZ((float) Math.PI);
        pose.mulPose(q);

        Lighting.setupForEntityInInventory();
        EntityRenderDispatcher erd = Minecraft.getInstance().getEntityRenderDispatcher();
        erd.setRenderShadow(false);

        // 临时掰向相机（照 InventoryScreen），关屏前还原
        float yBody = player.yBodyRot;
        float yRot = player.getYRot();
        float xRot = player.getXRot();
        float turn = (float) Math.toDegrees(Math.sin(this.spin) * 0.45F);
        player.yBodyRot = 180.0F + turn;
        player.setYRot(180.0F + turn);
        player.setXRot(0.0F);
        player.yHeadRot = player.getYRot();
        player.yHeadRotO = player.getYRot();

        RenderSystem.runAsFancy(() -> erd.render(player, 0.0, 0.0, 0.0, 0.0F, 1.0F,
                pose, gui.bufferSource(), 15728880));
        gui.flush();
        erd.setRenderShadow(true);

        player.yBodyRot = yBody;
        player.setYRot(yRot);
        player.setXRot(xRot);
        pose.popPose();
        Lighting.setupFor3DItems();
    }
}
