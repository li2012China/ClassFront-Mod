package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 客户端 → 服务端：阵营设置 GUI 点保存。 */
public record ServerboundTeamSettingsPacket(String nameA, int colorA, String nameB, int colorB)
        implements CustomPacketPayload {

    public static final int MAX_NAME = TeamSettings.MAX_NAME_LEN + 4;

    public static final Type<ServerboundTeamSettingsPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "team_settings_save"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundTeamSettingsPacket> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        buf.writeUtf(p.nameA(), MAX_NAME);
                        buf.writeInt(p.colorA());
                        buf.writeUtf(p.nameB(), MAX_NAME);
                        buf.writeInt(p.colorB());
                    },
                    buf -> new ServerboundTeamSettingsPacket(
                            buf.readUtf(MAX_NAME), buf.readInt(), buf.readUtf(MAX_NAME), buf.readInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
