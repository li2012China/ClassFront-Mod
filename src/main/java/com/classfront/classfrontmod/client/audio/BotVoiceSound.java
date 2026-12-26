package com.classfront.classfrontmod.client.audio;

import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;

/**
 * 跟随实体的语音音效（BlockFront 的 {@code jp}）：每帧把坐标同步到实体，声音跟着 AI 跑。
 * 实体被移除 / 死亡即停止（persistAfterDeath 时豁免，给死亡惨叫用）。
 */
@OnlyIn(Dist.CLIENT)
public class BotVoiceSound extends AbstractTickableSoundInstance {

    @NotNull
    private final Entity entity;
    private final boolean persistAfterDeath;

    public BotVoiceSound(@NotNull Entity entity, @NotNull SoundEvent event, @NotNull SoundSource source,
                         float pitch, float volume, boolean persistAfterDeath) {
        super(event, source, SoundInstance.createUnseededRandom());
        this.entity = entity;
        this.persistAfterDeath = persistAfterDeath;
        this.pitch = pitch;
        this.volume = volume;
        this.x = entity.getX();
        this.y = entity.getY();
        this.z = entity.getZ();
    }

    @Override
    public boolean canStartSilent() {
        return true;
    }

    @Override
    public void tick() {
        if (!persistAfterDeath
                && (entity.isRemoved() || !entity.isAlive()
                || (entity instanceof LivingEntity le && le.getHealth() <= 0.0F))) {
            this.stop();
        } else {
            this.x = entity.getX();
            this.y = entity.getY();
            this.z = entity.getZ();
        }
    }
}
