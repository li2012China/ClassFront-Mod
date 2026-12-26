package com.classfront.classfrontmod.client.corpse;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

/**
 * 服务端 → 客户端的死亡参数包。
 *
 * <p>整个包只有 4 字节 + 3 个浮点 —— 服务端<b>不</b>发送任何物理状态，更不参与模拟。
 * 每个客户端收到后独立地为自己生成布娃娃。</p>
 *
 * @param entityId 死亡实体的网络 id（收包时用它在该客户端世界里查实体）
 * @param setup    死亡参数
 */
public record ClientboundRagdollPacket(int entityId, @NotNull RagdollSetup setup) implements CustomPacketPayload {
    public static final Type<ClientboundRagdollPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "ragdoll"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundRagdollPacket> STREAM_CODEC = StreamCodec.composite(
            net.minecraft.network.codec.ByteBufCodecs.VAR_INT, ClientboundRagdollPacket::entityId,
            RagdollCodecs.setup(), ClientboundRagdollPacket::setup,
            ClientboundRagdollPacket::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
