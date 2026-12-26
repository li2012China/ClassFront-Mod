package com.classfront.classfrontmod.client.menu;

import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.Util;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.sound.ModSounds;
import com.classfront.classfrontmod.update.ClientUpdateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import cool.muyucloud.netherlink.client.ClientTermsController;
import cool.muyucloud.netherlink.client.NetherLinkFriendsScreen;

/**
 * BlockFront-style main menu: cover-fit background image, ClassFront logo on
 * top, horizontal nav buttons, version/copyright footer, fade-in overlay.
 * Replaces the vanilla TitleScreen (see TitleScreenHandler).
 */
public class ClassFrontMainMenuScreen extends Screen {

    private static final ResourceLocation[] BACKGROUNDS = new ResourceLocation[5];
    private static final ResourceLocation LOGO =
            ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "textures/gui/title/classfront_logo_large.png");
    private static final int BG_BASE_WIDTH = 854;
    private static final int BG_BASE_HEIGHT = 480;
    private static final int LOGO_TEX_WIDTH = 1024;
    private static final int LOGO_TEX_HEIGHT = 256;
    private static final int LOGO_MAX_WIDTH = 460;
    private static final float LOGO_WIDTH_RATIO = 0.34F;
    private static final int LOGO_MIN_WIDTH = 240;
    private static final float PANEL_X_RATIO = 0.045F;
    private static final int PANEL_MIN_X = 18;
    private static final int PANEL_MAX_X = 120;
    private static final int LOGO_Y = 18;
    private static final int LOGO_GAP = 16;
    /** 标题区底衬：从屏幕最左到最右的半透明黑色条，衬托 logo。 */
    private static final int TITLE_BAND_COLOR = 0x66000000;
    private static final int TITLE_BAND_PAD_BOTTOM = 8;
    private static final int NAV_HEIGHT = 20;
    private static final int NAV_GAP = 4;
    private static final int NAV_MIN_WIDTH = 128;
    /** 「退出游戏」与上面几项之间的额外留白，避免误点到关掉游戏。 */
    private static final int QUIT_GAP = 14;
    private static final long FADE_MS = 700;

    static {
        for (int i = 0; i < BACKGROUNDS.length; i++) {
            BACKGROUNDS[i] = ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID,
                    "textures/gui/background/menu/" + i + ".png");
        }
    }

    private final ResourceLocation background = BACKGROUNDS[ThreadLocalRandom.current().nextInt(BACKGROUNDS.length)];
    /** 淡入起点：推迟到第一次真正 render 时才记，避免界面在加载阶段就被构造、FADE_MS 还没显示就耗尽。 */
    private long openedAt = -1L;
    private boolean fadeStarted = false;

    /** 竖排按钮列的左边界（随界面尺寸伸缩）。 */
    private int panelX = PANEL_MIN_X;
    private int logoW = LOGO_MAX_WIDTH;
    private int logoH = Math.round(LOGO_MAX_WIDTH * (float) LOGO_TEX_HEIGHT / LOGO_TEX_WIDTH);

    public ClassFrontMainMenuScreen() {
        super(Component.literal("classfront.screen.menu"));
    }

    private void layoutMetrics() {
        this.panelX = Mth.clamp(Math.round(this.width * PANEL_X_RATIO), PANEL_MIN_X, PANEL_MAX_X);
        this.logoW = Mth.clamp(Math.round(this.width * LOGO_WIDTH_RATIO), LOGO_MIN_WIDTH, LOGO_MAX_WIDTH);
        this.logoH = Math.round(this.logoW * (float) LOGO_TEX_HEIGHT / LOGO_TEX_WIDTH);
    }

    @Override
    protected void init() {
        layoutMetrics();

        Component singleplayer = Component.translatable("menu.singleplayer").withStyle(ChatFormatting.BOLD);
        Component multiplayer = Component.translatable("menu.multiplayer").withStyle(ChatFormatting.BOLD);
        Component options = Component.translatable("menu.options").withStyle(ChatFormatting.BOLD);
        Component quit = Component.translatable("menu.quit").withStyle(ChatFormatting.BOLD);
        Component friends = Component.translatable("friends.classfrontmod.button").withStyle(ChatFormatting.BOLD);

        // 竖排列表：统一宽度（取最长一项），左对齐排在 logo 正下方
        int bw = Math.max(NAV_MIN_WIDTH, Math.max(
                Math.max(ClassFrontMenuButton.widthFor(this.font, singleplayer),
                        ClassFrontMenuButton.widthFor(this.font, multiplayer)),
                Math.max(ClassFrontMenuButton.widthFor(this.font, options),
                        Math.max(ClassFrontMenuButton.widthFor(this.font, quit),
                                ClassFrontMenuButton.widthFor(this.font, friends)))));
        int x = this.panelX;
        int y = LOGO_Y + this.logoH + LOGO_GAP;

        // 有更新就先拦到更新界面：装了新版再进游戏，免得联机时版本对不上
        this.addRenderableWidget(new ClassFrontMenuButton(x, y, bw, NAV_HEIGHT, singleplayer,
                b -> {
                    if (!ClientUpdateManager.intercept(this.minecraft, this)) {
                        this.minecraft.setScreen(new ClassFrontMenuScreens.Singleplayer(this));
                    }
                }, ClassFrontMenuButton.Style.PANEL, true));
        y += NAV_HEIGHT + NAV_GAP;
        this.addRenderableWidget(new ClassFrontMenuButton(x, y, bw, NAV_HEIGHT, multiplayer,
                b -> {
                    if (!ClientUpdateManager.intercept(this.minecraft, this)) {
                        this.minecraft.setScreen(new ClassFrontMenuScreens.Multiplayer(this));
                    }
                }, ClassFrontMenuButton.Style.PANEL, true));
        y += NAV_HEIGHT + NAV_GAP;
        this.addRenderableWidget(new ClassFrontMenuButton(x, y, bw, NAV_HEIGHT, options,
                b -> this.minecraft.setScreen(ClassFrontMenuScreens.options(this, this.minecraft)), ClassFrontMenuButton.Style.PANEL, true));
        y += NAV_HEIGHT + NAV_GAP;
        // 「好友」打开内置的 NetherLink 好友界面（title / pause 是自定义界面，
        // 拿不到 NetherLink 对 TitleScreen 的 mixin 注入，所以这里手动接一次，
        // 并且要先走服务条款接受流程）。
        this.addRenderableWidget(new ClassFrontMenuButton(x, y, bw, NAV_HEIGHT, friends,
                b -> ClientTermsController.runAfterAcceptance(this.minecraft, this,
                        () -> this.minecraft.setScreen(new NetherLinkFriendsScreen(this, true))),
                ClassFrontMenuButton.Style.PANEL, true));
        y += NAV_HEIGHT + NAV_GAP;
        // 「退出游戏」排到列表最下方，与上面几项拉开一点距离，并用红字警示。
        y += QUIT_GAP;
        this.addRenderableWidget(new ClassFrontMenuButton(x, y, bw, NAV_HEIGHT, quit,
                b -> this.minecraft.stop(), ClassFrontMenuButton.Style.PANEL, true)
                .setTextColors(ClassFrontMenuButton.TEXT_DANGER, ClassFrontMenuButton.TEXT_DANGER_HOVER));

        // 每次（重新）进入主菜单都重放淡入：openedAt 在屏幕上屏后才记时，这里先清零，
        // 否则从子界面 / 对局返回时若是复用的同一实例，淡入会跳过、界面直接“弹”出来。
        this.openedAt = -1L;
        this.fadeStarted = false;
    }

    @Override
    public void render(GuiGraphics gfx, int mouseX, int mouseY, float partialTick) {
        // 记淡入起点（首次真正 render 时），并算出元素级淡入 alpha（0→1）。
        // 注意：是「元素本身」淡入（按钮 / logo / 页脚随 alpha 由透明变不透明出现），
        // 不是用全屏黑幕盖住再揭开 —— 后者看着像元素被淡出掉再露出来。
        if (!this.fadeStarted) {
            this.openedAt = Util.getMillis();
            this.fadeStarted = true;
        }
        float appear = Mth.clamp((Util.getMillis() - this.openedAt) / (float) FADE_MS, 0.0F, 1.0F);
        // 用 ColorModulator 统一给这一帧所有绘制（背景、按钮、logo、页脚）乘上 alpha，
        // 元素整体由透明淡入到不透明。
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, appear);

        // super.render 先画背景（renderBackground）再画控件；logo 必须画在背景之后，
        // 否则会被第二次 renderBackground 盖掉 —— 之前 title 不显示就是这个原因。
        super.render(gfx, mouseX, mouseY, partialTick);

        // 标题区半透明黑底（0 → 屏幕最右），画在 logo 之下、背景之上
        gfx.fill(0, 0, this.width, LOGO_Y + this.logoH + TITLE_BAND_PAD_BOTTOM, TITLE_BAND_COLOR);

        // logo（左上，按钮列正上方）
        RenderSystem.enableBlend();
        gfx.blit(LOGO, this.panelX, LOGO_Y, this.logoW, this.logoH, 0.0F, 0.0F, LOGO_TEX_WIDTH, LOGO_TEX_HEIGHT, LOGO_TEX_WIDTH, LOGO_TEX_HEIGHT);
        RenderSystem.disableBlend();

        // footer
        Component version = Component.literal("ClassFront 1.0.0").withStyle(ChatFormatting.BOLD);
        Component copyright = Component.literal("班级前线 ClassFront © 2026").withStyle(ChatFormatting.BOLD);
        gfx.drawString(this.font, version, 4, this.height - 12, 0x90FFFFFF);
        gfx.drawString(this.font, copyright, this.width - this.font.width(copyright) - 4, this.height - 12, 0x90FFFFFF);

        // 还原 shader 颜色，别把后续界面（子界面等）也染上半透明
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** 黑色淡入遮罩是否已经消失（欢迎通知要等这一刻之后再弹，才不会跟着一起淡出来）。 */
    public boolean fadeInFinished() {
        return Util.getMillis() - this.openedAt >= FADE_MS;
    }

    @Override
    public void renderBackground(GuiGraphics gfx, int mouseX, int mouseY, float partialTick) {
        gfx.fill(0, 0, this.width, this.height, 0xFF000000);
        // cover-fit (base 854x480, scale to cover, centered)
        float scale = Math.max(this.width / (float) BG_BASE_WIDTH, this.height / (float) BG_BASE_HEIGHT);
        int dw = Mth.ceil(BG_BASE_WIDTH * scale);
        int dh = Mth.ceil(BG_BASE_HEIGHT * scale);
        int x = (this.width - dw) / 2;
        int y = (this.height - dh) / 2;
        gfx.blit(this.background, x, y, dw, dh, 0.0F, 0.0F, BG_BASE_WIDTH, BG_BASE_HEIGHT, BG_BASE_WIDTH, BG_BASE_HEIGHT);
    }

    /**
     * 主菜单背景音乐：返回本模组的 music/menu（BlockFront 的 menu.ogg）。
     * Minecraft#getSituationalMusic 优先取当前 Screen 的返回值，所以这会顶掉原版菜单音乐，
     * 且仍受「音乐」音量滑条控制、切到世界/服务器时自动切换。
     */
    @Override
    public net.minecraft.sounds.Music getBackgroundMusic() {
        return ModSounds.menuMusic();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }
}
