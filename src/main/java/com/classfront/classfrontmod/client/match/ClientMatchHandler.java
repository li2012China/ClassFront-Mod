package com.classfront.classfrontmod.client.match;

import com.classfront.classfrontmod.client.BotVoiceSettings;
import com.classfront.classfrontmod.client.audio.BotVoiceSound;
import com.classfront.classfrontmod.client.corpse.CorpseManager;
import com.classfront.classfrontmod.client.audio.StaticBotVoiceSound;
import com.classfront.classfrontmod.entity.RecruitEntity;
import com.classfront.classfrontmod.match.ClientboundMatchEventPacket;
import com.classfront.classfrontmod.match.ClientboundMatchStatePacket;
import com.classfront.classfrontmod.match.ClientboundMatchSummaryPacket;
import com.classfront.classfrontmod.match.ClientboundOpenClassPacket;
import com.classfront.classfrontmod.match.EntitySoundPacket;
import com.classfront.classfrontmod.sound.BotVoiceSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.client.multiplayer.ClientLevel;

import java.util.HashMap;
import java.util.Map;

/**
 * 对局网络包的客户端落地。
 *
 * <p>单独一层是为了让 {@code MatchNetwork} 里的 lambda 只在客户端解析这个类，
 * 专用服务器永远不会加载它。</p>
 */
public final class ClientMatchHandler {

    /** 每个实体的「当前正在播的语音」，用于叠音时掐掉上一条（照 BF 的 stopCurrentVoice）。 */
    private static final Map<Integer, SoundInstance> CURRENT_VOICES = new HashMap<>();

    private ClientMatchHandler() {
    }

    public static void onState(ClientboundMatchStatePacket packet) {
        DominationClientState.apply(packet);
    }

    public static void onEvent(ClientboundMatchEventPacket packet) {
        DominationClientState.acceptEvent(packet);
    }

    /** 服务端说「该选兵种了」→ 弹兵种选择屏（过场运镜期间先推迟，过场结束再弹）。 */
    public static void onOpenClass(ClientboundOpenClassPacket packet) {
        if (WarmupCinematic.blocksScreen()) {
            ClassSelectState.defer(packet);
            return;
        }
        ClassSelectState.open(packet);
    }

    /** 服务端发来每局总结 → 锁视角弹结束屏。 */
    public static void onSummary(ClientboundMatchSummaryPacket packet) {
        Minecraft mc = Minecraft.getInstance();
        // 结算阶段清掉残留尸体（含 ragdolled 记录），避免活着的玩家被旧尸体标记挡住渲染。
        CorpseManager.instance().clearCorpses();
        // onSummary 已在主线程（enqueueWork），直接开屏即可。
        mc.setScreen(new MatchSummaryScreen(packet));
    }

    /** 服务端发来「让某实体播一段音效」→ 跟随实体 / 静态坐标 播放。 */
    public static void onEntitySound(EntitySoundPacket pkt) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            return;
        }
        Entity e = level.getEntity(pkt.entityId());
        if (!(e instanceof LivingEntity)) {
            return;
        }
        // AI 语音总开关：Bot 关掉就静音；非 Bot 实体不受影响。
        if (e instanceof RecruitEntity && !BotVoiceSettings.audioBots()) {
            return;
        }
        SoundEvent event = BotVoiceSounds.resolveEvent(pkt.soundId());
        if (event == null) {
            return;
        }
        SoundManager sm = mc.getSoundManager();
        // 本模组独立的「语音音量」倍率（0% ~ 150%）
        float volume = com.classfront.classfrontmod.match.VoiceSettings.sanitizeVolume(
                pkt.volume() * com.classfront.classfrontmod.client.voice.VoiceSettingsClient.voiceVolume());
        boolean far = mc.player != null && e.distanceToSqr(mc.player) >= 256.0D; // 16 格
        if (pkt.allowFar() && far) {
            // 远：静态坐标音效
            StaticBotVoiceSound s = new StaticBotVoiceSound(event, pkt.source(), volume,
                    pkt.pitch(), SoundInstance.createUnseededRandom(), e.getX(), e.getY(), e.getZ());
            if (e instanceof RecruitEntity bot) {
                if (pkt.cutPrevious()) {
                    stopCurrentVoice(bot.getId());
                }
                setCurrentVoice(bot.getId(), s);
            }
            sm.play(s);
        } else {
            // 近：跟随实体音效（声音跟着 AI 跑）
            BotVoiceSound s = new BotVoiceSound(e, event, pkt.source(), pkt.pitch(),
                    volume, pkt.persistAfterDeath());
            if (e instanceof RecruitEntity bot) {
                if (pkt.cutPrevious()) {
                    stopCurrentVoice(bot.getId());
                }
                setCurrentVoice(bot.getId(), s);
            }
            sm.play(s);
        }
    }

    private static void stopCurrentVoice(int entityId) {
        SoundInstance prev = CURRENT_VOICES.remove(entityId);
        if (prev != null) {
            Minecraft.getInstance().getSoundManager().stop(prev);
        }
    }

    private static void setCurrentVoice(int entityId, SoundInstance instance) {
        CURRENT_VOICES.put(entityId, instance);
    }
}
