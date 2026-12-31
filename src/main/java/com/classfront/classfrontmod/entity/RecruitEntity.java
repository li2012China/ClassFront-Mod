package com.classfront.classfrontmod.entity;

import com.classfront.classfrontmod.entity.ai.gun.RecruitGunProfile;
import com.classfront.classfrontmod.entity.ai.gun.RecruitLoadout;
import com.classfront.classfrontmod.entity.bot.BotAwareness;
import com.classfront.classfrontmod.entity.bot.BotAwarenessTarget;
import com.classfront.classfrontmod.entity.bot.BotAvoidGrenadeGoal;
import com.classfront.classfrontmod.entity.bot.BotClass;
import com.classfront.classfrontmod.entity.bot.BotClimbGoal;
import com.classfront.classfrontmod.entity.bot.BotEntityBase;
import com.classfront.classfrontmod.entity.bot.BotExecuteGoal;
import com.classfront.classfrontmod.entity.bot.BotHealAllyGoal;
import com.classfront.classfrontmod.entity.bot.BotReviveGoal;
import com.classfront.classfrontmod.entity.bot.BotObjectiveGoal;
import com.classfront.classfrontmod.entity.bot.BotOpenDoorGoal;
import com.classfront.classfrontmod.entity.bot.BotReloadGoal;
import com.classfront.classfrontmod.entity.bot.BotShootGoal;
import com.classfront.classfrontmod.entity.bot.BotTargetMemory;
import com.classfront.classfrontmod.entity.bot.BotThrowGoal;
import com.classfront.classfrontmod.entity.FengyoujingProjectile;
import com.classfront.classfrontmod.entity.ThrownGrenadeEntity;
import com.classfront.classfrontmod.gun.item.GunItem;
import com.classfront.classfrontmod.item.FengyoujingItem;
import com.classfront.classfrontmod.item.GrenadeItem;
import com.classfront.classfrontmod.item.MeleeItem;
import com.classfront.classfrontmod.gun.sound.GunSounds;
import com.classfront.classfrontmod.match.DominationGameMode;
import com.classfront.classfrontmod.match.MatchTeam;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.classfront.classfrontmod.match.EntitySoundPacket;
import com.classfront.classfrontmod.match.MatchNetwork;
import com.classfront.classfrontmod.match.MatchTeam;
import com.classfront.classfrontmod.match.voices.BotVoiceLoader;
import com.classfront.classfrontmod.match.voices.VoicePack;
import com.classfront.classfrontmod.sound.BotVoiceSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * 会战斗的 AI 士兵 —— 对应 BlockFront 的 {@code nK}（BotSoldier）。
 *
 * <p>整套人机系统已按 BF 的分层重做：</p>
 * <ul>
 *   <li>本体 {@code RecruitEntity} = {@code nK}，继承 {@link BotEntityBase}（= {@code nF}），
 *       由它托管「对局引用」与「对局结束后自动消失」。</li>
 *   <li>行为全部拆成 {@code entity.bot} 包下的 Goal：射击 {@link BotShootGoal}（{@code nR}）、
 *       换弹 {@link BotReloadGoal}（{@code nT}）、推进 {@link BotObjectiveGoal}（{@code nU}）、
 *       医疗 {@link BotHealAllyGoal}（{@code nS}）、躲避 {@link BotAvoidGrenadeGoal}（{@code nP}）。</li>
 *   <li>选敌走 {@link BotAwarenessTarget}（{@code nV}）+ {@link BotAwareness} 感知表：
 *       <b>先发现（感知攒满 60 tick 左右）才锁定</b>，不会露头就秒锁。</li>
 *   <li>{@link BotTargetMemory}（{@code nL}）记住目标最后已知位置，失去视线后还能压制 / 包抄。</li>
 * </ul>
 *
 * <p>开火一律走玩家的枪械管线 {@code GunFire}（BF 的 {@code vN.a(...)}），
 * 所以伤害 / 散布 / 爆头 / 反作弊与真人完全一致。</p>
 */
public class RecruitEntity extends BotEntityBase {

