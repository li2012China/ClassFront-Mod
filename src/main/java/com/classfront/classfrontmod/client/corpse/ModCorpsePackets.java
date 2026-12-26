package com.classfront.classfrontmod.client.corpse;

import com.classfront.classfrontmod.ClassFrontMod;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.NotNull;

/**
 * 布娃娃的网络通道。
 *
 * <p>只有一个 playToClient 包，handler 用方法引用指向 {@link CorpseEvents#onRagdollDeath} —— 这个引用
 * 只会在客户端真正收到包时才被解析，因此专用服务器上虽然有这条注册，却不会加载任何客户端类。</p>
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class ModCorpsePackets {
    private ModCorpsePackets() {
    }

    @SubscribeEvent
    public static void register(@NotNull RegisterPayloadHandlersEvent event) {
        event.registrar("1.0.0")
                .playToClient(ClientboundRagdollPacket.TYPE, ClientboundRagdollPacket.STREAM_CODEC,
                        (packet, ctx) -> ctx.enqueueWork(() ->
                                CorpseEvents.onRagdollDeath(packet.entityId(), packet.setup())));
    }
}
