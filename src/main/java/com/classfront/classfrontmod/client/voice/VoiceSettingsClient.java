package com.classfront.classfrontmod.client.voice;

import com.classfront.classfrontmod.match.ClientboundVoiceSettingsPacket;
import com.classfront.classfrontmod.match.ServerboundVoiceSettingsPacket;
import com.classfront.classfrontmod.match.VoiceSettings;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;

/**
 * 客户端保存的「当前存档语音设置」副本（由服务端在登录 / 修改后同步）。
 */
@OnlyIn(Dist.CLIENT)
public final class VoiceSettingsClient {

    private static String voicePackA = VoiceSettings.PACK_DEFAULT;
    private static String rallyAudioA = VoiceSettings.DEFAULT.rallyAudioA();
    private static String rallySubtitleA = "";
    private static String voicePackB = VoiceSettings.PACK_DEFAULT;
    private static String rallyAudioB = VoiceSettings.DEFAULT.rallyAudioB();
    private static String rallySubtitleB = "";
    private static float voiceVolume = 1.0F;
    private static float rallyVolume = 1.0F;

    private VoiceSettingsClient() {
    }

    public static void onPacket(ClientboundVoiceSettingsPacket p) {
        voicePackA = p.voicePackA();
        rallyAudioA = p.rallyAudioA();
        rallySubtitleA = p.rallySubtitleA();
        voicePackB = p.voicePackB();
        rallyAudioB = p.rallyAudioB();
        rallySubtitleB = p.rallySubtitleB();
        voiceVolume = VoiceSettings.sanitizeVolume(p.voiceVolume());
        rallyVolume = VoiceSettings.sanitizeVolume(p.rallyVolume());
    }

    public static String voicePackA() {
        return voicePackA;
    }

    public static String rallyAudioA() {
        return rallyAudioA;
    }

    public static String rallySubtitleA() {
        return rallySubtitleA;
    }

    public static String voicePackB() {
        return voicePackB;
    }

    public static String rallyAudioB() {
        return rallyAudioB;
    }

    public static String rallySubtitleB() {
        return rallySubtitleB;
    }

    public static float voiceVolume() {
        return voiceVolume;
    }

    public static float rallyVolume() {
        return rallyVolume;
    }

    /** 滑条拖动时立即生效（本地），点保存后才会写进存档。 */
    public static void setVolumes(float voice, float rally) {
        voiceVolume = VoiceSettings.sanitizeVolume(voice);
        rallyVolume = VoiceSettings.sanitizeVolume(rally);
    }

    public static List<String> packOptions() {
        return List.of(VoiceSettings.PACK_DEFAULT, VoiceSettings.PACK_GB, VoiceSettings.PACK_US, VoiceSettings.PACK_OFF);
    }

    /** 请求保存到服务端（服务端校验、写进存档文件夹、广播回所有玩家）。 */
    public static void save(String packA, String audioA, String subtitleA,
                            String packB, String audioB, String subtitleB,
                            float voiceVol, float rallyVol) {
        VoiceSettings s = new VoiceSettings(packA, audioA, subtitleA,
                packB, audioB, subtitleB, voiceVol, rallyVol).sanitized();
        voicePackA = s.voicePackA();
        rallyAudioA = s.rallyAudioA();
        rallySubtitleA = s.rallySubtitleA();
        voicePackB = s.voicePackB();
        rallyAudioB = s.rallyAudioB();
        rallySubtitleB = s.rallySubtitleB();
        voiceVolume = s.voiceVolume();
        rallyVolume = s.rallyVolume();
        PacketDistributor.sendToServer(new ServerboundVoiceSettingsPacket(
                s.voicePackA(), s.rallyAudioA(), s.rallySubtitleA(),
                s.voicePackB(), s.rallyAudioB(), s.rallySubtitleB(),
                s.voiceVolume(), s.rallyVolume()));
    }

    /** 退出存档时清空本地副本（下次登录由服务端重新同步）。 */
    public static void reset() {
        voicePackA = VoiceSettings.PACK_DEFAULT;
        rallyAudioA = VoiceSettings.DEFAULT.rallyAudioA();
        rallySubtitleA = "";
        voicePackB = VoiceSettings.PACK_DEFAULT;
        rallyAudioB = VoiceSettings.DEFAULT.rallyAudioB();
        rallySubtitleB = "";
        voiceVolume = 1.0F;
        rallyVolume = 1.0F;
    }

    /** 本地预览用：当前客户端有没有玩家（没在世界里就别播）。 */
    public static boolean canPreview() {
        return Minecraft.getInstance().level != null && Minecraft.getInstance().player != null;
    }

    /** 打开语音设置界面（由服务端 {@code /classfront voice} 下发的包触发）。 */
    public static void openScreen() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof VoiceSettingsScreen) {
            return;
        }
        mc.setScreen(new VoiceSettingsScreen());
    }
}
