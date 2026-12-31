package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 服务端 → 客户端：准备阶段播一条战前动员语音 + 屏幕中下方字幕。
 *
 * @param audioKey      见 {@link RallyAudio#key()}
 * @param subtitle      字幕文本；空串表示使用客户端本地化的默认字幕
 * @param durationTicks 字幕持续 tick（≈ 音频时长）
 */
public record ClientboundRallyPacket(String audioKey, String subtitle, int durationTicks)
        implements CustomPacketPayload {

    public static final Type<ClientboundRallyPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "rally"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundRallyPacket> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        buf.writeUtf(p.audioKey(), 32);
                        buf.writeUtf(p.subtitle(), VoiceSettings.MAX_SUBTITLE_LEN + 8);
                        buf.writeVarInt(p.durationTicks());
                    },
                    buf -> new ClientboundRallyPacket(buf.readUtf(32),
                            buf.readUtf(VoiceSettings.MAX_SUBTITLE_LEN + 8), buf.readVarInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
