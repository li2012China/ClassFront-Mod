package com.classfront.classfrontmod.update;

import com.classfront.classfrontmod.client.menu.ClassFrontMenuButton;
import com.classfront.classfrontmod.sound.ModSounds;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/**
 * 更新界面（对应 BlockFront 的 {@code bC}）：标题 + 随状态变化的文案 + 进度条 + 安装/重试按钮。
 *
 * <p>规则照搬参考实现：</p>
 * <ul>
 *   <li>进场时若还是 {@code IDLE} 就自动开始下载；</li>
 *   <li>{@code READY} → 按钮变「安装」，且允许 ESC 退出（装不装由玩家决定）；</li>
 *   <li>{@code FAILED} → 按钮变「重试」，ESC 被拦（还没装好，不能就这么走）；</li>
 *   <li>{@code DOWNLOADING} → 进度条按字节数走，下面一行显示 {@code x / y MB (n%)}。</li>
 * </ul>
 */
public final class UpdateScreen extends Screen {

    private static final Component TITLE = Component.translatable("classfrontmod.screen.update.title");
    private static final Component INSTALL = Component.translatable("classfrontmod.screen.update.button.install");
    private static final Component RETRY = Component.translatable("classfrontmod.screen.update.button.retry");

    private static final int PANEL_W = 300;
    private static final int PANEL_H = 120;
    private static final int PAD = 12;
    private static final int TEXT_W = 210;
    private static final int BAR_W = 276;
    private static final int BAR_H = 8;
    /** 更新图标（贴图 11×11）放大到 22×22 显示。 */
    private static final int ICON_SIZE = 22;
    private static final int ICON_TEX = 11;

    @Nullable
    private final Screen parent;
    @Nullable
    private ClassFrontMenuButton action;
    private List<FormattedCharSequence> lines = List.of();
    /** 上一次看到的状态：用来只在「刚变成 READY」那一帧播一次完成音。 */
    @Nullable
    private UpdateState lastState;

    public UpdateScreen(@Nullable Screen parent) {
        super(TITLE);
        this.parent = parent;
    }

