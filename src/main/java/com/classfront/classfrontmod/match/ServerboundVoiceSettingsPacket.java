package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端 → 服务端：GUI 里点「保存」，请求修改当前存档的语音设置。
 * 服务端校验后落盘到存档目录并广播给所有玩家。
 */
public record ServerboundVoiceSettingsPacket(
        String voicePackA, String rallyAudioA, String rallySubtitleA,
        String voicePackB, String rallyAudioB, String rallySubtitleB,
        float voiceVolume, float rallyVolume) implements CustomPacketPayload {

    public static final Type<ServerboundVoiceSettingsPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "voice_settings_save"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundVoiceSettingsPacket> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        buf.writeUtf(p.voicePackA(), 32);
                        buf.writeUtf(p.rallyAudioA(), 32);
                        buf.writeUtf(p.rallySubtitleA(), VoiceSettings.MAX_SUBTITLE_LEN + 8);
                        buf.writeUtf(p.voicePackB(), 32);
                        buf.writeUtf(p.rallyAudioB(), 32);
                        buf.writeUtf(p.rallySubtitleB(), VoiceSettings.MAX_SUBTITLE_LEN + 8);
                        buf.writeFloat(p.voiceVolume());
                        buf.writeFloat(p.rallyVolume());
                    },
                    buf -> new ServerboundVoiceSettingsPacket(
                            buf.readUtf(32), buf.readUtf(32), buf.readUtf(VoiceSettings.MAX_SUBTITLE_LEN + 8),
                            buf.readUtf(32), buf.readUtf(32), buf.readUtf(VoiceSettings.MAX_SUBTITLE_LEN + 8),
                            buf.readFloat(), buf.readFloat()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