    private static final EntityDataAccessor<Float> DATA_AWARENESS =
            SynchedEntityData.defineId(RecruitEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<String> DATA_TEAM =
            SynchedEntityData.defineId(RecruitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> DATA_CLASS =
            SynchedEntityData.defineId(RecruitEntity.class, EntityDataSerializers.INT);
    /** 张嘴/气泡时长（tick），同步给客户端供渲染。 */
    private static final EntityDataAccessor<Integer> DATA_SPEAKING =
            SynchedEntityData.defineId(RecruitEntity.class, EntityDataSerializers.INT);
    /** 倒地（DBNO）状态：同步给客户端让渲染器把身体放倒在地。 */
    private static final EntityDataAccessor<Boolean> DATA_DOWNED =
            SynchedEntityData.defineId(RecruitEntity.class, EntityDataSerializers.BOOLEAN);

    /** 感知扫描周期（tick）：与 BF 的 {@code oW = 10} 一致。 */
    private static final int AWARENESS_INTERVAL = 10;
    /** 感知的最大距离（格）。 */
    private static final double MAX_SIGHT = 64.0D;
    /** 记仇窗口：近距离脱离视线后保留多久（tick）。 */
    private static final int MEMORY_WINDOW_NEAR = 120;
    /** 记仇窗口：远距离。 */
    private static final int MEMORY_WINDOW_FAR = 90;
    /** 判定「近距离」的距离（格）。 */
    private static final float NEAR_DISTANCE = 16.0F;

    /** 感知表：目标 → 感知值（BF 的 {@code nK.J}）。 */
    private final Map<LivingEntity, BotAwareness> awareness = new HashMap<>();
    /** 目标记忆（BF 的 {@code nL}）。 */
    private final BotTargetMemory memory = new BotTargetMemory(this);
    /** 正在躲避危险（BF 的 {@code bD()}）。服务端专用，不需要同步。 */
    private boolean avoiding;
    private int awarenessTimer;

    // ---- 推进 / 攀爬（给 BotClimbGoal 用，服务端专用） ----------------------
    /** 当前推进目标点（由 {@link BotObjectiveGoal} 写入）。 */
    @Nullable
    private BlockPos objectiveTarget;
    /** 「走路走不通」（据点在楼上），由 {@link BotObjectiveGoal} 写入。 */
    private boolean objectiveBlocked;
    /** 正在爬梯子：置位时 {@link #travel} 会把 jumping 打开，抬升交给原版。 */
    private boolean climbing;

    // ---- 内部武器库（副手永远不拿武器，只把「当前该用的那把」放进主手）--------
    // Bot 没有玩家背包，所以主武器 / 手枪 / 近战 / 投掷物都收在这里，按交战距离挑一把上主手。
    private ItemStack armoryPrimary = ItemStack.EMPTY;   // 主武器（步枪 / 冲锋枪…）
    private ItemStack armoryPistol = ItemStack.EMPTY;    // 手枪（近战 / 室内）
    private ItemStack armoryMelee = ItemStack.EMPTY;     // 近战（刀 / 撬棍）
    private final List<ItemStack> armoryThrowables = new ArrayList<>();  // 投掷物（手雷 / 风油精）

    /** 近战距离（格）：≤ 此距离优先用近战。 */
    private static final float MELEE_RANGE = 2.0F;
    /** 手枪距离（格）：≤ 此距离用手枪，否则主武器。 */
    private static final float PISTOL_RANGE = 12.0F;

    // ---- 投弹（面对躲掩体的「顽固目标」时投掷手雷 / 风油精）-------------------
    /** 投弹距离下限（格）：太近直接压上去，不投。 */
    private static final double THROW_MIN_DIST = 5.0D;
    /** 投弹距离上限（格）：太远投不到。 */
    private static final double THROW_MAX_DIST = 30.0D;
    /** 投完一颗后的冷却（tick），避免每 tick 狂投。 */
    private static final int THROW_COOLDOWN = 80;
    /** 投掷物的重力（MC {@code ThrowableProjectile} 默认重力，每 tick 减 0.03）。 */
    private static final double THROW_GRAVITY = 0.03D;
    /** 投掷物的空气阻力（每 tick × 0.99）。 */
    private static final double THROW_DRAG = 0.99D;
    /** 投弹冷却剩余（服务端）。 */
    private int throwCooldown;

    // ---- AI 语音（复刻 BlockFront nK 的「人机说话」系统）-------------------
    /** 本 Bot 绑定的语音包（服务端）；客户端不需要。 */
    @Nullable
    private VoicePack voicePack;
    /** 个体音高 0.90~1.00，每个 Bot 出生固定一次 —— 一群 AI 同时说话不像同一个人复读。 */
    private final float voicePitch = 1.0F - 0.1F * (float) Math.random();
    /** 短冷却：两次语音最小间隔 2 秒（40 tick）。初值缩短到 0.25~2.5 秒，避免开局长时间没人说话。 */
    private int voiceShortCd = (int) (5.0 + 45.0 * Math.random());
    /** 长冷却：主动语音间隔 2~17 秒；初值 120 = 出生后 6 秒静默，避免开局齐喊。 */
    private int voiceLongCd = 120;
    /** 被动（受伤）语音冷却。 */
    private int voiceHurtCd = 0;
    /** 战吼排队：>0 表示已排队，剩余 tick 到点播放（错峰）。 */
    private int warCryQueued = 0;
    private int warCryTimer = 0;
    /** 入场音延迟（20~60 tick 后播一次）。 */
    private int introDelay = 20 + (int) (Math.random() * 41);
    /** 咳嗽计时（每 80 tick 检查一次火焰/烟雾）。 */
    private int coughTimer = 80;

    public RecruitEntity(EntityType<? extends RecruitEntity> type, Level level) {
        super(type, level);
        this.setPersistenceRequired();
    }

    // ---- 随机中文名 -------------------------------------------------------
    // 每个生成的士兵领一个随机的中文姓名（姓 + 名）。名字只在 finalizeSpawn 时roll 一次，
    // 重进存档保留原名字（customName 会持久化），不会重复随机。
    private static final String[] SURNAMES = {
            "李", "王", "张", "刘", "陈", "杨", "赵", "黄", "周", "吴",
            "徐", "孙", "胡", "朱", "高", "林", "何", "郭", "马", "罗"
    };
    private static final String[] GIVEN_NAMES = {
            "华", "明", "强", "伟", "芳", "秀", "英", "军", "勇", "杰",
            "涛", "斌", "磊", "洋", "艳", "娟", "霞", "平", "刚", "辉",
            "丽", "鹏", "宇", "浩", "晨", "睿", "欣", "悦", "航", "轩",
            "婷", "静", "雪", "宁", "岚", "川", "旭", "凯", "霖", "瑞"
    };

    @Override
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty,
                                        MobSpawnType spawnType, SpawnGroupData spawnData) {
        spawnData = super.finalizeSpawn(level, difficulty, spawnType, spawnData);
        if (this.getCustomName() == null) {
            assignRandomName();
        }
        // 入伍即发枪：主武器一把（必有）+ 手枪一把，收进内部武器库（副手保持空）。
        // 对局生成的 Bot 之后会被 BotSpawner 按武器库再发一次更好的，这里只是兜底。
        if (spawnType != MobSpawnType.CONVERSION && this.armoryPrimary.isEmpty()) {
            ItemStack primary = RecruitGunProfile.randomGun(this.random, RecruitLoadout.Slot.PRIMARY);
            if (!primary.isEmpty()) {
                this.setArmoryGun(RecruitLoadout.Slot.PRIMARY, primary);
            }
            ItemStack sidearm = RecruitGunProfile.randomGun(this.random, RecruitLoadout.Slot.PISTOL);
            if (!sidearm.isEmpty()) {
                this.setArmoryGun(RecruitLoadout.Slot.PISTOL, sidearm);
            }
            this.selectWeaponForCombat();
        }
        return spawnData;
    }

    private void assignRandomName() {
        String surname = SURNAMES[this.random.nextInt(SURNAMES.length)];
        String given;
        if (this.random.nextBoolean()) {
            // 两个字：姓 + 单字名
            given = GIVEN_NAMES[this.random.nextInt(GIVEN_NAMES.length)];
        } else {
            // 三个字：姓 + 双字名（两字不重复）
            String a = GIVEN_NAMES[this.random.nextInt(GIVEN_NAMES.length)];
            String b = GIVEN_NAMES[this.random.nextInt(GIVEN_NAMES.length)];
            for (int tries = 0; tries < 4 && b.equals(a); tries++) {
                b = GIVEN_NAMES[this.random.nextInt(GIVEN_NAMES.length)];
            }
            given = a + b;
        }
        this.setCustomName(Component.literal(surname + given));
        this.setCustomNameVisible(true);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0D)
                // 移动速度 0.35（BF 原值是 0.6，实测下来 Bot 比玩家快三四倍，明显超速）。
                //
                // 换算关系（1.21.1）：生物每 tick 的加速度 a = (导航 speedModifier × 本属性)²，
                // 稳态位移 ≈ 1.2a 格/tick；玩家是 a = 1.0 × 0.1 = 0.1 → ≈0.12 格/tick。
                // 于是「相对玩家倍速」= (modifier × attr)² / 0.1：
                //   attr 0.6 + modifier 1.0 → 3.6 倍（就是玩家抱怨的那个速度）
                //   attr 0.35 + modifier 1.0 → 1.22 倍（≈ 玩家疾跑）
                //   attr 0.35 + modifier 0.85 → 0.88 倍（推进：比玩家走路略慢）
                .add(Attributes.MOVEMENT_SPEED, 0.35D)
                .add(Attributes.ATTACK_DAMAGE, 3.0D)
                .add(Attributes.FOLLOW_RANGE, 32.0D)
                .add(Attributes.ARMOR, 2.0D);
    }

