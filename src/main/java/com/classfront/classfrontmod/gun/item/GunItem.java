package com.classfront.classfrontmod.gun.item;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.gun.config.GunConfigs;
import com.classfront.classfrontmod.gun.config.SpreadConfig;
import com.classfront.classfrontmod.gun.network.GunAmmoSync;
import com.classfront.classfrontmod.gun.sound.GunSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.SingletonGeoAnimatable;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.animation.AnimatableManager.ControllerRegistrar;
import software.bernie.geckolib.constant.DataTickets;
import software.bernie.geckolib.util.GeckoLibUtil;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.BlockPos;

/**
 * 枪械物品（BlockFront 风格：GeckoLib 模型 + 动画）。
 * 采用链式建造者配置数值；状态（弹量/换弹完成时刻/受潮/射模式）存于
 * DataComponents.CUSTOM_DATA。禁用原版交互：use() 返回 FAIL（射击走自定义输入），
 * hurtEnemy / canAttackBlock 返回 false（枪不是近战）。
 * <p>
 * 模型/动画/贴图按 BlockFront 约定放在 {@code geo/item/<gunId>.geo.json}、
 * {@code animations/item/<gunId>.animation.json}、{@code textures/item/<gunId>.png}。
 */
public class GunItem extends Item implements GeoItem {
    public static final String CONTROLLER = "gun_controller";
    /** 开火动画状态持续时间（tick）；覆盖 fire 动画长度，之后回到 idle。 */
    private static final int FIRE_STATE_TICKS = 6;
    /** 未显式指定备弹时的默认备弹量 = 弹匣容量 × 该倍数（BlockFront 常见 4~6 个弹匣）。 */
    private static final int DEFAULT_MAGS = 4;

    private final String gunId;
    private final ResourceLocation damageId;
    private final ResourceLocation spreadId;
    private final ResourceLocation patternId; // 单弹丸枪可为 null
    private final int pelletCount;
    private final int fireIntervalTicks;
    private final double penetrationLimit;
    private final double maxDistance;
    private final int magSize;
    /** 备弹池容量（BlockFront 两段式弹药：弹匣内 / 备弹总数）。 */
    private final int reserveSize;
    private final int reloadTicks;
    private final boolean fullAuto;
    private final double maxSpreadDeg;
    private final double misfireBaseChance;
    /** 每发垂直后坐力（度，视角抬升）。 */
    private final float recoilPitchDeg;
    /** 每发水平后坐力抖动幅度（度，左右随机）。 */
    private final float recoilYawDeg;

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    /** 客户端侧：动画控制器已处理过的那一次开火（gameTime），用于强制重启连发动画。 */
    private long animFireSeen = Long.MIN_VALUE;

    private GunItem(Builder b) {
        super(b.properties.stacksTo(1));
        this.gunId = b.gunId;
        this.damageId = b.damageId;
        this.spreadId = b.spreadId;
        this.patternId = b.patternId;
        this.pelletCount = b.pelletCount;
        this.fireIntervalTicks = b.fireIntervalTicks;
        this.penetrationLimit = b.penetrationLimit;
        this.maxDistance = b.maxDistance;
        this.magSize = b.magSize;
        this.reserveSize = b.reserveSize > 0 ? b.reserveSize : Math.max(1, b.magSize) * DEFAULT_MAGS;
        this.reloadTicks = b.reloadTicks;
        this.fullAuto = b.fullAuto;
        this.maxSpreadDeg = b.maxSpreadDeg;
        this.misfireBaseChance = b.misfireBaseChance;
        this.recoilPitchDeg = b.recoilPitchDeg;
        this.recoilYawDeg = b.recoilYawDeg;
    }

    public static Builder builder(String gunId, ResourceLocation damageId) {
        return new Builder(gunId, damageId);
    }

    public String getGunId() {
        return gunId;
    }

    // ---- 建造者 ----
    public static final class Builder {
        final String gunId;
        final ResourceLocation damageId;
        ResourceLocation spreadId = GunConfigs.rl("rifle");
        ResourceLocation patternId = null;
        int pelletCount = 1;
        int fireIntervalTicks = 10;
        double penetrationLimit = 1.0;
        double maxDistance = 64;
        int magSize = 30;
        int reserveSize = 0;   // ≤0 表示用默认值 = magSize × DEFAULT_MAGS
        int reloadTicks = 60;
        boolean fullAuto = false;
        double maxSpreadDeg = 4.0;
        double misfireBaseChance = 0.02;
        float recoilPitchDeg = 1.5f;
        float recoilYawDeg = 0.4f;
        Item.Properties properties = new Item.Properties();

        Builder(String gunId, ResourceLocation damageId) {
            this.gunId = gunId;
            this.damageId = damageId;
        }

