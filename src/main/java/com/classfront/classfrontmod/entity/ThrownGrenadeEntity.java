package com.classfront.classfrontmod.entity;

import com.classfront.classfrontmod.gun.item.GunItem;
import com.classfront.classfrontmod.gun.sound.GunSounds;
import com.classfront.classfrontmod.item.GrenadeType;
import com.classfront.classfrontmod.item.GrenadeItem;
import com.classfront.classfrontmod.item.ModItems;
import com.classfront.classfrontmod.match.MatchManager;
import com.classfront.classfrontmod.match.MatchTeam;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ItemSupplier;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 被扔出去的投掷物实体，对应 BlockFront 的 {@code oz}（可编程引信手雷）。
 *
 * <p>四种状态机：</p>
 * <ul>
 *   <li><b>FLYING</b> —— 引信倒计时，撞到东西弹一下；归零则引爆。</li>
 *   <li><b>PLANTED</b> —— 地雷布设完毕，敌人靠近才炸。</li>
 *   <li><b>SMOKING</b> —— 烟雾弹：持续喷烟并对范围内敌人上致盲。</li>
 *   <li><b>DECOYING</b> —— 诱饵弹：定时放假枪声。</li>
 * </ul>
 *
 * <p>引信 NBT 键 {@code "fuse"}，<b>剩余引信由烹饪 tick 数决定</b>（见
 * {@link GrenadeItem#throwGrenade}）—— 丢了这一步，「捏雷」就只剩个动画。</p>
 */
public class ThrownGrenadeEntity extends ThrowableItemProjectile implements ItemSupplier {

    /** 引信 NBT 键（与 BF 一致）。 */
    public static final String FUSE_KEY = "fuse";

    private static final int STATE_FLYING = 0;
    private static final int STATE_PLANTED = 1;
    private static final int STATE_SMOKING = 2;
    private static final int STATE_DECOYING = 3;

    private static final int BOUNCE_RESTITUTION_TICKS = 4;
    private static final int LANDMINE_ARM_DELAY = 10;
    private static final double LANDMINE_TRIGGER_RADIUS = 1.25;
    private static final int SMOKE_TICKS = 300;
    private static final int DECOY_TICKS = 120;

    private int fuse = GrenadeItem.FUSE_TICKS;
    private int maxFuse = GrenadeItem.FUSE_TICKS;
    private boolean cookedBeyondFuse;
    private int state = STATE_FLYING;
    private int stateTicks;
    private int armDelay;

    public ThrownGrenadeEntity(EntityType<? extends ThrowableItemProjectile> type, Level level) {
        super(type, level);
    }

    public ThrownGrenadeEntity(LivingEntity shooter, Level level) {
        super(ModEntities.THROWN_GRENADE.get(), shooter, level);
    }

    // ---------------------------------------------------------------- 属性

    /** 手里（或已扔出去）的那颗雷的类型。 */
    public GrenadeType type() {
        Item item = getItem().getItem();
        return item instanceof GrenadeItem grenade ? grenade.type() : GrenadeType.FRAG;
    }

    public int fuse() {
        return fuse;
    }

    public int maxFuse() {
        return maxFuse;
    }

    /** 设置总引信（生成时调用）。 */
    public void setFuse(int ticks) {
        this.maxFuse = Math.max(1, ticks);
        this.fuse = this.maxFuse;
    }

    /** ★ 设置<b>剩余</b>引信：烹饪越久，落地后炸得越快。 */
    public void setRemainingFuse(int ticks) {
        this.fuse = Math.max(1, Math.min(maxFuse, ticks));
    }

    public boolean isCookedBeyondFuse() {
        return cookedBeyondFuse;
    }

    public void setCookedBeyondFuse(boolean value) {
        this.cookedBeyondFuse = value;
    }

    @Override
    protected Item getDefaultItem() {
        return ModItems.GRENADE_FRAG.get();
    }

    // ---------------------------------------------------------------- tick

    @Override
    public void tick() {
        // 父类负责移动 + 命中判定 + 重力（命中会回调 onHitBlock / onHitEntity）
        super.tick();
        if (level().isClientSide) {
            return;
        }
        switch (state) {
            case STATE_FLYING -> {
                if (--fuse <= 0) {
                    detonate();
                }
            }
            case STATE_PLANTED -> {
                if (armDelay > 0) {
                    armDelay--;
                    return;
                }
                if (landmineTriggered()) {
                    detonate();
                }
            }
            case STATE_SMOKING -> {
                stateTicks++;
                smokeTick();
                if (stateTicks >= SMOKE_TICKS) {
                    discard();
                }
            }
            case STATE_DECOYING -> {
                stateTicks++;
                if (stateTicks % 12 == 1) {
                    level().playSound(null, getX(), getY(), getZ(), GunSounds.GUN_SHOT.get(),
                            SoundSource.PLAYERS, 2.0F, 0.9F + 0.2F * random.nextFloat());
                }
                if (stateTicks >= DECOY_TICKS) {
                    discard();
                }
            }
            default -> {
            }
        }
    }

    // ---------------------------------------------------------------- 命中

    @Override
    protected void onHitBlock(BlockHitResult result) {
        if (level().isClientSide) {
            return;
        }
        if (type() == GrenadeType.LANDMINE && state == STATE_FLYING) {
            plant(result.getLocation().add(Vec3.atLowerCornerOf(result.getDirection().getNormal()).scale(0.05)));
            return;
        }
        bounce(Vec3.atLowerCornerOf(result.getDirection().getNormal()));
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        if (level().isClientSide) {
            return;
        }
        if (type() == GrenadeType.LANDMINE && state == STATE_FLYING) {
            plant(position());
            return;
        }
        // 砸到人只减速，不炸（引信照常走）
        setDeltaMovement(getDeltaMovement().scale(0.4));
    }

    /** 沿命中面法线反射并大幅衰减（BF 的手雷是会弹几下的）。 */
    private void bounce(Vec3 normal) {
        Vec3 v = getDeltaMovement();
        double dot = v.dot(normal);
        Vec3 next = v.subtract(normal.scale(2.0 * dot)).scale(0.35);
        if (Math.abs(next.y) < 0.05) {
            next = new Vec3(next.x, 0.0, next.z);
        }
        setDeltaMovement(next);
        if (tickCount % BOUNCE_RESTITUTION_TICKS == 0) {
            level().playSound(null, getX(), getY(), getZ(), SoundEvents.STONE_STEP,
                    SoundSource.NEUTRAL, 0.6F, 1.2F);
        }
    }

    private void plant(Vec3 at) {
        setPos(at.x, at.y + 0.05, at.z);
        setDeltaMovement(Vec3.ZERO);
        setNoGravity(true);
        state = STATE_PLANTED;
        armDelay = LANDMINE_ARM_DELAY;
        level().playSound(null, getX(), getY(), getZ(), SoundEvents.LEVER_CLICK,
                SoundSource.NEUTRAL, 0.5F, 1.4F);
    }

    private boolean landmineTriggered() {
        AABB box = getBoundingBox().inflate(LANDMINE_TRIGGER_RADIUS);
        List<LivingEntity> nearby = level().getEntitiesOfClass(LivingEntity.class, box,
                e -> e.isAlive() && !e.isSpectator());
        MatchTeam mine = teamOf(getOwner());
        for (LivingEntity entity : nearby) {
            if (entity.equals(getOwner())) {
                continue;
            }
            MatchTeam other = teamOf(entity);
            if (mine != null && mine.equals(other)) {
                continue;   // 自己人不触发
            }
            return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- 引爆

    private void detonate() {
        if (level().isClientSide || isRemoved()) {
            return;
        }
        Level level = level();
        switch (type()) {
            case FRAG -> frag(level, 4.0D, 16.0F);
            case LANDMINE -> frag(level, 4.5D, 20.0F);
            case FIRE -> fire(level);
            case FLASH -> flash(level);
            case SMOKE -> {
                state = STATE_SMOKING;
                stateTicks = 0;
                return;                 // 烟雾弹不立刻消失
            }
            case DECOY -> {
                state = STATE_DECOYING;
                stateTicks = 0;
                return;
            }
            case MEDICAL_BAG -> medical(level);
            case AMMO_BOX -> ammo(level);
        }
        discard();
    }

    /** 破片伤害：按距离线性衰减，<b>同队免伤</b>。 */
    private void frag(Level level, double radius, float maxDamage) {
        explodeEffect(level, radius, false);
        LivingEntity owner = getOwner() instanceof LivingEntity le ? le : null;
        DamageSource source = owner != null
                ? level.damageSources().explosion(owner, owner)
                : level.damageSources().explosion(this, null);
        MatchTeam mine = teamOf(owner);
        for (LivingEntity victim : explosionVictims(level, radius)) {
            MatchTeam other = teamOf(victim);
            if (mine != null && mine.equals(other) && !victim.equals(owner)) {
                continue;   // 友军免伤（自己扔的雷炸自己照算）
            }
            double dist = distToVictim(victim);
            float damage = (float) (maxDamage * (1.0 - dist / (radius * 1.25)));
            if (damage >= 1.0F) {
                // 倒地者 / 倒地的布娃娃：先按爆炸力度把人崩走 / 崩飞，再结算伤害
                com.classfront.classfrontmod.match.DownedManager.get().knock(victim, position(), damage * 0.28D);
                victim.hurt(source, damage);
            }
        }
    }

    /** 爆炸波及名单：普通实体的 AABB 查询 + 倒地玩家（布娃娃在子世界坐标）按世界坐标补查。 */
    private List<LivingEntity> explosionVictims(Level level, double radius) {
        List<LivingEntity> victims = new ArrayList<>(entitiesInRadius(level, radius));
        if (level instanceof ServerLevel sl) {
            for (LivingEntity downed : com.classfront.classfrontmod.match.DownedManager.get()
                    .downedPlayersInRadius(sl, position(), radius)) {
                if (!victims.contains(downed)) {
                    victims.add(downed);
                }
            }
        }
        return victims;
    }

    /** 到受害者的距离：倒地玩家的实体坐标在子世界，必须用布娃娃世界坐标。 */
    private double distToVictim(LivingEntity victim) {
        if (com.classfront.classfrontmod.match.DownedManager.get().isDowned(victim)) {
            return com.classfront.classfrontmod.match.DownedManager.get().worldPos(victim).distanceTo(position());
        }
        return victim.distanceTo(this);
    }

    /** 燃烧瓶：范围伤害小一点，但会把人点着。 */
    private void fire(Level level) {
        double radius = 3.5D;
        explodeEffect(level, radius, true);
        LivingEntity owner = getOwner() instanceof LivingEntity le ? le : null;
        DamageSource source = owner != null
                ? level.damageSources().explosion(owner, owner)
                : level.damageSources().explosion(this, null);
        MatchTeam mine = teamOf(owner);
        for (LivingEntity victim : explosionVictims(level, radius)) {
            double dist = distToVictim(victim);
            if (mine != null && mine.equals(teamOf(victim)) && !victim.equals(owner)) {
                continue;
            }
            float damage = (float) (7.0F * (1.0 - dist / (radius * 1.25)));
            if (damage >= 1.0F) {
                com.classfront.classfrontmod.match.DownedManager.get().knock(victim, position(), damage * 0.28D);
                victim.hurt(source, damage);
            }
            victim.setRemainingFireTicks(5 * 20);
        }
    }

    /** 闪光弹：范围内敌人（看着它的更久）致盲 + 黑暗。 */
    private void flash(Level level) {
        double radius = 8.0D;
        if (level instanceof ServerLevel server) {
            server.sendParticles(ParticleTypes.FLASH, getX(), getY(), getZ(), 2, 0.2, 0.2, 0.2, 0.0);
        }
        level.playSound(null, getX(), getY(), getZ(), SoundEvents.FIREWORK_ROCKET_BLAST,
                SoundSource.NEUTRAL, 2.0F, 1.2F);
        MatchTeam mine = teamOf(getOwner());
        for (LivingEntity victim : entitiesInRadius(level, radius)) {
            if (mine != null && mine.equals(teamOf(victim)) && !victim.equals(getOwner())) {
                continue;
            }
            double dist = victim.distanceTo(this);
            int ticks = (int) (140 * (1.0 - dist / radius));
            if (ticks < 20) {
                continue;
            }
            victim.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, Math.min(140, ticks), 0));
            victim.addEffect(new MobEffectInstance(MobEffects.DARKNESS, Math.min(100, ticks), 0));
        }
    }

    /** 烟雾：持续喷烟，并给范围内敌人反复续上致盲（模拟看不见）。 */
    private void smokeTick() {
        Level level = level();
        if (level instanceof ServerLevel server && stateTicks % 3 == 0) {
            server.sendParticles(ParticleTypes.LARGE_SMOKE, getX(), getY() + 0.3, getZ(),
                    6, 1.4, 0.8, 1.4, 0.02);
        }
        if (stateTicks % 20 != 0) {
            return;
        }
        MatchTeam mine = teamOf(getOwner());
        for (LivingEntity victim : entitiesInRadius(level, 4.5D)) {
            if (mine != null && mine.equals(teamOf(victim))) {
                continue;   // 别把自己人弄瞎
            }
            victim.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 60, 0));
        }
    }

    /** 医疗绷带：奶范围内的自己人（含自己）。 */
    private void medical(Level level) {
        if (level instanceof ServerLevel server) {
            server.sendParticles(ParticleTypes.HAPPY_VILLAGER, getX(), getY() + 0.3, getZ(),
                    12, 0.8, 0.5, 0.8, 0.02);
        }
        MatchTeam mine = teamOf(getOwner());
        for (LivingEntity entity : entitiesInRadius(level, 4.5D)) {
            if (mine != null && !mine.equals(teamOf(entity))) {
                continue;
            }
            entity.heal(8.0F);
        }
    }

    /** 弹药箱：补满范围内所有人（含敌人，箱子不认阵营）的弹药。 */
    private void ammo(Level level) {
        if (level instanceof ServerLevel server) {
            server.sendParticles(ParticleTypes.CRIMSON_SPORE, getX(), getY() + 0.3, getZ(),
                    12, 0.8, 0.5, 0.8, 0.02);
        }
        for (LivingEntity entity : entitiesInRadius(level, 4.5D)) {
            for (ItemStack stack : heldGuns(entity)) {
                if (stack.getItem() instanceof GunItem gun) {
                    gun.setAmmo(stack, gun.getMagSize());
                    gun.setReserve(stack, gun.getReserveSize());
                    gun.setReloadFinish(stack, 0L);
                }
            }
        }
    }

    private void explodeEffect(Level level, double radius, boolean fire) {
        if (level instanceof ServerLevel server) {
            server.sendParticles(ParticleTypes.EXPLOSION, getX(), getY() + 0.2, getZ(), 2, 0.3, 0.3, 0.3, 0.0);
            server.sendParticles(fire ? ParticleTypes.FLAME : ParticleTypes.SMOKE,
                    getX(), getY() + 0.2, getZ(), 24, radius * 0.4, 0.6, radius * 0.4, 0.05);
        }
        SoundEvent boom = fire ? SoundEvents.FIRECHARGE_USE : SoundEvents.GENERIC_EXPLODE.value();
        level.playSound(null, getX(), getY(), getZ(), boom, SoundSource.NEUTRAL, 4.0F, 1.0F);
    }

    /** 有界查询：半径内的活体（不含旁观者）。 */
    private List<LivingEntity> entitiesInRadius(Level level, double radius) {
        List<LivingEntity> out = new ArrayList<>();
        AABB box = getBoundingBox().inflate(radius);
        for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, box,
                e -> e.isAlive() && !e.isSpectator())) {
            out.add(entity);
        }
        return out;
    }

    private static Iterable<ItemStack> heldGuns(LivingEntity entity) {
        List<ItemStack> stacks = new ArrayList<>(2);
        stacks.add(entity.getMainHandItem());
        stacks.add(entity.getOffhandItem());
        return stacks;
    }

    @Nullable
    private static MatchTeam teamOf(@Nullable Entity entity) {
        if (entity == null) {
            return null;
        }
        return MatchManager.get().mode().teamOf(entity);
    }

    // ---------------------------------------------------------------- 存档

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt(FUSE_KEY, fuse);
        tag.putInt("maxFuse", maxFuse);
        tag.putBoolean("cookedBeyondFuse", cookedBeyondFuse);
        tag.putInt("grenadeState", state);
        tag.putInt("stateTicks", stateTicks);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains(FUSE_KEY)) {
            this.fuse = tag.getInt(FUSE_KEY);
        }
        if (tag.contains("maxFuse")) {
            this.maxFuse = Math.max(1, tag.getInt("maxFuse"));
        }
        this.cookedBeyondFuse = tag.getBoolean("cookedBeyondFuse");
        this.state = tag.getInt("grenadeState");
        this.stateTicks = tag.getInt("stateTicks");
    }
}
