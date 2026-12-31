package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import org.jetbrains.annotations.NotNull;

/**
 * 服务端 → 客户端：让某个实体播一段「跟随实体 / 静态坐标」的音效（BlockFront 的
 * {@code EntitySoundPacket}）。用来播 AI 的语音、惨叫、战吼。
 *
 * <p><b>参数顺序务必是 pitch 在前、volume 在后</b>（照 BF 的 {@code wM}），搞反会导致音高被当音量。</p>
 *
 * <p>flags 位：{@code 1} 播前掐掉上一条（防叠音）、{@code 2} 实体死亡/移除后不停止（惨叫用）、
 * {@code 4} 距玩家 ≥16 格时改用静态坐标音效。</p>
 */
public record EntitySoundPacket(
        ResourceLocation soundId,
        SoundSource source,
        int entityId,
        float pitch,
        float volume,
        int flags
) implements CustomPacketPayload {

    /**
     * 按当前存档的语音资源包设置路由阵营语音事件（默认/英/美/关闭），见
     * {@link com.classfront.classfrontmod.match.voices.VoiceRouter}。
     */
    public EntitySoundPacket {
        soundId = com.classfront.classfrontmod.match.voices.VoiceRouter.route(soundId);
    }

    public static final ResourceLocation TYPE_ID =
            ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "entity_sound");
    public static final Type<EntitySoundPacket> TYPE = new Type<>(TYPE_ID);

    public static final StreamCodec<FriendlyByteBuf, EntitySoundPacket> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        buf.writeResourceLocation(p.soundId);
                        buf.writeByte(p.source.ordinal());
                        buf.writeInt(p.entityId);
                        buf.writeFloat(p.pitch);
                        buf.writeFloat(p.volume);
                        buf.writeInt(p.flags);
                    },
                    buf -> new EntitySoundPacket(
                            buf.readResourceLocation(),
                            decodeSource(buf.readByte()),
                            buf.readInt(),
                            buf.readFloat(),
                            buf.readFloat(),
                            buf.readInt()));

    @Override
    public @NotNull Type<EntitySoundPacket> type() {
        return TYPE;
    }

    public boolean cutPrevious() {
        return (flags & 1) != 0;
    }

    public boolean persistAfterDeath() {
        return (flags & 2) != 0;
    }

    public boolean allowFar() {
        return (flags & 4) != 0;
    }

    private static SoundSource decodeSource(byte ordinal) {
        SoundSource[] values = SoundSource.values();
        int o = ordinal & 0xFF;
        return (o >= 0 && o < values.length) ? values[o] : SoundSource.HOSTILE;
    }
}
