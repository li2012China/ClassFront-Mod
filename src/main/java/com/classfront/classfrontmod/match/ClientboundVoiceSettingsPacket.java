package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 服务端 → 客户端：同步「当前存档的语音设置」（登录时、被其他人修改后广播）。
 */
public record ClientboundVoiceSettingsPacket(
        String voicePackA, String rallyAudioA, String rallySubtitleA,
        String voicePackB, String rallyAudioB, String rallySubtitleB,
        float voiceVolume, float rallyVolume) implements CustomPacketPayload {

    public static final Type<ClientboundVoiceSettingsPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "voice_settings"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundVoiceSettingsPacket> STREAM_CODEC =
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
                    buf -> new ClientboundVoiceSettingsPacket(
                            buf.readUtf(32), buf.readUtf(32), buf.readUtf(VoiceSettings.MAX_SUBTITLE_LEN + 8),
                            buf.readUtf(32), buf.readUtf(32), buf.readUtf(VoiceSettings.MAX_SUBTITLE_LEN + 8),
                            buf.readFloat(), buf.readFloat()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
