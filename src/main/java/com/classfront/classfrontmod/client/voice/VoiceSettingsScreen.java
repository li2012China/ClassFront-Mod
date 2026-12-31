package com.classfront.classfrontmod.client.voice;

import com.classfront.classfrontmod.match.MatchTeam;
import com.classfront.classfrontmod.match.RallyAudio;
import com.classfront.classfrontmod.match.VoiceSettings;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;

/**
 * 每存档语音设置 + 语音/动员音量调节界面。
 *
 * <p><b>只能由 OP（等级 &gt; 2）执行 {@code /classfront voice} 打开</b>。</p>
 *
 * <p>左右两列分别是阵营 A / 阵营 B 的独立配置：AI 语音资源包、战前动员音频（可试听）、战前动员字幕。
 * 底部两条滑条调节本模组自己的「语音音量」「动员音量」（0% ~ 150%），拖动即生效，
 * 点「保存」后随语音设置一起写入当前存档的 {@code classfrontmod/voice_settings.json}。</p>
 */
@OnlyIn(Dist.CLIENT)
public class VoiceSettingsScreen extends Screen {

    private static final int ROW_PACK = 44;
    private static final int ROW_RALLY = 68;
    private static final int ROW_SUBTITLE = 92;

    private final String packAInit = VoiceSettingsClient.voicePackA();
    private final String rallyAInit = VoiceSettingsClient.rallyAudioA();
    private final String packBInit = VoiceSettingsClient.voicePackB();
    private final String rallyBInit = VoiceSettingsClient.rallyAudioB();

    private String packA;
    private String rallyA;
    private String packB;
    private String rallyB;
    private float voiceVol;
    private float rallyVol;
    private String status = "";

    private EditBox subtitleBoxA;
    private EditBox subtitleBoxB;

    private int colW;
    private int leftX;
    private int rightX;

