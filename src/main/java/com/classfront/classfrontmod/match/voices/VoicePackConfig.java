package com.classfront.classfrontmod.match.voices;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;

/**
 * 语音包 JSON 的解析形状（BlockFront 的 {@code VoicePackConfig}）。
 *
 * <p>字段顺序与 {@link VoicePack} 的构造参数一致 —— 语音包是按位置引用的，漏一个字段会让
 * 全部语音错位。7 个语音事件 + 一个 key。JSON 放 {@code assets/<modid>/game/bot_voices/}。</p>
 */
public record VoicePackConfig(
        String key,
        ResourceLocation goSound,
        ResourceLocation grenadeSound,
        ResourceLocation hurtSound,
        ResourceLocation reloadingSound,
        ResourceLocation spottedSound,
        ResourceLocation tauntSound,
        ResourceLocation introSound
) {
    public static final Codec<VoicePackConfig> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("key").forGetter(VoicePackConfig::key),
            ResourceLocation.CODEC.fieldOf("goSound").forGetter(VoicePackConfig::goSound),
            ResourceLocation.CODEC.fieldOf("grenadeSound").forGetter(VoicePackConfig::grenadeSound),
            ResourceLocation.CODEC.fieldOf("hurtSound").forGetter(VoicePackConfig::hurtSound),
            ResourceLocation.CODEC.fieldOf("reloadingSound").forGetter(VoicePackConfig::reloadingSound),
            ResourceLocation.CODEC.fieldOf("spottedSound").forGetter(VoicePackConfig::spottedSound),
            ResourceLocation.CODEC.fieldOf("tauntSound").forGetter(VoicePackConfig::tauntSound),
            ResourceLocation.CODEC.fieldOf("introSound").forGetter(VoicePackConfig::introSound)
    ).apply(i, VoicePackConfig::new));
}