    @Override
    protected void init() {
        super.init();
        UpdateManager manager = ClientUpdateManager.get();
        if (manager.state() == UpdateState.IDLE) {
            manager.prepare();
        }
        // 进场音（对应 BF 的 bC#init 里那一次 SimpleSoundInstance.forUI）
        if (this.minecraft != null) {
            this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(
                    ModSounds.GUI_UPDATE_START.get(), 1.0F, 1.0F));
        }
        int width = Math.max(this.font.width(INSTALL), this.font.width(RETRY)) + 20;
        int x = this.width / 2 - width / 2;
        int y = this.height / 2 + PANEL_H / 2 - 40;
        this.action = new ClassFrontMenuButton(x, y, width, 20, INSTALL,
                button -> {
                    switch (ClientUpdateManager.get().state()) {
                        case READY -> ClientUpdateManager.get().install();
                        case FAILED -> ClientUpdateManager.get().prepare();
                        default -> {
                        }
                    }
                }, ClassFrontMenuButton.Style.PANEL, true);
        this.action.visible = false;
        this.action.active = false;
        this.addRenderableWidget(this.action);
    }

    @Override
    public void tick() {
        super.tick();
        UpdateManager manager = ClientUpdateManager.get();
        UpdateState state = manager.state();
        this.lines = this.font.split(message(manager, state), TEXT_W);
        // 下载校验通过、可以点了 → 播一次完成音（只在状态刚变的那一帧）
        if (state == UpdateState.READY && this.lastState != UpdateState.READY && this.minecraft != null) {
            this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(
                    ModSounds.GUI_UPDATE_COMPLETE.get(), 1.0F, 1.0F));
        }
        this.lastState = state;
        if (this.action != null) {
            switch (state) {
                case READY -> {
                    this.action.visible = true;
                    this.action.active = true;
                    this.action.setMessage(INSTALL);
                }
                case FAILED -> {
                    this.action.visible = true;
                    this.action.active = true;
                    this.action.setMessage(RETRY);
                }
                default -> {
                    this.action.visible = false;
                    this.action.active = false;
                }
            }
        }
    }

    @Override
    public void render(GuiGraphics gfx, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(gfx, mouseX, mouseY, partialTick);
        UpdateManager manager = ClientUpdateManager.get();
        UpdateState state = manager.state();

        int left = this.width / 2 - PANEL_W / 2;
        int top = this.height / 2 - PANEL_H / 2;
        gfx.fill(left, top, left + PANEL_W, top + PANEL_H, 0xE6141414);
        drawBorder(gfx, left, top, PANEL_W, PANEL_H, 0xFF3A3A3A);

        // 标题右侧的更新图标：11×11 的贴图按 2 倍整数放大（22×22），NEAREST 采样才不会糊
        gfx.blit(UpdateManagerClient.icon(),
                left + PANEL_W - PAD - ICON_SIZE, top + PAD,
                ICON_SIZE, ICON_SIZE, 0.0F, 0.0F, ICON_TEX, ICON_TEX, ICON_TEX, ICON_TEX);

        int textX = left + PAD;
        int textY = top + PAD;
        gfx.drawString(this.font, TITLE.copy().withStyle(ChatFormatting.BOLD).withColor(0xFFFF55),
                textX, textY, 0xFFFF55, false);
        Font font = this.font;
        int line = 0;
        for (FormattedCharSequence sequence : this.lines) {
            gfx.drawString(font, sequence, textX, textY + 20 + line * (font.lineHeight + 2), 0xFFFFFF, false);
            line++;
        }

        if (state != UpdateState.FAILED) {
            float ratio = switch (state) {
                case READY, VERIFYING -> 1.0F;
                case DOWNLOADING -> manager.totalBytes() > 0L
                        ? Mth.clamp(manager.downloadedBytes() / (float) manager.totalBytes(), 0.0F, 1.0F) : 0.0F;
                default -> 0.0F;
            };
            int barY = top + PANEL_H - 46;
            gfx.fill(textX - 1, barY - 1, textX + BAR_W + 1, barY + BAR_H + 1, 0xFF000000);
            gfx.fill(textX, barY, textX + Math.round(BAR_W * ratio), barY + BAR_H, 0xFF55AAFF);
            if (state == UpdateState.DOWNLOADING) {
                Component progress = Component.literal(progress(manager)).withStyle(ChatFormatting.GRAY);
                gfx.drawCenteredString(font, progress, this.width / 2, barY + BAR_H + 4, 0xFFAAAAAA);
            }
        }
        // 不能调 super.render()：1.21.1 的 Screen.render 会再调一次 renderBackground()，
        // 把上面刚画的面板与文字整体盖暗（像压在了背景后面）。这里只补画控件。
        for (Renderable renderable : this.renderables) {
            renderable.render(gfx, mouseX, mouseY, partialTick);
        }
    }

    @Override
    public void renderBackground(GuiGraphics gfx, int mouseX, int mouseY, float partialTick) {
        gfx.fill(0, 0, this.width, this.height, 0x99000000);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        // 还没装好就不许走（免得玩家半途退出留个坏包）；装好了爱走不走
        return ClientUpdateManager.get().state() == UpdateState.READY;
    }

    @Override
    public void onClose() {
        Minecraft mc = this.minecraft;
        if (mc == null) {
            return;
        }
        mc.setScreen(this.parent != null ? this.parent
                : new com.classfront.classfrontmod.client.menu.ClassFrontMainMenuScreen());
    }

    @NotNull
    private static Component message(@NotNull UpdateManager manager, @NotNull UpdateState state) {
        return switch (state) {
            case READY -> Component.translatable("classfrontmod.screen.update.message.ready");
            case FAILED -> {
                String key = manager.failKey();
                yield Component.translatable("classfrontmod.screen.update.status.failed",
                        Component.translatable(key != null ? key : "classfrontmod.screen.update.fail.download"))
                        .withStyle(ChatFormatting.RED);
            }
            default -> Component.translatable("classfrontmod.screen.update.message.updating",
                    Component.literal(manager.version()).withStyle(ChatFormatting.YELLOW));
        };
    }

    @NotNull
    private static String progress(@NotNull UpdateManager manager) {
        long done = manager.downloadedBytes();
        long total = manager.totalBytes();
        return total <= 0L
                ? String.format(Locale.ROOT, "%.1f MB", done / 1_048_576.0)
                : String.format(Locale.ROOT, "%.1f / %.1f MB (%d%%)", done / 1_048_576.0,
                total / 1_048_576.0, (int) (100L * done / total));
    }

    private static void drawBorder(GuiGraphics gfx, int x, int y, int w, int h, int color) {
        gfx.fill(x, y, x + w, y + 1, color);
        gfx.fill(x, y + h - 1, x + w, y + h, color);
        gfx.fill(x, y, x + 1, y + h, color);
        gfx.fill(x + w - 1, y, x + w, y + h, color);
    }
}
