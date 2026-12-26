package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

/**
 * 服务端 → 客户端 的对局「事件」包：占领/失守/防守成功的通知，以及居中横幅。
 *
 * <p>文案一律由客户端本地化：包里只传「哪个键」和「哪个队的名字」，
 * 免得服务端的语言设置决定了所有人的显示语言。</p>
 *
 * @param event    见 {@code EVENT_*} 常量
 * @param teamName 队伍 id（{@code "TeamA"} / {@code "TeamB"}），可为空串
 * @param text     占领点名字母（CAPTURED/LOST）或语言键（BANNER）
 * @param ticks    横幅持续 tick（0 = 用默认值）
 */
public record ClientboundMatchEventPacket(byte event, @NotNull String teamName, @NotNull String text,
                                          int ticks) implements CustomPacketPayload {

    public static final byte EVENT_CAPTURED = 0;
    public static final byte EVENT_LOST = 1;
    public static final byte EVENT_DEFENDED = 2;
    public static final byte EVENT_BANNER = 3;
    public static final byte EVENT_HEADSHOT = 4;
    /** 普通击杀（HUD 弹出提示「击杀 +1」）。 */
    public static final byte EVENT_KILL = 5;
    /** 助攻（HUD 弹出提示「助攻 +1」）。 */
    public static final byte EVENT_ASSIST = 6;

    public static final Type<ClientboundMatchEventPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "match_event"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundMatchEventPacket> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        buf.writeByte(p.event());
                        buf.writeUtf(p.teamName());
                        buf.writeUtf(p.text());
                        buf.writeVarInt(p.ticks());
                    },
                    buf -> new ClientboundMatchEventPacket(buf.readByte(), buf.readUtf(), buf.readUtf(), buf.readVarInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
