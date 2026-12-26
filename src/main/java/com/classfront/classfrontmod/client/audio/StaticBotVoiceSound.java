package com.classfront.classfrontmod.client.audio;

import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;

/**
 * 静态坐标的语音音效（BlockFront 的 {@code jl}）：不跟随实体，按固定坐标播。
 * 用于「距玩家 ≥16 格」的远距离降级，避免声音凭空贴脸。
 */
@OnlyIn(Dist.CLIENT)
public class StaticBotVoiceSound extends SimpleSoundInstance {

    public StaticBotVoiceSound(@NotNull SoundEvent event, @NotNull SoundSource source, float volume, float pitch,
                               @NotNull RandomSource random, double x, double y, double z) {
        super(event, source, volume, pitch, random, BlockPos.containing(x, y, z));
    }
}
