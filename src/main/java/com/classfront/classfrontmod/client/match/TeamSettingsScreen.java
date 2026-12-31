package com.classfront.classfrontmod.client.match;

import com.classfront.classfrontmod.match.TeamSettings;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * 阵营名称 / 颜色设置界面（只能由 OP ≥ 3 的 {@code /classfront teams} 打开）。
 *
 * <p>两列分别编辑阵营 A / 阵营 B：显示名（留空 = 使用本地化默认名）+ RGB 三滑条 + 实时预览。
 * 点「保存」后写入当前存档 {@code classfrontmod/team_settings.json} 并广播给所有玩家。</p>
 */
@OnlyIn(Dist.CLIENT)
public class TeamSettingsScreen extends Screen {

    private final String initNameA = TeamSettingsClient.nameA();
    private final String initNameB = TeamSettingsClient.nameB();
    private int colorA;
    private int colorB;
    private String status = "";

    private EditBox nameBoxA;
    private EditBox nameBoxB;
    private int colW;
    private int leftX;
    private int rightX;

    public TeamSettingsScreen() {
        super(Component.translatable("gui.classfrontmod.team.title"));
        this.colorA = TeamSettingsClient.colorA();
        this.colorB = TeamSettingsClient.colorB();
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        this.colW = Math.min(220, Math.max(130, (this.width - 36) / 2));
        this.leftX = cx - 6 - this.colW;
        this.rightX = cx + 6;

        // ---- 阵营 A ----
        this.nameBoxA = new EditBox(this.font, this.leftX, 44, this.colW, 20,
                Component.translatable("gui.classfrontmod.team.name"));
        this.nameBoxA.setMaxLength(TeamSettings.MAX_NAME_LEN);
        this.nameBoxA.setValue(this.initNameA);
        this.nameBoxA.setHint(Component.translatable("classfrontmod.match.team.teama"));
        this.addRenderableWidget(this.nameBoxA);
        addColorSliders(this.leftX, 0, true);

        // ---- 阵营 B ----
        this.nameBoxB = new EditBox(this.font, this.rightX, 44, this.colW, 20,
                Component.translatable("gui.classfrontmod.team.name"));
        this.nameBoxB.setMaxLength(TeamSettings.MAX_NAME_LEN);
        this.nameBoxB.setValue(this.initNameB);
        this.nameBoxB.setHint(Component.translatable("classfrontmod.match.team.teamb"));
        this.addRenderableWidget(this.nameBoxB);
        addColorSliders(this.rightX, 1, false);

        int bw = Math.min(100, Math.max(70, (this.width - 40) / 2));
        this.addRenderableWidget(Button.builder(Component.translatable("gui.classfrontmod.voice.save"), btn -> {
                    TeamSettingsClient.save(this.nameBoxA.getValue(), this.colorA,
                            this.nameBoxB.getValue(), this.colorB);
                    this.status = Component.translatable("gui.classfrontmod.voice.saved").getString();
                })
                .bounds(cx - bw - 4, 166, bw, 20).build());
        this.addRenderableWidget(Button.builder(Component.translatable("gui.done"), btn -> this.onClose())
                .bounds(cx + 4, 166, bw, 20).build());
    }

    private void addColorSliders(int x, int team, boolean isA) {
        int y = 72;
        for (int ch = 0; ch < 3; ch++) {
            final int channel = ch;
            this.addRenderableWidget(new ChannelSlider(x, y, this.colW, 20, channel, getChannel(isA, channel), v -> {
                if (isA) {
                    this.colorA = setChannel(this.colorA, channel, v);
                } else {
                    this.colorB = setChannel(this.colorB, channel, v);
                }
            }));
            y += 22;
        }
    }

    private int getChannel(boolean isA, int ch) {
        int c = isA ? this.colorA : this.colorB;
        return switch (ch) {
            case 0 -> (c >> 16) & 0xFF;
            case 1 -> (c >> 8) & 0xFF;
            default -> c & 0xFF;
        };
    }

    private static int setChannel(int color, int ch, int value) {
        int v = Mth.clamp(value, 0, 255);
        return switch (ch) {
            case 0 -> (v << 16) | (color & 0x00FFFF);
            case 1 -> (color & 0xFF00FF) | (v << 8);
            default -> (color & 0xFFFF00) | v;
        };
    }

    @Override
    public void render(GuiGraphics gfx, int mouseX, int mouseY, float partialTick) {
        // 注意：1.21.1 的 super.render() 内部会先调一次 renderBackground()（菜单背景 + 世界模糊）。
        // 不能自己先调 renderBackground() 再在 super.render() 前画文字：第二次背景会把刚画的
        // 文字/色块一起模糊掉（文字发虚、像压在背景后面）。所以先 super.render() 再画自定义内容。
        super.render(gfx, mouseX, mouseY, partialTick);
        int cx = this.width / 2;
        gfx.drawCenteredString(this.font, this.title, cx, 14, 0xFFFFFFFF);
        gfx.drawCenteredString(this.font, Component.translatable("gui.classfrontmod.team.section.a"),
                this.leftX + this.colW / 2, 30, 0xFFFFD27F);
        gfx.drawCenteredString(this.font, Component.translatable("gui.classfrontmod.team.section.b"),
                this.rightX + this.colW / 2, 30, 0xFFFFD27F);
        // 预览色块
        drawSwatch(gfx, this.leftX, 144, this.colW, this.colorA);
        drawSwatch(gfx, this.rightX, 144, this.colW, this.colorB);
        if (!this.status.isEmpty()) {
            gfx.drawCenteredString(this.font, this.status, cx, 192, 0xFF7CFF8A);
        }
        gfx.drawCenteredString(this.font, Component.translatable("gui.classfrontmod.team.note"),
                cx, 208, 0xFF9AA0A6);
        gfx.drawCenteredString(this.font, Component.translatable("gui.classfrontmod.voice.note.file.team"),
                cx, this.height - 12, 0xFF808080);
    }

    private void drawSwatch(GuiGraphics gfx, int x, int y, int w, int rgb) {
        int fill = 0xFF000000 | rgb;
        gfx.fill(x - 1, y - 1, x + w + 1, y + 15, 0xFF000000);
        gfx.fill(x, y, x + w, y + 14, fill);
        String hex = String.format("#%06X", rgb & 0xFFFFFF);
        int lum = (((rgb >> 16) & 0xFF) * 299 + ((rgb >> 8) & 0xFF) * 587 + (rgb & 0xFF) * 114) / 1000;
        int textColor = lum > 140 ? 0xFF202020 : 0xFFFFFFFF;
        gfx.drawCenteredString(this.font, hex, x + w / 2, y + 3, textColor);
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }

    /** RGB 单通道滑条 0..255。 */
    private static final class ChannelSlider extends AbstractSliderButton {
        private final int channel;
        private final java.util.function.IntConsumer setter;

        ChannelSlider(int x, int y, int w, int h, int channel, int current, java.util.function.IntConsumer setter) {
            super(x, y, w, h, Component.empty(), Mth.clamp(current / 255.0F, 0.0F, 1.0F));
            this.channel = channel;
            this.setter = setter;
            this.updateMessage();
        }

        @Override
        protected void updateMessage() {
            int v = Math.round((float) (this.value * 255.0F));
            this.setMessage(Component.literal("RGB".substring(this.channel, this.channel + 1)).append(": " + v));
        }

        @Override
        protected void applyValue() {
            this.setter.accept(Math.round((float) (this.value * 255.0F)));
            this.updateMessage();
        }
    }
}