    @Override
    protected void registerGoals() {
        // 优先级本身就是战术：躲 > 打 > 换弹 > 救人 > 推进 > 捡枪 > 闲逛。
        // 每条 Goal 只在自己该管的时候 canUse()，组合起来就是完整的士兵行为。
        this.goalSelector.addGoal(0, new FloatGoal(this));
        // 用自研的开门 Goal 换掉原版 OpenDoorGoal：原版要先撞上门才开，而且依赖路径上
        // 有门节点（原版 GroundPathNavigation 不把关着的门算进路径 → 永远等不到）。
        this.goalSelector.addGoal(0, new BotOpenDoorGoal(this));
        this.goalSelector.addGoal(0, new BotAvoidGrenadeGoal(this, 8.0F));
        // 投弹：目标躲掩体（看不见但有记忆）时投掷，优先级 0（不抢 LOOK 标志，可与射击并存）
        this.goalSelector.addGoal(0, new BotThrowGoal(this));
        this.goalSelector.addGoal(1, new BotShootGoal(this));
        // 处决：交战不激烈（无目标/无敌威胁）时优先补掉倒地的敌人，优先于换弹与救人
        this.goalSelector.addGoal(1, new BotExecuteGoal(this));
        this.goalSelector.addGoal(2, new BotReloadGoal(this));
        // 倒地队友优先于普通疗伤：先拖到安全处再读条救起（医疗兵 3 秒 / 其他 7 秒）
        this.goalSelector.addGoal(3, new BotReviveGoal(this));
        this.goalSelector.addGoal(3, new BotHealAllyGoal(this));
        // 爬梯子优先于普通推进：它占住 MOVE 时 BotObjectiveGoal 就进不来
        this.goalSelector.addGoal(4, new BotClimbGoal(this));
        this.goalSelector.addGoal(5, new BotObjectiveGoal(this));
        // 注：不再挂 RecruitWeaponPickupGoal —— 对局内禁止人机捡拾任何掉落物（含地上的枪）。
        // 彻底没子弹时的近战兜底（BF 没有，但我们的枪会打空备弹）
        this.goalSelector.addGoal(6, new MeleeAttackGoal(this, 0.9D, false));
        this.goalSelector.addGoal(7, new WaterAvoidingRandomStrollGoal(this, 0.6D));
        this.goalSelector.addGoal(8, new LookAtPlayerGoal(this, Player.class, 8.0F));
        this.goalSelector.addGoal(9, new RandomLookAroundGoal(this));

        // 被打立刻还手；其余走「先发现再锁定」的感知选择器
        this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
        this.targetSelector.addGoal(5, new BotAwarenessTarget(this));
    }

    // ---- 推进目标 / 攀爬 ---------------------------------------------------

    /** 当前推进目标点（{@link BotClimbGoal} 靠它判断「我要去的地方在楼上」）。 */
    @Nullable
    public BlockPos objectiveTarget() {
        return objectiveTarget;
    }

    public void setObjectiveTarget(@Nullable BlockPos target) {
        this.objectiveTarget = target;
    }

    /** 走路走不通（据点在楼上，路径到不了）—— 由 {@link BotObjectiveGoal} 判定。 */
    public boolean isObjectiveBlocked() {
        return objectiveBlocked;
    }

    public void setObjectiveBlocked(boolean blocked) {
        this.objectiveBlocked = blocked;
    }

    public boolean isClimbing() {
        return climbing;
    }

    public void setClimbing(boolean climbing) {
        this.climbing = climbing;
    }

    /**
     * <b>★ 爬梯子的开关就在这里</b>。
     *
     * <p>原版 {@code LivingEntity#handleRelativeFrictionAndCalculateMovement} 里：</p>
     *
     * <pre>
     * if ((horizontalCollision || jumping) &amp;&amp; onClimbable()) {
     *     delta = new Vec3(delta.x, 0.2, delta.z);   // 每 tick 抬 0.2 格
     * }</pre>
     *
     * <p>所以「爬」这件事只需要 {@code jumping == true} + 站在梯子里。
     * 但 {@code jumping} 会被 {@code JumpControl#tick} 每 tick 清掉，
     * 而 Goal 的 tick 又跑在 {@code travel} 之后 —— 唯一可靠的置位时机就是
     * <b>在 {@code super.travel} 之前</b>把它打开。</p>
     */
    @Override
    public void travel(@NotNull Vec3 travelVector) {
        if (climbing && this.onClimbable()) {
            this.setJumping(true);
        }
        super.travel(travelVector);
    }

    // ---- 每 tick：感知 / 记忆 / 配枪 / 换弹 ---------------------------------

    @Override
    protected void tickBot(@Nullable ServerLevel level) {
        // 顺序有讲究：先换枪 → 再推进换弹 → 最后更新感知与记忆，
        // 这样 Goal 在本 tick 看到的就是最新的枪与最新的目标信息。
        if (this.throwCooldown > 0) {
            this.throwCooldown--;
        }
        maintainLoadout();
        tickReload();
        memory.update(this.random);
        if (++awarenessTimer >= AWARENESS_INTERVAL) {
            awarenessTimer = 0;
            tickAwareness();
        }
        tickVoice();
        tickCough();
    }

