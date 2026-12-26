package com.classfront.classfrontmod.client.particle;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.particles.SimpleParticleType;

/**
 * 枪口火焰粒子：寿命定死 <b>1 tick（≈0.05 秒）</b>，只闪一下就消失。
 *
 * <p>贴图用 BlockFront 的枪口闪光星形（{@code textures/particle/muzzle_flash/flash0~3}），
 * 随机取一张；贴图本身是硬边 alpha，用 {@code PARTICLE_SHEET_OPAQUE}（cutout）画。</p>
 *
 * <p>寿命 1 tick 的依据：{@code Particle#tick()} 是 {@code if (age++ >= lifetime) remove()}，
 * age=0 那一拍不会移除、下一拍才移除 —— 所以<strong>至少渲染一个整 tick</strong>，
 * 不会出现"刚生成就没了"的零帧粒子。</p>
 */
public class MuzzleFlashParticle extends TextureSheetParticle {

    protected MuzzleFlashParticle(ClientLevel level, double x, double y, double z,
                                  double xd, double yd, double zd, SpriteSet sprites) {
        super(level, x, y, z, xd, yd, zd);
        this.friction = 0.96F;
        this.gravity = 0.0F;
        this.lifetime = 1;                       // ★ ≈0.05s，就是"闪一下"
        this.quadSize = 0.16F + this.random.nextFloat() * 0.06F;
        this.hasPhysics = false;                 // 纯装饰，不与方块碰撞
        this.roll = this.random.nextFloat() * ((float) Math.PI * 2F);
        this.pickSprite(sprites);
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_OPAQUE;
    }

    @Override
    public void move(double dx, double dy, double dz) {
        // 不做碰撞检测（照抄原版 FlameParticle）：枪口常常贴墙，碰撞会把闪光顶得乱跳
        this.setBoundingBox(this.getBoundingBox().move(dx, dy, dz));
        this.setLocationFromBoundingbox();
    }

    public record Provider(SpriteSet sprites) implements ParticleProvider<SimpleParticleType> {
        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level,
                                       double x, double y, double z,
                                       double xd, double yd, double zd) {
            return new MuzzleFlashParticle(level, x, y, z, xd, yd, zd, sprites);
        }
    }
}
