package com.classfront.classfrontmod.gun.network;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.resources.ResourceLocation;

/**
 * 服务端 → 客户端（仅受害者）：被击中时告诉你这一下"从哪个方向来"。
 *
 * <p>携带的是<b>相对受害者视角的水平偏航角 relYaw</b>（0 = 正前方，正值 = 受害者右侧）
 * 与<b>俯仰角 pitch</b>（正值 = 攻击者在上方）。HUD 据此在准星周围画一个指向攻击者的箭头，
 * 让玩家瞬间知道该往哪看 / 往哪躲（参考 BlockFront 的受击方向提示）。</p>
 */
public record ClientboundDamagePacket(float relYaw, float pitch) implements CustomPacketPayload {

    public static final Type<ClientboundDamagePacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "damage_dir"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundDamagePacket> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        buf.writeFloat(p.relYaw());
                        buf.writeFloat(p.pitch());
                    },
                    buf -> new ClientboundDamagePacket(buf.readFloat(), buf.readFloat()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public void write(FriendlyByteBuf buf) {
        STREAM_CODEC.encode(buf, this);
    }
}
