package com.classfront.classfrontmod.mixin;

import com.mojang.blaze3d.audio.Channel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 暴露 {@link Channel} 里那个 OpenAL source id。
 *
 * <p>声学物理要给每个音源单独挂一个 {@code AL_FILTER_LOWPASS}，靠的是原版
 * {@code alSourcei(source, AL_DIRECT_FILTER, filter)}；而 {@code Channel} 只暴露了
 * 自己包装过的高级 API（setVolume / setPitch / disableAttenuation…），拿不到底层 source。<br>
 * 原版事件 {@code PlaySoundSourceEvent#getChannel()} 也只给 Channel，所以只能在这一层穿透。</p>
 */
@Mixin(Channel.class)
public interface ChannelAccessor {
    /** @return OpenAL 的 source id（{@code alGenSources} 返回值） */
    @Accessor("source")
    int classfront$source();
}