    /** 感知维护（BF 的 {@code nK.cM()}）：推进每个已知目标的感知值，过期就忘掉。 */
    private void tickAwareness() {
        Iterator<Map.Entry<LivingEntity, BotAwareness>> it = awareness.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<LivingEntity, BotAwareness> entry = it.next();
            LivingEntity target = entry.getKey();
            BotAwareness value = entry.getValue();
            if (target == null || !target.isAlive() || target.isRemoved()) {
                it.remove();
                continue;
            }
            float dist = this.distanceTo(target);
            int window = dist < NEAR_DISTANCE ? MEMORY_WINDOW_NEAR : MEMORY_WINDOW_FAR;
            boolean visible = dist <= MAX_SIGHT && customLineOfSight(target);
            value.scan(visible);
            if (value.expired(window)) {
                it.remove();
            }
        }
        float best = 0.0F;
        for (BotAwareness value : awareness.values()) {
            best = Math.max(best, value.progress());
        }
        setAwarenessProgress(best);
    }

    /** AI 的枪不在玩家背包里，换弹完成必须由实体自己推进（两手都要推进）。 */
    private void tickReload() {
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = this.getItemInHand(hand);
            if (stack.getItem() instanceof GunItem gun) {
                gun.ensureInitialized(stack);
                gun.tickReload(this, stack);
            }
        }
    }

    // ---- 武器库存取（副手永远空，只把该用的那把放主手）---------------------

    /** 把一把枪收进武器库对应槽（主武器 / 手枪）。 */
    public void setArmoryGun(RecruitLoadout.Slot slot, ItemStack stack) {
        if (slot == RecruitLoadout.Slot.PISTOL) {
            this.armoryPistol = stack == null ? ItemStack.EMPTY : stack.copy();
        } else {
            this.armoryPrimary = stack == null ? ItemStack.EMPTY : stack.copy();
        }
    }

    /** 把一把近战武器收进武器库。 */
    public void setArmoryMelee(ItemStack stack) {
        this.armoryMelee = stack == null || stack.isEmpty() ? ItemStack.EMPTY : stack.copy();
    }

    /** 往武器库塞一颗投掷物（超过上限 FIFO 挤掉最旧的）。 */
    public void addArmoryThrowable(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        this.armoryThrowables.add(stack.copy());
        while (this.armoryThrowables.size() > 4) {
            this.armoryThrowables.removeFirst();
        }
    }

    /** 武器库里是否还有投掷物。 */
    public boolean hasThrowable() {
        return !this.armoryThrowables.isEmpty();
    }

    /** 取走一颗投掷物（FIFO，取出后从武器库移除）。 */
    @NotNull
    public ItemStack takeOneThrowable() {
        if (this.armoryThrowables.isEmpty()) {
            return ItemStack.EMPTY;
        }
        return this.armoryThrowables.removeFirst();
    }

    // ---- 配枪：按交战距离选主手武器 ---------------------------------------

    /** 配枪维护周期（tick）。 */
    private static final int LOADOUT_INTERVAL = 8;
    private int loadoutTimer;

    /** 周期性的配枪维护：按与目标的距离挑一把武器上主手。 */
    private void maintainLoadout() {
        if (--loadoutTimer > 0) {
            return;
        }
        loadoutTimer = LOADOUT_INTERVAL;
        selectWeaponForCombat();
    }

    /**
     * 按与目标的距离挑选当前主手武器，并放进主手（副手保持空）：
     * ≤ {@link #MELEE_RANGE} 且手里有近战 → 近战；
     * ≤ {@link #PISTOL_RANGE} 且手里有手枪 → 手枪；
     * 否则 → 主武器。所选枪若彻底打空则回退到别的可用武器。
     */
    public void selectWeaponForCombat() {
        LivingEntity target = this.getTarget();
        double dist;
        if (target != null && target.isAlive()) {
            dist = this.distanceTo(target);
        } else if (this.targetMemory().has()) {
            dist = this.position().distanceTo(this.targetMemory().position());
        } else {
            dist = Double.MAX_VALUE;
        }
        ItemStack chosen;
        if (dist <= MELEE_RANGE && !this.armoryMelee.isEmpty()) {
            chosen = this.armoryMelee;
        } else if (dist <= PISTOL_RANGE && !this.armoryPistol.isEmpty()) {
            chosen = this.armoryPistol;
        } else {
            chosen = this.armoryPrimary;
        }
        chosen = bestUsable(chosen);
        if (chosen.isEmpty()) {
            return;   // 什么都没有：两手都空着，交给近战兜底 Goal
        }
        ItemStack cur = this.getMainHandItem();
        // 仅在确实需要更换时才动主手，避免每 tick 抖动
        if (!ItemStack.isSameItemSameComponents(cur, chosen)) {
            this.setItemInHand(InteractionHand.MAIN_HAND, chosen.copy());
        }
        // 副手永远不留武器
        if (!this.getOffhandItem().isEmpty()) {
            this.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        }
    }

    /** 选中的武器若彻底打空（枪且没弹也没备弹），按 手枪 → 主武器 → 近战 回退。 */
    private ItemStack bestUsable(ItemStack preferred) {
        if (preferred.isEmpty()) {
            return fallbackWeapon();
        }
        if (preferred.getItem() instanceof GunItem gun) {
            if (gun.getAmmo(preferred) <= 0 && gun.getReserve(preferred) <= 0) {
                return fallbackWeapon();
            }
        }
        return preferred;
    }

    /** 回退顺序：手枪 → 主武器 → 近战（近战永远可用）。 */
    @NotNull
    private ItemStack fallbackWeapon() {
        if (!this.armoryPistol.isEmpty()
                && (gunHasAmmo(this.armoryPistol) || this.armoryPrimary.isEmpty())) {
            return this.armoryPistol;
        }
        if (!this.armoryPrimary.isEmpty()) {
            return this.armoryPrimary;
        }
        if (!this.armoryPistol.isEmpty()) {
            return this.armoryPistol;
        }
        return this.armoryMelee;
    }

    private static boolean gunHasAmmo(ItemStack stack) {
        if (!(stack.getItem() instanceof GunItem gun)) {
            return false;
        }
        return gun.getAmmo(stack) > 0 || gun.getReserve(stack) > 0;
    }

    /**
     * 捡起地上的一把枪（只有比当前同槽的好才会真的换）：旧枪丢在原地。
     * 注意：捡来的枪收进武器库，不再占副手。
     *
     * @return 是否完成了换装
     */
    public boolean tryTakeWeapon(@Nullable ItemEntity itemEntity) {
        if (this.level().isClientSide || itemEntity == null || !itemEntity.isAlive()) {
            return false;
        }
        ItemStack stack = itemEntity.getItem();
        if (stack.isEmpty() || !(stack.getItem() instanceof GunItem gun)) {
            return false;
        }
        RecruitLoadout.Slot slot = RecruitLoadout.slotOf(gun);
        ItemStack current = slot == RecruitLoadout.Slot.PISTOL ? this.armoryPistol : this.armoryPrimary;
        if (!RecruitLoadout.better(stack, current)) {
            return false;
        }
        ItemStack take = stack.copy();
        take.setCount(1);
        gun.ensureInitialized(take);
        ItemStack old = current.copy();

        this.setArmoryGun(slot, take);
        if (!old.isEmpty()) {
            this.spawnAtLocation(old);
        }
        stack.shrink(1);
        if (stack.isEmpty()) {
            itemEntity.discard();
        }
        this.swing(InteractionHand.MAIN_HAND);
        SoundEvent equip = GunSounds.equip(gun.getGunId());
        if (equip != null) {
            this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                    equip, SoundSource.PLAYERS, 0.8F, 1.0F);
        }
        return true;
    }

    /** 手里是否有一把可用的枪（主手有枪 / 有弹或有备弹）。 */
    public boolean hasGun() {
        ItemStack stack = this.getMainHandItem();
        if (!(stack.getItem() instanceof GunItem gun)) {
            return false;
        }
        return gun.getAmmo(stack) > 0 || gun.getReserve(stack) > 0;
    }

    // ---- 投弹：面对「顽固目标」（躲掩体 / 看不见但有记忆位置）时投掷 --------------

    /** 队列里最前面那颗投掷物的物品（不取出）。 */
    @NotNull
    public ItemStack peekThrowable() {
        return this.armoryThrowables.isEmpty() ? ItemStack.EMPTY : this.armoryThrowables.get(0);
    }

    /** 投弹冷却剩余（tick）。 */
    public int throwCooldown() {
        return this.throwCooldown;
    }

    /**
     * 朝世界坐标 {@code target} 投掷武器库里最前面那颗投掷物（手雷 / 风油精），
     * 通过弹道模拟算出「正确的角度与力度」让它落在该点附近。
     *
     * <p>只在服务端生效；投出后入冷却，避免每 tick 狂投。冷却由 {@link #tickBot} 递减。</p>
     *
     * @return 是否真的投了出去
     */
    public boolean throwStoredAt(@NotNull Vec3 target) {
        if (this.level().isClientSide || !this.hasThrowable()) {
            return false;
        }
        ItemStack taken = this.takeOneThrowable();
        if (taken.isEmpty()) {
            return false;
        }
        Level level = this.level();
        Vec3 eye = this.getEyePosition();
        double[] sol = solveThrow(eye, target);
        double speed = sol[0];
        double elev = sol[1];
        double yaw = sol[2];
        double cy = Math.cos(elev);
        double sx = Math.sin(yaw) * cy;
        double sy = Math.sin(elev);
        double sz = Math.cos(yaw) * cy;
        net.minecraft.world.item.Item item = taken.getItem();
        if (item instanceof GrenadeItem grenade) {
            ThrownGrenadeEntity entity = new ThrownGrenadeEntity(this, level);
            entity.setItem(new ItemStack(grenade));
            entity.setOwner(this);
            entity.setFuse(GrenadeItem.FUSE_TICKS);
            // 稍微烹饪：落地后更快炸，逼出躲掩体的顽固目标
            entity.setRemainingFuse(Math.max(20, GrenadeItem.FUSE_TICKS - 30));
            entity.shoot(sx, sy, sz, (float) speed, 0.0F);
            level.addFreshEntity(entity);
            level.playSound(null, this.getX(), this.getY(), this.getZ(),
                    grenade.throwSound(), SoundSource.PLAYERS, 1.0F, 0.9F);
        } else if (item instanceof FengyoujingItem) {
            FengyoujingProjectile entity = new FengyoujingProjectile(this, level);
            entity.setItem(new ItemStack(item));
            entity.setOwner(this);
            entity.shoot(sx, sy, sz, (float) speed, 0.0F);
            level.addFreshEntity(entity);
            level.playSound(null, this.getX(), this.getY(), this.getZ(),
                    net.minecraft.sounds.SoundEvents.SNOWBALL_THROW, SoundSource.NEUTRAL, 0.5F, 0.4F);
        } else {
            // 不认识的投掷物：原样丢回武器库，别弄丢
            this.addArmoryThrowable(taken);
            return false;
        }
        this.throwCooldown = THROW_COOLDOWN;
        return true;
    }

    /**
     * 弹道反解：在（仰角, 力度）网格上搜索，挑出飞行轨迹离目标最近的一组解。
     * 仰角取 25°~70°（高空抛射，能越过掩体），力度取 0.6~2.0（与 {@code GrenadeItem.MAX_POWER} 一致）。
     */
    private static double[] solveThrow(@NotNull Vec3 eye, @NotNull Vec3 target) {
        double dx = target.x - eye.x;
        double dz = target.z - eye.z;
        double flat = Math.sqrt(dx * dx + dz * dz);
        double yaw = flat < 1e-4 ? 0.0D : Math.atan2(dx, dz);
        double best = Double.MAX_VALUE;
        double bestSpeed = 1.0D;
        double bestElev = Math.toRadians(45.0D);
        for (int e = 25; e <= 70; e += 5) {
            double elev = Math.toRadians(e);
            for (double speed = 0.6D; speed <= 2.0001D; speed += 0.05D) {
                double d = simulateClosest(eye, target, yaw, elev, speed);
                if (d < best) {
                    best = d;
                    bestSpeed = speed;
                    bestElev = elev;
                }
            }
        }
        return new double[]{bestSpeed, bestElev, yaw};
    }

    /** 模拟一次投掷（纯弹道，忽略方块），返回轨迹离目标的最近距离。 */
    private static double simulateClosest(@NotNull Vec3 eye, @NotNull Vec3 target,
                                          double yaw, double elev, double speed) {
        double cy = Math.cos(elev);
        double vx = Math.sin(yaw) * cy * speed;
        double vy = Math.sin(elev) * speed;
        double vz = Math.cos(yaw) * cy * speed;
        double x = eye.x, y = eye.y, z = eye.z;
        double best = Double.MAX_VALUE;
        for (int i = 0; i < 240; i++) {
            vx *= THROW_DRAG; vy *= THROW_DRAG; vz *= THROW_DRAG;
            vy -= THROW_GRAVITY;
            x += vx; y += vy; z += vz;
            double dd = (x - target.x) * (x - target.x)
                    + (y - target.y) * (y - target.y)
                    + (z - target.z) * (z - target.z);
            if (dd < best) {
                best = dd;
            }
            if (y < target.y - 12.0D) {
                break;   // 已经落到目标下方很多，没必要继续
            }
        }
        return Math.sqrt(best);
    }

    // ---- 感知 / 目标记忆 ---------------------------------------------------

    /** 感知表（BF 的 {@code nK.J}）。{@link BotAwarenessTarget} 往里登记，本类负责推进。 */
    @NotNull
    public Map<LivingEntity, BotAwareness> awareness() {
        return awareness;
    }

    /** 目标记忆（BF 的 {@code nL}）。 */
    @NotNull
    public BotTargetMemory targetMemory() {
        return memory;
    }

    /** 0.0 - 1.0 的「察觉进度」，同步给客户端供 HUD 画探测条。 */
    public float getAwarenessProgress() {
        return this.entityData.get(DATA_AWARENESS);
    }

    public void setAwarenessProgress(float progress) {
        this.entityData.set(DATA_AWARENESS, progress);
    }

    /**
     * 自写的视线判定（BF 的 {@code nK.hasLineOfSight}）：<b>能透过玻璃这类不遮挡的方块</b>。
     *
     * <p>先走一次原版快路径（多数情况直接返回），只有被挡住时才做一次忽略
     * {@code canOcclude() == false} 方块（玻璃 / 玻璃板 / 栏杆）的遍历 ——
     * 于是 Bot 能隔着窗户发现敌人，而墙依然挡视线。</p>
     */
    public boolean customLineOfSight(@NotNull Entity target) {
        if (target.level() != this.level()) {
            return false;
        }
        Vec3 from = new Vec3(this.getX(), this.getEyeY(), this.getZ());
        Vec3 to = new Vec3(target.getX(), target.getEyeY(), target.getZ());
        if (to.distanceTo(from) > MAX_SIGHT) {
            return false;
        }
        if (this.hasLineOfSight(target)) {
            return true;
        }
        Level level = this.level();
        ClipContext context = new ClipContext(from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, this);
        Boolean blocked = BlockGetter.<Boolean, ClipContext>traverseBlocks(from, to, context, (ctx, pos) -> {
            BlockState state = level.getBlockState(pos);
            if (state.isAir() || !state.canOcclude()) {
                return null;            // 空气 / 玻璃这类不遮挡的：看得穿
            }
            return Boolean.TRUE;
        }, ctx -> Boolean.FALSE);
        return !Boolean.TRUE.equals(blocked);
    }

    // ---- 阵营 / 兵种 ------------------------------------------------------

    /** 所属阵营 id；空串表示无阵营（自由玩法）。 */
    public String getTeamName() {
        return this.entityData.get(DATA_TEAM);
    }

    public void setTeamName(@Nullable String team) {
        this.entityData.set(DATA_TEAM, team == null ? "" : team);
    }

    public boolean hasTeam() {
        return !getTeamName().isEmpty();
    }

    /** 兵种（决定会不会治疗队友）。 */
    @NotNull
    public BotClass botClass() {
        return BotClass.byId(this.entityData.get(DATA_CLASS));
    }

    public void setBotClass(@NotNull BotClass botClass) {
        this.entityData.set(DATA_CLASS, botClass.id());
    }

    public boolean isAvoiding() {
        return avoiding;
    }

    public void setAvoiding(boolean avoiding) {
        this.avoiding = avoiding;
    }

    /** 这个实体是我的队友吗（同队 AI 或同队真人）。 */
    public boolean isAlly(@NotNull LivingEntity other) {
        if (other == this) {
            return true;
        }
        String mine = getTeamName();
        if (mine.isEmpty()) {
            return false;
        }
        if (other instanceof RecruitEntity bot) {
            return mine.equals(bot.getTeamName());
        }
        if (other instanceof Player player) {
            DominationGameMode mode = match();
            if (mode == null) {
                return false;
            }
            MatchTeam team = mode.players().getTeam(player.getUUID());
            return team != null && team.getName().equals(mine);
        }
        return false;
    }

    /**
     * 谁能被打（BF 的 {@code nK.canAttack}）。
     *
     * <p><b>有阵营</b>（对局中）：敌方 AI 与敌方真人；创造 / 旁观的真人一律排除。</p>
     * <p><b>无阵营</b>（自由玩法）：只打怪物，绝不碰同类与玩家。</p>
     */
    @Override
    public boolean canAttack(@NotNull LivingEntity target) {
        if (target == this || !target.isAlive() || target.tickCount <= 40) {
            return false;
        }
        String mine = getTeamName();
        if (target instanceof RecruitEntity other) {
            if (mine.isEmpty()) {
                return false;
            }
            String theirs = other.getTeamName();
            return !theirs.isEmpty() && !mine.equals(theirs);
        }
        if (target instanceof Player player) {
            if (player.isSpectator() || player.isCreative() || mine.isEmpty()) {
                return false;
            }
            DominationGameMode mode = match();
            if (mode == null || !matchActive()) {
                return false;
            }
            MatchTeam team = mode.players().getTeam(player.getUUID());
            return team != null && !team.getName().equals(mine);
        }
        return target instanceof Monster;
    }

    // ---- 数据同步 / 存档 ---------------------------------------------------

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_AWARENESS, 0.0F);
        builder.define(DATA_TEAM, "");
        builder.define(DATA_CLASS, BotClass.RIFLEMAN.id());
        builder.define(DATA_SPEAKING, 0);
        builder.define(DATA_DOWNED, false);
    }

    // ---- 倒地（DBNO，见 DownedManager）--------------------------------------

    /** 是否处于倒地待救状态（客户端渲染器据此把模型放平）。 */
    public boolean isBotDowned() {
        return this.entityData.get(DATA_DOWNED);
    }

    public void setBotDowned(boolean downed) {
        this.entityData.set(DATA_DOWNED, downed);
    }

    /** 进入倒地：停火、停步、禁用 AI（不再开火 / 追击 / 占点），等待队友救援或敌人处决。 */
    public void enterDowned() {
        setBotDowned(true);
        setNoAi(true);
        setTarget(null);
        resetCombatMemory();
        getNavigation().stop();
        setDeltaMovement(Vec3.ZERO);
    }

    /** 被救起 / 移除倒地状态：恢复 AI 继续战斗。 */
    public void exitDowned() {
        if (isBotDowned()) {
            setBotDowned(false);
        }
        setNoAi(false);
    }

    /** 仅清理倒地标记（单位已死亡 / 被移除时使用，避免误开 AI）。 */
    public void exitDownedQuiet() {
        if (isBotDowned()) {
            setBotDowned(false);
        }
    }

    /** 倒地时向附近玩家广播求救语音（本阵营语音包的受伤声，没有则退回通用求救声）。 */
    public void callForHelpVoice() {
        if (level().isClientSide) {
            return;
        }
        ResourceLocation soundId = BotVoiceSounds.SHARED_PANIC.getId();
        try {
            if (this.voicePack != null && this.voicePack.hurtSound() != null) {
                soundId = this.voicePack.hurtSound();
            }
        } catch (Throwable ignored) {
        }
        sendVoice(soundId, 2.0F, 0);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("ClassFrontTeam", getTeamName());
        tag.putInt("ClassFrontClass", botClass().id());
        net.minecraft.core.HolderLookup.Provider access = this.level().registryAccess();
        CompoundTag loadout = new CompoundTag();
        // ★ 1.21.1 的 ItemStack#save 对空堆直接抛 IllegalStateException（Cannot encode empty ItemStack）。
        //   Sable 的生物布娃娃客户端提取会 saveWithoutId 整个实体来拷变体数据，空堆会让其崩掉、尸体不出现。
        //   这里空堆直接写空 compound，读档用 parseOptional 兼容。
        loadout.put("primary", saveStack(this.armoryPrimary, access));
        loadout.put("pistol", saveStack(this.armoryPistol, access));
        loadout.put("melee", saveStack(this.armoryMelee, access));
        net.minecraft.nbt.ListTag thrown = new net.minecraft.nbt.ListTag();
        for (ItemStack s : this.armoryThrowables) {
            if (!s.isEmpty()) {
                thrown.add(s.save(access, new CompoundTag()));
            }
        }
        loadout.put("throwables", thrown);
        tag.put("ClassFrontLoadout", loadout);
    }

    private static net.minecraft.nbt.Tag saveStack(ItemStack stack, net.minecraft.core.HolderLookup.Provider access) {
        return stack.isEmpty() ? new CompoundTag() : stack.save(access, new CompoundTag());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        setTeamName(tag.getString("ClassFrontTeam"));
        setBotClass(BotClass.byId(tag.getInt("ClassFrontClass")));
        if (tag.contains("ClassFrontLoadout")) {
            net.minecraft.core.HolderLookup.Provider access = this.level().registryAccess();
            CompoundTag loadout = tag.getCompound("ClassFrontLoadout");
            this.armoryPrimary = ItemStack.parseOptional(access, loadout.getCompound("primary"));
            this.armoryPistol = ItemStack.parseOptional(access, loadout.getCompound("pistol"));
            this.armoryMelee = ItemStack.parseOptional(access, loadout.getCompound("melee"));
            this.armoryThrowables.clear();
            if (loadout.contains("throwables")) {
                for (var e : loadout.getList("throwables", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
                    ItemStack s = ItemStack.parseOptional(access, (CompoundTag) e);
                    if (!s.isEmpty()) {
                        this.armoryThrowables.add(s);
                    }
                }
            }
            this.selectWeaponForCombat();
        }
    }

    /**
     * 阵亡不掉落任何物品（对局内「死亡不掉落、禁止捡拾」的一部分）。
     *
     * <p>基类 {@code Mob#dropEquipment} 的掉率是 0，这里连原本的「掉枪」逻辑也一并去掉，
     * 击倒士兵不再掉武器，战场上不会留下可捡的枪。</p>
     */
    @Override
    protected void dropEquipment() {
    }

    /** 目标丢失时清掉记忆（供外部调用，比如对局结束）。 */
    public void forgetTarget() {
        memory.clear();
        awareness.clear();
        setTarget(null);
        setAwarenessProgress(0.0F);
    }

    /** 供调试 / HUD：当前所有被感知到的目标数。 */
    public int awarenessCount() {
        return awareness.size();
    }

    /** 对局结束 / 队伍变更时把感知与目标记忆整个清掉，避免残留旧目标。 */
    public void resetCombatMemory() {
        forgetTarget();
        setAvoiding(false);
    }

    // ---- AI 语音（复刻 BlockFront nK 的「人机说话」系统）-------------------

    /** 出生时由 {@link com.classfront.classfrontmod.entity.bot.BotSpawner} 调用：按阵营绑定一个语音包。 */
    public void assignVoicePack(@Nullable MatchTeam team) {
        this.voicePack = team == null ? null : BotVoiceLoader.voicePackForTeam(team.getName());
    }

    /** 客户端读：张嘴/气泡时长（tick）。 */
    public int getSpeakingTicks() {
        return this.entityData.get(DATA_SPEAKING);
    }

    public void setSpeakingTicks(int ticks) {
        this.entityData.set(DATA_SPEAKING, ticks);
    }

    /** 主入口：播一段主动语音（带冷却门，照 BF 的 speakVoice）。 */
    public void speakVoice(@Nullable ResourceLocation soundId) {
        if (soundId == null || level().isClientSide) {
            return;
        }
        byte mouthTicks = 30;
        if (soundId.toString().contains("bot.go")) {
            if (voiceLongCd > 0) {
                return;                 // 「出发」受长冷却约束，避免频繁喊
            }
            mouthTicks = 15;
        }
        voiceLongCd = (int) (40.0 + 300.0 * Math.random());
        if (voiceShortCd <= 0) {
            voiceShortCd = 40;
            sendVoice(soundId, 1.0F, 0);
            setSpeakingTicks(mouthTicks);
        }
    }

    /** 把一段音效发给附近玩家（跟随实体音效；死亡惨叫等会用 flags 改静态）。 */
    private void sendVoice(ResourceLocation soundId, float volume, int flags) {
        if (!(level() instanceof ServerLevel sl)) {
            return;
        }
        EntitySoundPacket packet = new EntitySoundPacket(soundId, SoundSource.HOSTILE,
                getId(), voicePitch, volume, flags);
        for (ServerPlayer player : sl.players()) {
            if (player.distanceToSqr(this) <= 4096.0D) { // 64 格内才收到
                MatchNetwork.sendTo(player, packet);
            }
        }
    }

    /** 发现敌人（由射击 Goal 起点触发）：近距优先 gasp，否则 spotted。 */
    public void onSpotted(@NotNull Vec3 targetPos) {
        if (voicePack == null || level().isClientSide) {
            return;
        }
        if (targetPos.distanceToSqr(position()) <= 64.0D) {
            if (random.nextFloat() < 0.8F) {
                speakVoice(BotVoiceSounds.SHARED_GASP.getId());
            } else {
                speakVoice(voicePack.spottedSound());
            }
        }
    }

    /** 发现手雷/危险（由躲避 Goal 起点触发）。 */
    public void onGrenadeSpotted() {
        if (voicePack == null || level().isClientSide) {
            return;
        }
        if (random.nextFloat() < 0.4F) {
            speakVoice(BotVoiceSounds.SHARED_PANIC.getId());
        } else {
            speakVoice(voicePack.grenadeSound());
        }
    }

    /** 受伤（由 {@link #hurt} 触发，受被动冷却约束）。 */
    public void onHurtVoice() {
        if (voicePack == null || level().isClientSide) {
            return;
        }
        if (voiceHurtCd <= 0) {
            voiceHurtCd = 15;
            voiceShortCd = 40;
            if (random.nextFloat() < 0.8F) {
                speakVoice(BotVoiceSounds.SHARED_HURT.getId());
            } else {
                speakVoice(voicePack.hurtSound());
            }
        }
    }

    /** 攻击方嘲讽（被击者判定来源是另一个 Bot 时调用）。 */
    public void playTaunt() {
        if (voicePack == null || level().isClientSide) {
            return;
        }
        speakVoice(voicePack.tauntSound());
    }

    /** 换弹开始。 */
    public void onReloadingVoice() {
        if (voicePack == null || level().isClientSide) {
            return;
        }
        speakVoice(voicePack.reloadingSound());
    }

    /** 开始推进（出发）。 */
    public void onGoVoice() {
        if (voicePack == null || level().isClientSide) {
            return;
        }
        speakVoice(voicePack.goSound());
    }

    /** 队友阵亡（8×1×8 范围内，20% 概率由 {@link #die} 调用）。 */
    public void onAllyDied(@NotNull RecruitEntity ally) {
        if (voicePack == null || level().isClientSide) {
            return;
        }
        if (random.nextFloat() < 0.5F) {
            speakVoice(BotVoiceSounds.SHARED_GASP.getId());
        } else {
            speakVoice(voicePack.hurtSound());
        }
    }

    /** 战吼：被点名后延迟播放（错峰 1~5 秒）。 */
    public void queueWarCry(int delayTicks) {
        this.warCryQueued = 1;
        this.warCryTimer = delayTicks;
    }

    /** 每 tick 推进语音冷却与各类触发（服务端）。 */
    private void tickVoice() {
        if (voiceShortCd > 0) {
            voiceShortCd--;
        }
        if (voiceLongCd > 0) {
            voiceLongCd--;
        }
        if (voiceHurtCd > 0) {
            voiceHurtCd--;
        }
        int sp = getSpeakingTicks();
        if (sp > 0) {
            setSpeakingTicks(sp - 1);
        }
        // 入场音（强制播一次：不被开局短冷却吞掉，否则 intro 到点被拦下就永远不播了）
        if (introDelay > 0 && --introDelay == 0 && voicePack != null) {
            voiceShortCd = 0;
            speakVoice(voicePack.introSound());
        }
        // 战吼错峰播放
        if (warCryQueued > 0 && --warCryTimer <= 0) {
            warCryQueued = 0;
            if (voicePack != null) {
                sendVoice(BotVoiceSounds.SHARED_WARCRY.getId(), 2.0F, 0);
                setSpeakingTicks(60);
            }
        }
    }

    /** 每 80 tick：附近有火焰/烟雾区域时咳一声（不占冷却）。 */
    private void tickCough() {
        if (--coughTimer > 0) {
            return;
        }
        coughTimer = 80;
        if (voicePack == null) {
            return;
        }
        AABB box = getBoundingBox().inflate(4.0D);
        boolean bad = !level().getEntitiesOfClass(AreaEffectCloud.class, box).isEmpty();
        if (!bad) {
            BlockPos min = BlockPos.containing(box.minX, box.minY, box.minZ);
            BlockPos max = BlockPos.containing(box.maxX, box.maxY, box.maxZ);
            for (BlockPos p : BlockPos.betweenClosed(min, max)) {
                if (level().getBlockState(p).is(Blocks.FIRE) || level().getBlockState(p).is(Blocks.SOUL_FIRE)) {
                    bad = true;
                    break;
                }
            }
        }
        if (bad) {
            sendVoice(BotVoiceSounds.SHARED_COUGH.getId(), 1.0F, 0);
        }
    }

    @Override
    public boolean hurt(@NotNull DamageSource source, float amount) {
        boolean result = super.hurt(source, amount);
        if (result && !level().isClientSide) {
            onHurtVoice();
            Entity attacker = source.getEntity();
            if (attacker instanceof RecruitEntity other && other != this) {
                other.playTaunt();
            }
        }
        return result;
    }

    @Override
    public void die(@NotNull DamageSource source) {
        if (isBotDowned()) {
            setBotDowned(false);
            setNoAi(false);
        }
        if (!level().isClientSide && voicePack != null) {
            // 死亡惨叫：不走语音包，独立通用音 + flags 6（远距离降级 + 死后不中断）
            ResourceLocation scream = source.is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION)
                    ? BotVoiceSounds.SHARED_SCREAM_EXPLOSION.getId()
                    : BotVoiceSounds.SHARED_SCREAM.getId();
            sendVoice(scream, 4.0F, 6);
            // 通知附近同队 Bot（8×1×8 范围内 20% 概率）
            AABB box = new AABB(getX() - 8, getY() - 1, getZ() - 8, getX() + 8, getY() + 1, getZ() + 8);
            for (RecruitEntity ally : level().getEntitiesOfClass(RecruitEntity.class, box)) {
                if (ally != this && ally.isAlly(this) && ally.voicePack != null && random.nextFloat() < 0.2F) {
                    ally.onAllyDied(this);
                }
            }
        }
        super.die(source);
    }
}