        public Builder spread(ResourceLocation id) { this.spreadId = id; return this; }
        public Builder pattern(ResourceLocation id) { this.patternId = id; return this; }
        public Builder pelletCount(int n) { this.pelletCount = n; return this; }
        public Builder fireIntervalTicks(int n) { this.fireIntervalTicks = n; return this; }
        public Builder penetrationLimit(double d) { this.penetrationLimit = d; return this; }
        public Builder maxDistance(double d) { this.maxDistance = d; return this; }
        public Builder magSize(int n) { this.magSize = n; return this; }
        /** 备弹池容量；不设则默认 magSize × 4。 */
        public Builder reserveSize(int n) { this.reserveSize = n; return this; }
        public Builder reloadTicks(int n) { this.reloadTicks = n; return this; }
        public Builder fullAuto(boolean b) { this.fullAuto = b; return this; }
        public Builder maxSpreadDeg(double d) { this.maxSpreadDeg = d; return this; }
        public Builder misfireBaseChance(double d) { this.misfireBaseChance = d; return this; }
        public Builder recoil(float pitchDeg, float yawDeg) {
            this.recoilPitchDeg = pitchDeg;
            this.recoilYawDeg = yawDeg;
            return this;
        }
        public Builder properties(Item.Properties p) { this.properties = p; return this; }

        public GunItem build() { return new GunItem(this); }
    }

    // ---- getters ----
    public ResourceLocation getDamageId() { return damageId; }
    public ResourceLocation getSpreadId() { return spreadId; }
    public ResourceLocation getPatternId() { return patternId; }
    public int getPelletCount() { return pelletCount; }
    public int getFireIntervalTicks() { return fireIntervalTicks; }
    public double getPenetrationLimit() { return penetrationLimit; }
    public double getMaxDistance() { return maxDistance; }
    public int getMagSize() { return magSize; }
    public int getReserveSize() { return reserveSize; }
    public int getReloadTicks() { return reloadTicks; }
    public boolean isFullAuto() { return fullAuto; }
    public double getMaxSpreadDeg() { return maxSpreadDeg; }
    public double getMisfireBaseChance() { return misfireBaseChance; }
    public float getRecoilPitchDeg() { return recoilPitchDeg; }
    public float getRecoilYawDeg() { return recoilYawDeg; }

    // ---- 状态（DataComponents.CUSTOM_DATA） ----
    private static final String K_AMMO = "ammo";
    private static final String K_RESERVE = "reserve";
    private static final String K_RELOAD = "reload";
    private static final String K_WET = "wet";
    private static final String K_FIRE = "lastFire";

    /**
     * 本次装弹后弹匣里剩余的子弹数。
     * 新枪（尚无状态数据）视为满弹 —— 否则客户端未初始化时会显示 0 且开不了火。
     */
    public int getAmmo(ItemStack s) {
        CustomData d = s.get(DataComponents.CUSTOM_DATA);
        if (d == null || !d.getUnsafe().contains(K_AMMO)) {
            return magSize;
        }
        return d.getUnsafe().getInt(K_AMMO);
    }

    public void setAmmo(ItemStack s, int n) {
        s.update(DataComponents.CUSTOM_DATA, CustomData.EMPTY, data -> {
            CompoundTag t = data.getUnsafe().copy();
            t.putInt(K_AMMO, Math.max(0, Math.min(magSize, n)));
            return CustomData.of(t);
        });
    }

    /** 备弹池剩余发数（未在弹匣里的子弹）。新枪视为满备弹。 */
    public int getReserve(ItemStack s) {
        CustomData d = s.get(DataComponents.CUSTOM_DATA);
        if (d == null || !d.getUnsafe().contains(K_RESERVE)) {
            return reserveSize;
        }
        return d.getUnsafe().getInt(K_RESERVE);
    }

    public void setReserve(ItemStack s, int n) {
        s.update(DataComponents.CUSTOM_DATA, CustomData.EMPTY, data -> {
            CompoundTag t = data.getUnsafe().copy();
            t.putInt(K_RESERVE, Math.max(0, Math.min(reserveSize, n)));
            return CustomData.of(t);
        });
    }

    public long getReloadFinish(ItemStack s) {
        CustomData d = s.get(DataComponents.CUSTOM_DATA);
        return d == null ? 0 : d.getUnsafe().getLong(K_RELOAD);
    }

    public void setReloadFinish(ItemStack s, long t) {
        s.update(DataComponents.CUSTOM_DATA, CustomData.EMPTY, data -> {
            CompoundTag tag = data.getUnsafe().copy();
            tag.putLong(K_RELOAD, t);
            return CustomData.of(tag);
        });
    }

