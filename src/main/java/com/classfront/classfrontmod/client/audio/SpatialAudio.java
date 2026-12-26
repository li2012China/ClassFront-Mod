package com.classfront.classfrontmod.client.audio;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.mixin.ChannelAccessor;
import com.mojang.blaze3d.audio.Channel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 声学物理的主循环：给每个正在播放的世界音源挂低通滤波器，然后随听者与音源的相对位置实时更新。
 *
 * <p>做的是 BlockFront 没有、但 Sound Physics Remastered 提供的那件事 ——
 * 让声音真的被环境塑形：墙后面的东西会发闷且变轻，远处的东西自然丢高频，
 * 封闭空间里有混响，水下全压掉。</p>
 *
 * <h3>为什么不走 PlaySoundEvent</h3>
 * <p>{@code PlaySoundEvent} 只能替换 SoundInstance，改不了已经建好的 OpenAL source；
 * {@code PlaySoundSourceEvent} 才带着 {@link Channel}，配合 {@link ChannelAccessor}
 * 取到 source id 才能挂滤波器。这条事件在原版配好 source 之后触发，正好。</p>
 *
 * <h3>降级</h3>
 * <p>驱动不支持 EFX（很多集成声卡的闭源 OpenAL 实现就不支持）时 {@link OpenAlFx#isSupported()}
 * 返回 false，这里一个音都不拦，完全等同于没装。</p>
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class SpatialAudio {
    /** 同时跟踪的音源上限（超出后新音源不挂滤波器，按原版处理）。 */
    private static final int MAX_TRACKED = 48;
    /** 每个音源多少 tick 重算一次遮挡（错峰摊到不同 tick 上）。 */
    private static final int UPDATE_PERIOD = 4;
    /** 听者关心的最大距离：超出的只按空气衰减处理，不跑射线。 */
    private static final double MAX_RANGE = 68.0D;
    /** 空气对高频的吸收：多远开始明显发闷（格）。 */
    private static final double AIR_ABSORB_RANGE = 90.0D;
    /** 混响预设的刷新间隔（tick）。 */
    private static final int REVERB_PERIOD = 12;
    /** 单条跟踪的最大寿命（tick）：资源重载会让 stopped() 永远为真不了，靠它兜底。 */
    private static final int MAX_AGE = 20 * 60;

    private static final List<Tracked> TRACKED = new ArrayList<>(MAX_TRACKED);
    private static int revealPhase;
    private static int reverbCountdown;

    private SpatialAudio() {
    }

    // NeoForge 事件总线不允许订阅抽象事件类（SoundSourceEvent 是抽象的，注册即启动崩溃），
    // 所以两个具体子类各挂一个监听器，再汇到同一个处理方法：一次性音效是 PlaySoundSourceEvent，
    // 流式（较长那种）是 PlayStreamingSourceEvent。
    @SubscribeEvent
    public static void onPlaySource(net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent event) {
        handleSource(event);
    }

    @SubscribeEvent
    public static void onPlayStreamingSource(net.neoforged.neoforge.client.event.sound.PlayStreamingSourceEvent event) {
        handleSource(event);
    }

    private static void handleSource(net.neoforged.neoforge.client.event.sound.SoundEvent.SoundSourceEvent event) {
        if (OpenAlFx.isFailed()) {
            return;
        }
        SoundInstance sound = event.getSound();
        Channel channel = event.getChannel();
        if (sound == null || channel == null || sound.isRelative()) {
            return;
        }
        if (!OpenAlFx.isSupported()) {
            return;
        }
        int source = ((ChannelAccessor) (Object) channel).classfront$source();
        int filter = OpenAlFx.attachLowpass(source);
        if (sound.getLocation() != null && ClassFrontMod.MODID.equals(sound.getLocation().getNamespace())) {
            // 诊断：source=0 表示 MC 压根没拿到音源（那就是「没声音」的真正断点）
            ClassFrontMod.LOGGER.info("[audio] 音源分配 {} → source={} filter={}", sound.getLocation(), source, filter);
        }
        if (filter == 0) {
            return;
        }
        synchronized (TRACKED) {
            if (TRACKED.size() >= MAX_TRACKED) {
                OpenAlFx.release(source, filter);
                return;
            }
            // Channel 对象是从池里取的，source id 会被下一个音效复用 ——
            // 同一个 source 上如果还挂着上一轮的跟踪，先把它收掉，否则旧的持续改写新的滤波器。
            TRACKED.removeIf(existing -> {
                if (existing.source != source && existing.channel != channel) {
                    return false;
                }
                OpenAlFx.release(existing.source, existing.filter);
                return true;
            });
            OpenAlFx.ensureReverb();
            OpenAlFx.attachReverbSend(source);
            TRACKED.add(new Tracked(channel, sound, source, filter));
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Level level = Minecraft.getInstance().level;
        if (level == null || OpenAlFx.isFailed()) {
            // 已停用：把挂着的东西收干净，之后一个音源都不再碰
            releaseAll();
            return;
        }
        Entity listener = Minecraft.getInstance().getCameraEntity();
        if (listener == null) {
            return;
        }
        Vec3 ear = listener.getEyePosition(1.0F);
        updateReverb(level, ear);
        synchronized (TRACKED) {
            Iterator<Tracked> iterator = TRACKED.iterator();
            int phase = 0;
            while (iterator.hasNext()) {
                Tracked tracked = iterator.next();
                if (tracked.channel.stopped()) {
                    OpenAlFx.release(tracked.source, tracked.filter);
                    iterator.remove();
                    continue;
                }
                // 保险绳：资源重载会把 Channel 整个换掉，那种情况下 stopped() 永远不会为真
                if (tracked.age++ > MAX_AGE) {
                    OpenAlFx.release(tracked.source, tracked.filter);
                    iterator.remove();
                    continue;
                }
                // 错峰：不要让所有音源挤在同一 tick 做射线
                if ((phase++ + revealPhase) % UPDATE_PERIOD != 0) {
                    continue;
                }
                update(tracked, level, ear);
            }
            revealPhase++;
        }
    }

    private static void update(Tracked tracked, Level level, Vec3 ear) {
        SoundInstance sound = tracked.sound;
        Vec3 position = new Vec3(sound.getX(), sound.getY(), sound.getZ());
        double distance = ear.distanceTo(position);
        float occlusion = distance > MAX_RANGE
            ? 0.0F
            : AudioOcclusion.occlusion(level, ear, position);
        // 距离带来的高频损失：哪怕完全通视，90 格外也基本听不见脆响
        float air = (float) Math.min(1.0D, distance / AIR_ABSORB_RANGE);
        float gainHf = 1.0F - (0.92F * occlusion + 0.55F * air * (1.0F - occlusion));
        float gain = 1.0F - 0.45F * occlusion;
        if (AudioOcclusion.submerged(level, ear)) {
            gainHf = Math.min(gainHf, 0.10F);
            gain = Math.min(gain, 0.80F);
        }
        gainHf = Math.max(0.02F, Math.min(1.0F, gainHf));
        gain = Math.max(0.15F, Math.min(1.0F, gain));
        if (Math.abs(gainHf - tracked.gainHf) < 0.01F && Math.abs(gain - tracked.gain) < 0.01F) {
            return;
        }
        tracked.gain = gain;
        tracked.gainHf = gainHf;
        OpenAlFx.setLowpass(tracked.filter, gain, gainHf);
    }

    private static void updateReverb(Level level, Vec3 ear) {
        if (--reverbCountdown > 0) {
            return;
        }
        reverbCountdown = REVERB_PERIOD;
        if (!OpenAlFx.ensureReverb()) {
            return;
        }
        float enclosure = AudioOcclusion.enclosure(level, ear);
        if (AudioOcclusion.submerged(level, ear)) {
            enclosure = Math.min(enclosure, 0.35F);
        }
        OpenAlFx.setReverb(enclosure);
    }

    /** 退出 world / 重载资源时把挂着的东西收干净。 */
    private static void releaseAll() {
        synchronized (TRACKED) {
            for (Tracked tracked : TRACKED) {
                OpenAlFx.release(tracked.source, tracked.filter);
            }
            TRACKED.clear();
        }
    }

    private static final class Tracked {
        private final Channel channel;
        private final SoundInstance sound;
        private final int source;
        private final int filter;
        private int age;
        private float gain = 1.0F;
        private float gainHf = 1.0F;

        private Tracked(Channel channel, SoundInstance sound, int source, int filter) {
            this.channel = channel;
            this.sound = sound;
            this.source = source;
            this.filter = filter;
        }
    }
}
