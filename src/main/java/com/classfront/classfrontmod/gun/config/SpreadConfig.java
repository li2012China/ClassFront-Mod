package com.classfront.classfrontmod.gun.config;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.entity.player.Player;

/**
 * 姿态散布倍率配置（gun_spread/configs/*.json）。
 * 按玩家当前姿态选取倍率：是否着地跳跃、水平移动、潜行/爬行、是否机瞄。
 */
public final class SpreadConfig {
    public enum PoseState {
        JUMPING, WALKING, WALKING_AIMING, IDLE, IDLE_AIMING, CRAWLING, CRAWLING_AIMING;

        public static PoseState from(Player p, boolean aiming) {
            boolean onGround = p.onGround();
            double hSpeed = Math.hypot(p.getDeltaMovement().x, p.getDeltaMovement().z);
            boolean moving = hSpeed > 0.05;
            if (!onGround) {
                return aiming ? WALKING_AIMING : JUMPING;
            }
            if (p.isCrouching() || p.isShiftKeyDown()) {
                return aiming ? CRAWLING_AIMING : CRAWLING;
            }
            if (moving) {
                return aiming ? WALKING_AIMING : WALKING;
            }
            return aiming ? IDLE_AIMING : IDLE;
        }
    }

    public final double jumping;
    public final double walking;
    public final double walkingAiming;
    public final double idle;
    public final double idleAiming;
    public final double crawling;
    public final double crawlingAiming;

    public SpreadConfig(double jumping, double walking, double walkingAiming, double idle,
                         double idleAiming, double crawling, double crawlingAiming) {
        this.jumping = jumping;
        this.walking = walking;
        this.walkingAiming = walkingAiming;
        this.idle = idle;
        this.idleAiming = idleAiming;
        this.crawling = crawling;
        this.crawlingAiming = crawlingAiming;
    }

    public static final Codec<SpreadConfig> CODEC = RecordCodecBuilder.create(in -> in.group(
            Codec.DOUBLE.optionalFieldOf("jumping", 4.0).forGetter(c -> c.jumping),
            Codec.DOUBLE.optionalFieldOf("walking", 1.9).forGetter(c -> c.walking),
            Codec.DOUBLE.optionalFieldOf("walkingAiming", 1.1).forGetter(c -> c.walkingAiming),
            Codec.DOUBLE.optionalFieldOf("idle", 1.25).forGetter(c -> c.idle),
            Codec.DOUBLE.optionalFieldOf("idleAiming", 0.75).forGetter(c -> c.idleAiming),
            Codec.DOUBLE.optionalFieldOf("crawling", 0.75).forGetter(c -> c.crawling),
            Codec.DOUBLE.optionalFieldOf("crawlingAiming", 0.4).forGetter(c -> c.crawlingAiming)
    ).apply(in, SpreadConfig::new));

    public double multiplierFor(PoseState pose) {
        switch (pose) {
            case JUMPING -> { return jumping; }
            case WALKING -> { return walking; }
            case WALKING_AIMING -> { return walkingAiming; }
            case IDLE -> { return idle; }
            case IDLE_AIMING -> { return idleAiming; }
            case CRAWLING -> { return crawling; }
            case CRAWLING_AIMING -> { return crawlingAiming; }
            default -> { return idle; }
        }
    }

    /** 全姿态最大倍率（服务端校验客户端上报 spreadScale 的上界）。 */
    public double maxMultiplier() {
        return Math.max(jumping, Math.max(walking, Math.max(walkingAiming,
                Math.max(idle, Math.max(idleAiming, Math.max(crawling, crawlingAiming))))));
    }

    /** 全姿态最小倍率（下界，防作弊虚报极小散布）。 */
    public double minMultiplier() {
        return Math.min(jumping, Math.min(walking, Math.min(walkingAiming,
                Math.min(idle, Math.min(idleAiming, Math.min(crawling, crawlingAiming))))));
    }
}