    public float getWetness(ItemStack s) {
        CustomData d = s.get(DataComponents.CUSTOM_DATA);
        return d == null ? 0f : d.getUnsafe().getFloat(K_WET);
    }

    public void setWetness(ItemStack s, float w) {
        s.update(DataComponents.CUSTOM_DATA, CustomData.EMPTY, data -> {
            CompoundTag tag = data.getUnsafe().copy();
            tag.putFloat(K_WET, w);
            return CustomData.of(tag);
        });
    }

    /** 最近一次开火的 gameTime（驱动开火动画）。 */
    public long getLastFire(ItemStack s) {
        CustomData d = s.get(DataComponents.CUSTOM_DATA);
        // 同样避免 long 溢出（见 GunClientInput 注释）
        return d == null ? Long.MIN_VALUE / 4 : d.getUnsafe().getLong(K_FIRE);
    }

    public void setLastFire(ItemStack s, long t) {
        s.update(DataComponents.CUSTOM_DATA, CustomData.EMPTY, data -> {
            CompoundTag tag = data.getUnsafe().copy();
            tag.putLong(K_FIRE, t);
            return CustomData.of(tag);
        });
    }

    // ---- GeckoLib：模型由 GunGeoModel 提供，这里只负责动画状态机 ----
    @Override
    public void registerControllers(ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, CONTROLLER, 0, this::animPredicate));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    private PlayState animPredicate(AnimationState<GunItem> state) {
        ItemStack stack = state.getData(DataTickets.ITEMSTACK);
        String base = "animation." + gunId + ".";
        Minecraft mc = Minecraft.getInstance();
        long now = mc.level == null ? 0 : mc.level.getGameTime();

        RawAnimation raw;
        if (stack != null && getReloadFinish(stack) > 0) {
            // 换弹：播一次 reload，播完保持末帧，换弹结束自动回 idle
            raw = RawAnimation.begin().thenPlay(base + "reload");
        } else if (stack != null && now - getLastFire(stack) <= FIRE_STATE_TICKS) {
            // 开火：fire 播完后接 idle 循环
            raw = RawAnimation.begin().thenPlay(base + "fire").thenLoop(base + "idle");
            long last = getLastFire(stack);
            if (last != animFireSeen) {
                // 新的一发：强制重启动画（GeckoLib 对相同 RawAnimation 不会自动重启，
                // 否则连发时只会播一次 fire）
                animFireSeen = last;
                state.setAnimation(raw);
                return PlayState.CONTINUE;
            }
        } else {
            raw = RawAnimation.begin().thenLoop(base + "idle");
        }
        return state.setAndContinue(raw);
    }

    // ---- 换弹（玩家与 AI 共用） ----

    /**
     * 开始换弹（服务端执行）。已满弹或换弹中则忽略。
     * 对所有 {@link LivingEntity} 生效：玩家走 R 键，AI 士兵由战斗 Goal 调用。
     */
    public void startReload(LivingEntity owner, ItemStack s) {
        Level level = owner.level();
        // 创造模式备弹为 0 也允许换弹（无限补给，会在换弹完成时补满）
        boolean hasReserve = getReserve(s) > 0 || isCreative(owner);
        if (getAmmo(s) < magSize && hasReserve && getReloadFinish(s) == 0) {
            setReloadFinish(s, level.getGameTime() + reloadTicks);
            // 空仓换弹有单独的一条音（拉栓/压弹动作不同）
            level.playSound(null, owner.getX(), owner.getY() + 1.0D, owner.getZ(),
                    GunSounds.reload(getGunId(), getAmmo(s) <= 0),
                    SoundSource.PLAYERS, 1.0f, 1.0f);
        }
        // 玩家：无论如何都回一次状态，避免客户端 HUD 卡住
        if (owner instanceof Player player) {
            GunAmmoSync.send(player, this, s);
        }
    }

    /**
     * 推进换弹：到达换弹完成时刻则把备弹压进弹匣。
     * 玩家的枪由 {@code inventoryTick} 每 tick 调用；AI 的枪不在玩家背包里，
     * 必须由 {@code RecruitEntity#tick} 自己调用，否则换弹永远不会完成。
     *
     * @return 本次是否完成了换弹
     */
    public boolean tickReload(LivingEntity owner, ItemStack s) {
        long now = owner.level().getGameTime();
        long fin = getReloadFinish(s);
        if (fin <= 0 || now < fin) {
            return false;
        }
        int loaded = getAmmo(s);
        int reserve = getReserve(s);
        // 创造模式：无限补给 —— 但只在备弹彻底打空时补满一整池，
        // 这样 HUD 的备弹数仍会随每次换弹递减（而不是每 tick 被悄悄抹平）
        if (isCreative(owner) && reserve <= 0) {
            reserve = reserveSize;
            setReserve(s, reserve);
        }
        int take = Math.min(magSize - loaded, reserve);
        setAmmo(s, loaded + take);
        setReserve(s, reserve - take);
        setReloadFinish(s, 0);
        if (isCreative(owner) && reserve - take <= 0) {
            setReserve(s, reserveSize);
        }
        return true;
    }

    /** 首次拿到枪时按满弹初始化（BlockFront 发枪即满弹）。返回是否改动过。 */
    public boolean ensureInitialized(ItemStack s) {
        CustomData data = s.get(DataComponents.CUSTOM_DATA);
        if (data != null && data.getUnsafe().contains(K_AMMO)) {
            return false;
        }
        setAmmo(s, magSize);
        return true;
    }

    private static boolean isCreative(LivingEntity owner) {
        return owner instanceof Player player && player.isCreative();
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        // 右键仅用于瞄准（客户端状态），不作为原版使用物品；换弹走 R 键。
        return InteractionResultHolder.fail(player.getItemInHand(hand));
    }

    @Override
    public boolean hurtEnemy(ItemStack s, LivingEntity target, LivingEntity attacker) {
        return false;
    }

    @Override
    public boolean canAttackBlock(BlockState state, Level level, BlockPos pos, Player player) {
        return false; // 枪不是近战工具，左键不破坏方块
    }

    /**
     * ★ 别让「组件变了」触发原版的换装下压动画 —— 也就是「连发时枪在手里一压一抬」的那一下。
     *
     * <p>{@code ItemInHandRenderer#tick} 每 tick 拿当前手上的 stack 和上一帧比，
     * NeoForge 默认判定是 {@code !oldStack.equals(newStack)}（<b>连组件一起比</b>）。
     * 而每打一发我们都要往 CUSTOM_DATA 里写弹药数 / 上次开火 tick / 湿热，
     * <b>每一枪都会被判成「手上的东西被换掉了」</b>，于是每发都播一次换装动画。</p>
     *
     * <p>这里只认「真的换了东西」：<b>换了槽位</b>，或<b>同一个槽里换成了别的物品</b>。</p>
     */
    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged || oldStack.getItem() != newStack.getItem();
    }

    @Override
    public void inventoryTick(ItemStack s, Level level, Entity entity, int slot, boolean selected) {
        if (!(entity instanceof Player player)) {
            return;
        }
        // 首次拿到枪时按满弹初始化（BlockFront 发枪即满弹）
        boolean dirty = ensureInitialized(s);
        if (tickReload(player, s)) {
            dirty = true;
        }
        if (dirty) {
            GunAmmoSync.send(player, this, s);
        }
        float w = getWetness(s);
        boolean inWater = player.isInWater();
        boolean inRain = level.isRainingAt(player.blockPosition());
        if (selected) {
            if (inWater) {
                w += 0.005f;
            } else if (inRain) {
                w += 0.0025f;
            } else {
                w = Math.max(0f, w - 0.002f);
            }
        } else {
            w = Math.max(0f, w - 0.002f);
        }
        setWetness(s, Math.min(1f, w));
    }

    /** 尝试开火：换弹中 / 无弹 / 哑火则失败。客户端本地预测消费弹量。 */
    public boolean tryFire(LivingEntity owner, ItemStack stack) {
        if (getReloadFinish(stack) > 0) {
            return false;
        }
        int ammo = getAmmo(stack);
        if (ammo <= 0) {
            return false;
        }
        float wet = getWetness(stack);
        if (owner.getRandom().nextFloat() < misfireBaseChance + wet * 0.3) {
            return false; // 哑火
        }
        setAmmo(stack, ammo - 1);
        setLastFire(stack, owner.level().getGameTime());
        return true;
    }

    /** 枪械的 AI 作战分类（由伤害曲线 id 推断，决定交战距离 / 点射长度）。 */
    public String category() {
        return damageId == null ? "rifle" : damageId.getPath();
    }

    /** 当前姿态下的散布尺度（角度）= 姿态倍率 × 武器基础散布。 */
    public float poseSpreadScale(Player player) {
        return poseSpreadScale(player, false);
    }

    /**
     * @param aiming 是否机瞄（BlockFront：按住右键）。机瞄用 Aiming 系列散布倍率。
     */
    public float poseSpreadScale(Player player, boolean aiming) {
        SpreadConfig cfg = GunConfigs.SPREAD.get(spreadId);
        double mult = cfg == null ? 1.25
                : cfg.multiplierFor(SpreadConfig.PoseState.from(player, aiming || player.isShiftKeyDown()));
        return (float) (mult * maxSpreadDeg);
    }
}
