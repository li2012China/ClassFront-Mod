package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * 对局网络包的注册与发送入口。
 *
 * <p>与枪械包同一个通道版本（{@code "1.0.0"}）。playToClient 的 handler 在 lambda 里
 * 直接引用客户端类：专用服务器只有在真的收到包时才会解析那个引用，所以不会加载客户端代码。</p>
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class MatchNetwork {

    private MatchNetwork() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1.0.0")
                .playToClient(ClientboundMatchStatePacket.TYPE, ClientboundMatchStatePacket.STREAM_CODEC,
                        (packet, ctx) -> ctx.enqueueWork(() ->
                                com.classfront.classfrontmod.client.match.ClientMatchHandler.onState(packet)))
                // 每局总结：结算阶段进入时发给每名玩家，客户端弹结束屏
                .playToClient(ClientboundMatchSummaryPacket.TYPE, ClientboundMatchSummaryPacket.STREAM_CODEC,
                        (packet, ctx) -> ctx.enqueueWork(() ->
                                com.classfront.classfrontmod.client.match.ClientMatchHandler.onSummary(packet)))
                .playToClient(ClientboundMatchEventPacket.TYPE, ClientboundMatchEventPacket.STREAM_CODEC,
                        (packet, ctx) -> ctx.enqueueWork(() ->
                                com.classfront.classfrontmod.client.match.ClientMatchHandler.onEvent(packet)))
                // 服务端裁决「什么时候该选兵种」，客户端收到就弹屏
                .playToClient(ClientboundOpenClassPacket.TYPE, ClientboundOpenClassPacket.STREAM_CODEC,
                        (packet, ctx) -> ctx.enqueueWork(() ->
                                com.classfront.classfrontmod.client.match.ClientMatchHandler.onOpenClass(packet)))
                // 让某实体播一段音效（AI 语音 / 惨叫 / 战吼）
                .playToClient(EntitySoundPacket.TYPE, EntitySoundPacket.STREAM_CODEC,
                        (packet, ctx) -> ctx.enqueueWork(() ->
                                com.classfront.classfrontmod.client.match.ClientMatchHandler.onEntitySound(packet)))
                // 倒地（DBNO）状态快照：所有倒地者的倒地血、挣扎倒计时、救援进度、拖动者
                .playToClient(ClientboundDownedStatePacket.TYPE, ClientboundDownedStatePacket.STREAM_CODEC,
                        (packet, ctx) -> ctx.enqueueWork(() ->
                                com.classfront.classfrontmod.client.match.DownedClientState.onPacket(packet)))
                // 倒地交互：按住救援 (/F) / 按住拖动 (右键) 的按下与松开
                .playToServer(ServerboundDownedActionPacket.TYPE, ServerboundDownedActionPacket.STREAM_CODEC,
                        (packet, ctx) -> {
                            if (ctx.player() instanceof ServerPlayer sp) {
                                ctx.enqueueWork(() -> DownedManager.get().handlePlayerAction(
                                        sp, packet.action(), packet.active(), packet.target()));
                            }
                        })
                // 选兵种 / 换队：客户端只发意图，裁决全在服务端
                .playToServer(ServerboundClassChangePacket.TYPE, ServerboundClassChangePacket.STREAM_CODEC,
                        (packet, ctx) -> {
                            if (ctx.player() instanceof ServerPlayer sp) {
                                ctx.enqueueWork(() -> MatchManager.get().handleClassChange(sp, packet));
                            }
                        })
                // 按 M 键请求开兵种屏（服务端回 ClientboundOpenClassPacket 带快照）
                .playToServer(ServerboundRequestClassPacket.TYPE, ServerboundRequestClassPacket.STREAM_CODEC,
                        (packet, ctx) -> {
                            if (ctx.player() instanceof ServerPlayer sp) {
                                ctx.enqueueWork(() -> MatchManager.get().handleClassRequest(sp));
                            }
                        })
                .playToServer(ServerboundSwitchTeamPacket.TYPE, ServerboundSwitchTeamPacket.STREAM_CODEC,
                        (packet, ctx) -> {
                            if (ctx.player() instanceof ServerPlayer sp) {
                                ctx.enqueueWork(() -> MatchManager.get().handleSwitchTeam(sp));
                            }
                        })
                // 手雷：开始拉栓烹饪（BF 的 xQ）
                .playToServer(ServerboundGrenadeCookStartPacket.TYPE,
                        ServerboundGrenadeCookStartPacket.STREAM_CODEC,
                        (packet, ctx) -> {
                            if (ctx.player() instanceof ServerPlayer sp) {
                                boolean underhand = packet.underhand();
                                ctx.enqueueWork(() -> MatchManager.get().handleGrenadeCookStart(sp, underhand));
                            }
                        })
                // 手雷：投出（BF 的 xS）
                .playToServer(ServerboundGrenadeThrowPacket.TYPE,
                        ServerboundGrenadeThrowPacket.STREAM_CODEC,
                        (packet, ctx) -> {
                            if (ctx.player() instanceof ServerPlayer sp) {
                                float power = packet.power();
                                ctx.enqueueWork(() -> MatchManager.get().handleGrenadeThrow(sp, power));
                            }
                        })
                // 喊话 / 战吼：径向轮选中的喊话（FORWARD 触发战吼）
                .playToServer(ServerboundCalloutPacket.TYPE, ServerboundCalloutPacket.STREAM_CODEC,
                        (packet, ctx) -> {
                            if (ctx.player() instanceof ServerPlayer sp) {
                                ctx.enqueueWork(() -> MatchManager.get().handleCallout(sp, packet));
                            }
                        })
                // 每存档语音设置：服务端 → 客户端同步
                .playToClient(ClientboundVoiceSettingsPacket.TYPE, ClientboundVoiceSettingsPacket.STREAM_CODEC,
                        (packet, ctx) -> ctx.enqueueWork(() ->
                                com.classfront.classfrontmod.client.voice.VoiceSettingsClient.onPacket(packet)))
                // 每存档语音设置：客户端 GUI 保存 → 服务端落盘并广播
                .playToServer(ServerboundVoiceSettingsPacket.TYPE, ServerboundVoiceSettingsPacket.STREAM_CODEC,
                        (packet, ctx) -> ctx.enqueueWork(() ->
                                VoiceSettingsManager.get().update(new VoiceSettings(
                                        packet.voicePackA(), packet.rallyAudioA(), packet.rallySubtitleA(),
                                        packet.voicePackB(), packet.rallyAudioB(), packet.rallySubtitleB(),
                                        packet.voiceVolume(), packet.rallyVolume()))))
                // 准备阶段战前动员语音 + 字幕
                .playToClient(ClientboundRallyPacket.TYPE, ClientboundRallyPacket.STREAM_CODEC,
                        (packet, ctx) -> ctx.enqueueWork(() ->
                                com.classfront.classfrontmod.client.voice.RallyClientState.onPacket(packet)))
                // 准备阶段过场运镜（路径点 / 地图名 + 收场）
                .playToClient(ClientboundWarmupCinematicPacket.TYPE, ClientboundWarmupCinematicPacket.STREAM_CODEC,
                        (packet, ctx) -> ctx.enqueueWork(() ->
                                com.classfront.classfrontmod.client.match.WarmupCinematic.onPacket(packet)))
                // 彻底死亡镜头：从尸体抬升俯视战场，再飞到出生点
                .playToClient(ClientboundDeathCamPacket.TYPE, ClientboundDeathCamPacket.STREAM_CODEC,
                        (packet, ctx) -> ctx.enqueueWork(() ->
                                com.classfront.classfrontmod.client.match.DeathCinematic.start(packet)))
                // 语音设置界面（只能由 OP 指令 /classfront voice 触发打开）
                .playToClient(ClientboundOpenVoiceScreenPacket.TYPE, ClientboundOpenVoiceScreenPacket.STREAM_CODEC,
                        (packet, ctx) -> ctx.enqueueWork(() ->
                                com.classfront.classfrontmod.client.voice.VoiceSettingsClient.openScreen()))
                // 每存档阵营名称/颜色：同步
                .playToClient(ClientboundTeamSettingsPacket.TYPE, ClientboundTeamSettingsPacket.STREAM_CODEC,
                        (packet, ctx) -> ctx.enqueueWork(() ->
                                com.classfront.classfrontmod.client.match.TeamSettingsClient.onPacket(packet)))
                // 每存档阵营名称/颜色：保存
                .playToServer(ServerboundTeamSettingsPacket.TYPE, ServerboundTeamSettingsPacket.STREAM_CODEC,
                        (packet, ctx) -> ctx.enqueueWork(() ->
                                TeamSettingsManager.get().update(new TeamSettings(
                                        packet.nameA(), packet.colorA(), packet.nameB(), packet.colorB()))))
                // 阵营设置界面（只能由 OP 指令 /classfront teams 触发打开）
                .playToClient(ClientboundOpenTeamScreenPacket.TYPE, ClientboundOpenTeamScreenPacket.STREAM_CODEC,
                        (packet, ctx) -> ctx.enqueueWork(() ->
                                com.classfront.classfrontmod.client.match.TeamSettingsClient.openScreen()));
    }

    public static void sendTo(ServerPlayer player, CustomPacketPayload payload) {
        PacketDistributor.sendToPlayer(player, payload);
    }

    public static void sendToLevel(ServerLevel level, CustomPacketPayload payload) {
        PacketDistributor.sendToPlayersInDimension(level, payload);
    }
}
