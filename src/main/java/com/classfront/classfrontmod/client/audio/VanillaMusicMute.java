package com.classfront.classfrontmod.client.audio;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.sound.PlaySoundEvent;

/**
 * 把原版（{@code minecraft} 命名空间）的<b>音乐</b>整个掐掉。
 *
 * <p>本模组是整体换皮向的模改：主菜单走 {@code MenuMusicGuard} 强制播自己的
 * {@code classfrontmod:music.menu}，对局里有自己的热身/开场/悬念/结算音乐
 * （见 {@code match/MatchSounds}）。原版的生物群系音乐、下界/末地音乐、Boss 音乐
 * 混进来只会破坏这个氛围，所以这里统一拦掉。</p>
 *
 * <h3>拦截点为什么是 PlaySoundEvent</h3>
 * <p>{@code MusicManager} 选完曲子最终还是要走 {@code SoundManager#play}，
 * 而 NeoForge 的 {@link PlaySoundEvent} 在真正的 source 分配之前触发，
 * 把 {@link #setSound} 设成 {@code null} 就等于「这次播放被取消」 ——
 * 不占音源、不留 OpenAL 错误、也不影响 {@code MusicManager} 自己的计时状态。</p>
 *
 * <h3>边界</h3>
 * <ul>
 *   <li>只认 {@link SoundSource#MUSIC}：音效、环境声、方块声一概不动。</li>
 *   <li>只认 {@code minecraft} 命名空间：本模组自己的音乐（{@code classfrontmod:music.*}）
 *       和其它模组的音乐照常播放。</li>
 *   <li>唱片机走 {@code SoundSource.RECORDS}，不属于「原版背景音乐」，不拦。</li>
 * </ul>
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class VanillaMusicMute {

    /** 原版命名空间。 */
    private static final String VANILLA = "minecraft";

    private VanillaMusicMute() {
    }

    @SubscribeEvent
    public static void onPlaySound(PlaySoundEvent event) {
        SoundInstance sound = event.getSound();
        if (sound == null || sound.getSource() != SoundSource.MUSIC) {
            return;
        }
        ResourceLocation id = sound.getLocation();
        if (id == null) {
            return;
        }
        if (ClassFrontMod.MODID.equals(id.getNamespace())) {
            // 诊断：本模组的音乐到达客户端就会打这一条，用来区分「服务端没发」和「客户端没播」。
            // 注意别在这里调 getVolume() —— AbstractSoundInstance#getVolume 是
            // this.sound.getVolume()，而 sound（资源引用）要等 SoundEngine#play 里
            // resolve 之后才非空，此时一律是 null（曾经在主菜单直接 NPE 崩游戏）。
            ClassFrontMod.LOGGER.info("[audio] 播放本模组音乐 {}", id);
            return;
        }
        if (!VANILLA.equals(id.getNamespace())) {
            return;
        }
        event.setSound(null);
    }
}
