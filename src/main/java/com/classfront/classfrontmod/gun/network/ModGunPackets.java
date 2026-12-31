package com.classfront.classfrontmod.gun.network;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.client.hud.DamageDirectionHud;
import com.classfront.classfrontmod.client.match.BulletTracerManager;
import com.classfront.classfrontmod.gun.client.GunClientEffects;
import com.classfront.classfrontmod.gun.item.GunItem;
import com.classfront.classfrontmod.gun.verify.ShotVerifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * 注册枪械网络包。playToServer 的处理在服务端执行（调用 ShotVerifier）；
 * playToClient 的命中反馈包 handler 用方法引用指向 GunClientEffects.onHitmarker，
 * 该引用仅在客户端实际收到包时才解析，专用服务器不会加载任何客户端类。
 * 全部包集中在一个 registrar 下注册，避免重复通道。
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class ModGunPackets {
    private ModGunPackets() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1.0.0")
                .playToServer(ServerboundShotPacket.TYPE, ServerboundShotPacket.STREAM_CODEC,
                        (packet, ctx) -> {
                            Player player = ctx.player();
                            if (player != null && player.level() instanceof ServerLevel sl) {
                                ctx.enqueueWork(() -> ShotVerifier.handle(player, sl, packet));
                            }
                        })
                .playToServer(ServerboundReloadPacket.TYPE, ServerboundReloadPacket.STREAM_CODEC,
                        (packet, ctx) -> {
                            Player player = ctx.player();
                            if (player != null) {
                                ctx.enqueueWork(() -> {
                                    ItemStack stack = player.getMainHandItem();
                                    if (stack.getItem() instanceof GunItem gun) {
                                        gun.startReload(player, stack);
                                    }
                                });
                            }
                        })
                .playToClient(ClientboundHitmarkerPacket.TYPE, ClientboundHitmarkerPacket.STREAM_CODEC,
                        (packet, ctx) -> ctx.enqueueWork(() ->
                                GunClientEffects.onHitmarker(packet.entityId(), packet.headshot())))
                // 弹匣状态（服务端权威）→ 客户端 HUD
                .playToClient(ClientboundAmmoPacket.TYPE, ClientboundAmmoPacket.STREAM_CODEC,
                        (packet, ctx) -> ctx.enqueueWork(() ->
                                GunClientEffects.onAmmoState(packet.ammo(), packet.reserve(),
                                        packet.reloadRemaining())))
                // AI 士兵开火 → 客户端播枪械 fire 动画
                .playToClient(ClientboundMobShotPacket.TYPE, ClientboundMobShotPacket.STREAM_CODEC,
                        (packet, ctx) -> ctx.enqueueWork(() ->
                                GunClientEffects.onMobShot(packet.entityId())))
                // 曳光（子弹飞行轨迹）→ 客户端画发光折线 + 呼啸判定
                .playToClient(ClientboundTracerPacket.TYPE, ClientboundTracerPacket.STREAM_CODEC,
                        (packet, ctx) -> ctx.enqueueWork(() ->
                                BulletTracerManager.onTracers(packet.shooter(), packet.tracers())))
                // 受击方向提示 → 受害者客户端画方向箭头
                .playToClient(ClientboundDamagePacket.TYPE, ClientboundDamagePacket.STREAM_CODEC,
                        (packet, ctx) -> ctx.enqueueWork(() ->
                                DamageDirectionHud.onDamage(packet.relYaw(), packet.pitch())))
                // 血渍量（服务端权威）→ 客户端活体模型 / Sable 布娃娃叠层
                .playToClient(com.classfront.classfrontmod.blood.ClientboundBloodPacket.TYPE,
                        com.classfront.classfrontmod.blood.ClientboundBloodPacket.STREAM_CODEC,
                        (packet, ctx) -> ctx.enqueueWork(() ->
                                com.classfront.classfrontmod.client.blood.ClientBlood.onPacket(
                                        packet.entityId(), packet.profileId(), packet.blood())));
    }
}
