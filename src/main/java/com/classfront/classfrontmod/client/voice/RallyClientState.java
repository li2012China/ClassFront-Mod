package com.classfront.classfrontmod.client.voice;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.match.ClientboundRallyPacket;
import com.classfront.classfrontmod.match.RallyAudio;
import com.classfront.classfrontmod.match.VoiceSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;

/**
 * 准备阶段战前动员语音 / 字幕的客户端状态。
 *
 * <p>字幕<b>持续到音频真正播完</b>（用 {@code SoundManager.isActive} 跟踪播放中的
 * {@link SoundInstance}），播完后再淡出；音频事件缺失时退回服务端给的时长。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class RallyClientState {

    private static final int FADE_IN = 10;
    private static final int FADE_OUT = 10;

    private static boolean running = false;
    private static String audioKey = RallyAudio.NONE.key();
    private static String subtitle = "";
    /** 音频事件缺失时的兜底时长（tick）。 */
    private static int fallbackTicks;
    private static int ageTicks;
    private static int fadeTicks;
    @Nullable
    private static SoundInstance sound;
    @Nullable
    private static SoundInstance previewSound;

    private RallyClientState() {
    }

    public static void onPacket(ClientboundRallyPacket p) {
        Minecraft mc = Minecraft.getInstance();
        stopCurrent(mc);
        audioKey = p.audioKey();
        subtitle = p.subtitle() == null ? "" : p.subtitle();
        fallbackTicks = Math.max(20, p.durationTicks());
        ageTicks = 0;
        fadeTicks = 0;
        sound = playSound(mc, audioKey);
        running = true;
    }

    /** 每客户端 tick 调用一次（跟踪音频播放 + 淡出）。 */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (previewSound != null && !mc.getSoundManager().isActive(previewSound)) {
            previewSound = null;
        }
        if (!running) {
            return;
        }
        if (!RallyAudio.byKey(audioKey).enabled()) {
            reset();
            return;
        }
        ageTicks++;
        if (fadeTicks > 0) {
            fadeTicks--;
            if (fadeTicks <= 0) {
                clearState();
            }
            return;
        }
        boolean still;
        if (sound != null) {
            // 刚开始的 2 tick 内声音可能还没进入 SoundEngine 的活动表，先当作在播
            still = ageTicks <= 2 || mc.getSoundManager().isActive(sound);
        } else {
            still = ageTicks < fallbackTicks;
        }
        if (!still) {
            fadeTicks = FADE_OUT;
        }
    }

    public static void reset() {
        stopCurrent(Minecraft.getInstance());
        if (previewSound != null) {
            Minecraft.getInstance().getSoundManager().stop(previewSound);
            previewSound = null;
        }
        clearState();
    }

    private static void clearState() {
        running = false;
        fadeTicks = 0;
        ageTicks = 0;
        sound = null;
        audioKey = RallyAudio.NONE.key();
        subtitle = "";
    }

    private static void stopCurrent(Minecraft mc) {
        if (sound != null) {
            try {
                mc.getSoundManager().stop(sound);
            } catch (Throwable ignored) {
            }
            sound = null;
        }
    }

    public static boolean active() {
        return running && RallyAudio.byKey(audioKey).enabled();
    }

    /** 淡入淡出透明度 0..1。 */
    public static float alpha() {
        if (!running) {
            return 0.0F;
        }
        float in = Mth.clamp(ageTicks / (float) FADE_IN, 0.0F, 1.0F);
        float out = fadeTicks > 0 ? Mth.clamp(fadeTicks / (float) FADE_OUT, 0.0F, 1.0F) : 1.0F;
        return Math.min(in, out);
    }

    @Nullable
    public static Component text() {
        RallyAudio audio = RallyAudio.byKey(audioKey);
        if (!audio.enabled()) {
            return null;
        }
        if (subtitle == null || subtitle.isBlank()) {
            return Component.translatable(audio.defaultSubtitleKey());
        }
        return Component.literal(subtitle);
    }

    /** GUI 里的「试听」：本地直接播（仅客户端，不影响服务端与字幕状态）。 */
    public static void preview(String key) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        if (previewSound != null) {
            mc.getSoundManager().stop(previewSound);
            previewSound = null;
        }
        previewSound = playSound(mc, key);
    }

    @Nullable
    private static SoundInstance playSound(Minecraft mc, String key) {
        RallyAudio audio = RallyAudio.byKey(key);
        if (!audio.enabled()) {
            return null;
        }
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, audio.soundPath());
        SoundEvent event = BuiltInRegistries.SOUND_EVENT.get(id);
        if (event == null) {
            return null;
        }
        float volume = VoiceSettingsClient.rallyVolume();
        if (volume <= 0.01F) {
            // 静音时声音引擎不会建立活动实例；返回 null 让字幕按音频时长兜底显示
            return null;
        }
        volume = Mth.clamp(volume, 0.0F, VoiceSettings.MAX_VOLUME);
        // 非定位（Attenuation.NONE + relative）按 VOICE 分类播放，音量由本模组「动员音量」缩放
        SimpleSoundInstance inst = new SimpleSoundInstance(
                event.getLocation(), SoundSource.VOICE, volume, 1.0F,
                SoundInstance.createUnseededRandom(), false, 0,
                SoundInstance.Attenuation.NONE, 0.0D, 0.0D, 0.0D, true);
        mc.getSoundManager().play(inst);
        return inst;
    }
}
