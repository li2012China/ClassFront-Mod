package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 服务端 → 客户端：同步当前存档的阵营名称与颜色。 */
public record ClientboundTeamSettingsPacket(String nameA, int colorA, String nameB, int colorB)
        implements CustomPacketPayload {

    public static final int MAX_NAME = TeamSettings.MAX_NAME_LEN + 4;

    public static final Type<ClientboundTeamSettingsPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "team_settings"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundTeamSettingsPacket> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        buf.writeUtf(p.nameA(), MAX_NAME);
                        buf.writeInt(p.colorA());
                        buf.writeUtf(p.nameB(), MAX_NAME);
                        buf.writeInt(p.colorB());
                    },
                    buf -> new ClientboundTeamSettingsPacket(
                            buf.readUtf(MAX_NAME), buf.readInt(), buf.readUtf(MAX_NAME), buf.readInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
