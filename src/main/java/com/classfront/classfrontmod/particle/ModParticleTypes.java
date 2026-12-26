package com.classfront.classfrontmod.particle;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.Registries;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

/**
 * 自定义粒子类型。目前只有枪口火焰（{@link #MUZZLE_FLASH}）。
 */
public final class ModParticleTypes {

    public static final DeferredRegister<ParticleType<?>> PARTICLE_TYPES =
            DeferredRegister.create(Registries.PARTICLE_TYPE, ClassFrontMod.MODID);

    /**
     * 枪口火焰：粒子本体 {@code MuzzleFlashParticle} 把寿命定死在 <b>1 tick（≈0.05s）</b>。
     *
     * <p>为什么不用原版 {@code FLAME}：原版火焰寿命 = {@code 8 / (0.2~1.0 随机) + 4}
     * ≈ 12~44 tick（0.6~2.2 秒），当枪口特效简直是火把冒火；而且客户端侧
     * {@code level.addParticle} 与服务端侧 {@code sendParticles} 都改不了寿命，
     * 只能换一个自己的粒子类型。</p>
     */
    public static final Supplier<SimpleParticleType> MUZZLE_FLASH =
            PARTICLE_TYPES.register("muzzle_flash", () -> new SimpleParticleType(false));

    private ModParticleTypes() {
    }
}
