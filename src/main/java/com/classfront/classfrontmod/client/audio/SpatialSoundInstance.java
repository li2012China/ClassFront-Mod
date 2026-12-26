package com.classfront.classfrontmod.client.audio;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 直接对着 BlockFront {@code iZ} 移植的世界坐标定位播放器。
 *
 * <p>BF 里所有"注册在世界某个点上的一次性音效"（远处的爆炸、战场环境音、 subscribed 地图音）
 * 都走这个类，它和原版 {@code SimpleSoundInstance} 的差别就两处：</p>
 * <ol>
 *   <li>{@code SoundSource.AMBIENT} —— 单独占一条音量滑条</li>
 *   <li><b>{@code Attenuation.NONE}</b> —— 保留左右/前后的方位感，但<b>不随距离衰减</b>。
 *       原版是 LINEAR（见 {@code Channel#linearAttenuation}：设 {@code AL_ROLLOFF_FACTOR=1}），
 *       而 NONE 是 {@code Channel#disableAttenuation()}：把 rolloff 压成 0。<br>
 *       效果是"多远都听得见，但你转头能听出它在哪边" —— 这正是远距离战场音效要的手感。
 *        {@code setSelfPosition} 仍然照原样调用，所以 source 依旧是空间化的。</li>
 * </ol>
 */
public final class SpatialSoundInstance extends AbstractSoundInstance {
    private SpatialSoundInstance(SoundEvent event, SoundSource category, Vec3 position, float volume, float pitch, RandomSource random) {
        super(event, category, random);
        this.volume = volume;
        this.pitch = pitch;
        this.x = position.x;
        this.y = position.y;
        this.z = position.z;
        this.attenuation = SoundInstance.Attenuation.NONE;
    }

    /**
     * 在世界坐标 {@code position} 上播一个一次性音效（音量/音调可按 BF 那样随机抖动）。
     *
     * <p>本模组自己的远处 AI 枪声尾音就用这个 —— 走原版线性衰减时 72 格就基本听不见了，
     * 而用 NONE 能让它一直带着方位感留着。</p>
     */
    public static void playAt(SoundEvent event, SoundSource category, Vec3 position, float volume, float pitch) {
        Minecraft client = Minecraft.getInstance();
        if (client.getSoundManager() == null || event == null) {
            return;
        }
        client.getSoundManager().play(new SpatialSoundInstance(event, category, position, volume, pitch, randomSource(client)));
    }

    /** AMBIENT 分类的默认入口（与 BF {@code iZ} 完全一致）。 */
    public static void playAmbientAt(@Nullable SoundEvent event, Vec3 position, float volume, float pitch) {
        if (event == null) {
            return;
        }
        playAt(event, SoundSource.AMBIENT, position, volume, pitch);
    }

    private static RandomSource randomSource(Minecraft client) {
        return client.level != null ? client.level.random : RandomSource.create();
    }
}