    public VoiceSettingsScreen() {
        super(Component.translatable("gui.classfrontmod.voice.title"));
        this.packA = this.packAInit;
        this.rallyA = this.rallyAInit;
        this.packB = this.packBInit;
        this.rallyB = this.rallyBInit;
        this.voiceVol = VoiceSettingsClient.voiceVolume();
        this.rallyVol = VoiceSettingsClient.rallyVolume();
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        this.colW = Math.min(220, Math.max(130, (this.width - 36) / 2));
        this.leftX = cx - 6 - this.colW;
        this.rightX = cx + 6;

        // ---------------- 阵营 A 列 ----------------
        this.packA = ensurePack(this.packA);
        CycleButton<String> packBtnA = CycleButton.<String>builder(VoiceSettingsScreen::packLabel)
                .withValues(VoiceSettingsClient.packOptions())
                .withInitialValue(this.packA)
                .create(this.leftX, ROW_PACK, this.colW, 20, Component.empty(), (btn, value) -> this.packA = value);
        this.addRenderableWidget(packBtnA);

        this.rallyA = ensureRally(this.rallyA);
        CycleButton<String> rallyBtnA = CycleButton.<String>builder(VoiceSettingsScreen::rallyLabel)
                .withValues(rallyValues())
                .withInitialValue(this.rallyA)
                .create(this.leftX, ROW_RALLY, this.colW - 52, 20, Component.empty(), (btn, value) -> {
                    String oldDefault = defaultSubtitle(this.rallyA);
                    this.rallyA = value;
                    String cur = this.subtitleBoxA.getValue();
                    if (cur.isBlank() || cur.equals(oldDefault)) {
                        this.subtitleBoxA.setValue(defaultSubtitle(value));
                    }
                });
        this.addRenderableWidget(rallyBtnA);
        this.addRenderableWidget(Button.builder(Component.translatable("gui.classfrontmod.voice.preview"),
                        btn -> RallyClientState.preview(this.rallyA))
                .bounds(this.leftX + this.colW - 50, ROW_RALLY, 50, 20).build());

        this.subtitleBoxA = new EditBox(this.font, this.leftX, ROW_SUBTITLE, this.colW, 20,
                Component.translatable("gui.classfrontmod.voice.subtitle"));
        this.subtitleBoxA.setMaxLength(VoiceSettings.MAX_SUBTITLE_LEN);
        this.subtitleBoxA.setValue(VoiceSettingsClient.rallySubtitleA());
        this.subtitleBoxA.setHint(Component.translatable("gui.classfrontmod.voice.subtitle.hint"));
        this.addRenderableWidget(this.subtitleBoxA);

        // ---------------- 阵营 B 列 ----------------
        this.packB = ensurePack(this.packB);
        CycleButton<String> packBtnB = CycleButton.<String>builder(VoiceSettingsScreen::packLabel)
                .withValues(VoiceSettingsClient.packOptions())
                .withInitialValue(this.packB)
                .create(this.rightX, ROW_PACK, this.colW, 20, Component.empty(), (btn, value) -> this.packB = value);
        this.addRenderableWidget(packBtnB);

        this.rallyB = ensureRally(this.rallyB);
        CycleButton<String> rallyBtnB = CycleButton.<String>builder(VoiceSettingsScreen::rallyLabel)
                .withValues(rallyValues())
                .withInitialValue(this.rallyB)
                .create(this.rightX, ROW_RALLY, this.colW - 52, 20, Component.empty(), (btn, value) -> {
                    String oldDefault = defaultSubtitle(this.rallyB);
                    this.rallyB = value;
                    String cur = this.subtitleBoxB.getValue();
                    if (cur.isBlank() || cur.equals(oldDefault)) {
                        this.subtitleBoxB.setValue(defaultSubtitle(value));
                    }
                });
        this.addRenderableWidget(rallyBtnB);
        this.addRenderableWidget(Button.builder(Component.translatable("gui.classfrontmod.voice.preview"),
                        btn -> RallyClientState.preview(this.rallyB))
                .bounds(this.rightX + this.colW - 50, ROW_RALLY, 50, 20).build());

        this.subtitleBoxB = new EditBox(this.font, this.rightX, ROW_SUBTITLE, this.colW, 20,
                Component.translatable("gui.classfrontmod.voice.subtitle"));
        this.subtitleBoxB.setMaxLength(VoiceSettings.MAX_SUBTITLE_LEN);
        this.subtitleBoxB.setValue(VoiceSettingsClient.rallySubtitleB());
        this.subtitleBoxB.setHint(Component.translatable("gui.classfrontmod.voice.subtitle.hint"));
        this.addRenderableWidget(this.subtitleBoxB);

        // ---------------- 音量（本模组独立缩放 0% ~ 150%） ----------------
        int sliderW = Math.min(170, Math.max(80, (this.width - 50) / 2));
        this.addRenderableWidget(new VolumeSlider(cx - sliderW - 5, 142, sliderW, 20,
                "gui.classfrontmod.voice.volume.voice", this.voiceVol,
                v -> {
                    this.voiceVol = (float) v;
                    VoiceSettingsClient.setVolumes(this.voiceVol, this.rallyVol);
                }));
        this.addRenderableWidget(new VolumeSlider(cx + 5, 142, sliderW, 20,
                "gui.classfrontmod.voice.volume.rally", this.rallyVol,
                v -> {
                    this.rallyVol = (float) v;
                    VoiceSettingsClient.setVolumes(this.voiceVol, this.rallyVol);
                }));

        // ---------------- 保存 / 关闭 ----------------
        int bw = Math.min(100, Math.max(70, (this.width - 40) / 2));
        this.addRenderableWidget(Button.builder(Component.translatable("gui.classfrontmod.voice.save"), btn -> {
                    VoiceSettingsClient.save(this.packA, this.rallyA, this.subtitleBoxA.getValue(),
                            this.packB, this.rallyB, this.subtitleBoxB.getValue(),
                            this.voiceVol, this.rallyVol);
                    this.status = Component.translatable("gui.classfrontmod.voice.saved").getString();
                })
                .bounds(cx - bw - 4, 176, bw, 20).build());
        this.addRenderableWidget(Button.builder(Component.translatable("gui.done"), btn -> this.onClose())
                .bounds(cx + 4, 176, bw, 20).build());
    }

    private static String ensurePack(String pack) {
        return VoiceSettingsClient.packOptions().contains(pack) ? pack : VoiceSettings.PACK_DEFAULT;
    }

    private static String ensureRally(String key) {
        for (RallyAudio a : RallyAudio.options()) {
            if (a.key().equals(key)) {
                return key;
            }
        }
        return RallyAudio.STUDENT1.key();
    }

    private static List<String> rallyValues() {
        List<String> audios = new ArrayList<>();
        for (RallyAudio a : RallyAudio.options()) {
            audios.add(a.key());
        }
        return audios;
    }

    private static Component packLabel(String value) {
        return Component.translatable("gui.classfrontmod.voice.pack")
                .append(": ")
                .append(Component.translatable("gui.classfrontmod.voice.pack." + value));
    }

    private static Component rallyLabel(String value) {
        return Component.translatable("gui.classfrontmod.voice.rally")
                .append(": ")
                .append(Component.translatable(RallyAudio.byKey(value).nameKey()));
    }

    private static String defaultSubtitle(String key) {
        RallyAudio audio = RallyAudio.byKey(key);
        if (!audio.enabled()) {
            return "";
        }
        return Component.translatable(audio.defaultSubtitleKey()).getString();
    }

    @Override
    public void onClose() {
        super.onClose();
    }

    @Override
    public void render(GuiGraphics gfx, int mouseX, int mouseY, float partialTick) {
        // 先 super.render()（内部自会调一次 renderBackground：菜单背景 + 模糊），再画标题/提示文字；
        // 若在 super.render() 前画，会被第二次 renderBackground 再模糊一次导致文字发虚。
        super.render(gfx, mouseX, mouseY, partialTick);
        int cx = this.width / 2;
        gfx.drawCenteredString(this.font, this.title, cx, 12, 0xFFFFFFFF);
        // 两列标题：显示当前阵营名 + 阵营色
        drawTeamHeader(gfx, MatchTeam.teamA(), this.leftX + this.colW / 2);
        drawTeamHeader(gfx, MatchTeam.teamB(), this.rightX + this.colW / 2);
        // 字幕提示
        gfx.drawCenteredString(this.font, Component.translatable("gui.classfrontmod.voice.note.subtitle.short"),
                this.leftX + this.colW / 2, 116, 0xFF9AA0A6);
        gfx.drawCenteredString(this.font, Component.translatable("gui.classfrontmod.voice.note.subtitle.short"),
                this.rightX + this.colW / 2, 116, 0xFF9AA0A6);
        // 音量段
        gfx.drawCenteredString(this.font, Component.translatable("gui.classfrontmod.voice.section.volume"),
                cx, 128, 0xFF8FD3FF);
        if (!this.status.isEmpty()) {
            gfx.drawCenteredString(this.font, this.status, cx, 202, 0xFF7CFF8A);
        }
        gfx.drawCenteredString(this.font, Component.translatable("gui.classfrontmod.voice.note.file"),
                cx, this.height - 12, 0xFF808080);
    }

    private void drawTeamHeader(GuiGraphics gfx, MatchTeam team, int centerX) {
        Component name = team.display();
        int color = 0xFF000000 | team.getTextColor();
        gfx.drawCenteredString(this.font, name, centerX, 28, color);
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }

    /** 音量滑条：0% ~ 150%，拖动立即写入客户端音量（关闭/保存时随语言设置落盘）。 */
    private static final class VolumeSlider extends AbstractSliderButton {
        private final String labelKey;
        private final DoubleConsumer setter;

        VolumeSlider(int x, int y, int width, int height, String labelKey, float current, DoubleConsumer setter) {
            super(x, y, width, height, Component.empty(),
                    Mth.clamp(current / VoiceSettings.MAX_VOLUME, 0.0F, 1.0F));
            this.labelKey = labelKey;
            this.setter = setter;
            this.updateMessage();
        }

        @Override
        protected void updateMessage() {
            int pct = Math.round((float) (this.value * VoiceSettings.MAX_VOLUME) * 100.0F);
            this.setMessage(Component.translatable(this.labelKey).append(": " + pct + "%"));
        }

        @Override
        protected void applyValue() {
            this.setter.accept(this.value * VoiceSettings.MAX_VOLUME);
            this.updateMessage();
        }
    }
}
