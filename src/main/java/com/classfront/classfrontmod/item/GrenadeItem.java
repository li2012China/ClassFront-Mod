package com.classfront.classfrontmod.item;

import com.classfront.classfrontmod.entity.ThrownGrenadeEntity;
import com.classfront.classfrontmod.sound.ModSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 手雷 / 投掷物，对应 BlockFront 的 {@code vt}。
 *
 * <p>三段式手感：<b>右键按住拉栓烹饪 → 松手投出</b>（或者左键快投，不烹饪）。
 * 烹饪的 tick 数会传到实体的剩余引信上，所以能「捏」到落地即炸 —— 这是 BF 系
 * 的标志手感，<b>丢了 cooked 就等于白做</b>。</p>
 *
 * <p>四个行为一律禁用（照抄 {@code vt}）：不能右键使用、不能近战、不能挖方块。
 * 否则拿着手雷左键会先挥一下手、右键会触发原版「使用」。</p>
 */
public class GrenadeItem extends BFItem implements ThrowableMarker {

    /** 引信时长（tick）= 4 秒。 */
    public static final int FUSE_TICKS = 80;
    /** 投掷后全局冷却（tick，跨武器：这半秒里既不能再投也不能开枪）。 */
    public static final int THROW_COOLDOWN_TICKS = 10;
    /** 上手（右键）基础力度。 */
    public static final float OVERHAND_POWER = 1.4F;
    /** 下手（潜行 + 右键）基础力度。 */
    public static final float UNDERHAND_POWER = 0.6F;
    /** 力度上限（服务端 clamp）。 */
    public static final float MAX_POWER = 2.0F;
    /** 左键快投的准星最小距离：准星命中点在 0.8 格内就不投（避免糊自己脸）。 */
    public static final double QUICK_THROW_MIN_DISTANCE = 0.8;
    /** 「已拉栓」标记键（{@code DataComponents.CUSTOM_DATA}），驱动 primed 模型。 */
    public static final String PRIMED_KEY = "bf_primed";

    private final GrenadeType type;

    public GrenadeItem(String name, GrenadeType type, Properties props) {
        super(name, props);
        this.type = type;
    }

    public GrenadeType type() {
        return type;
    }

    /** 引信时长（tick）。 */
    public int fuseTicks() {
        return FUSE_TICKS;
    }

    /** 是否可烹饪（绷带 / 弹药箱 / 地雷不能捏）。 */
    public boolean isCookable() {
        return type.cookable();
    }

    /** 拉栓音（{@code item.grenade.pin}）。 */
    public SoundEvent pinSound() {
        return ModSounds.GRENADE_PIN.get();
    }

    /** 投掷音（{@code item.grenade.throw}）。 */
    public SoundEvent throwSound() {
        return ModSounds.GRENADE_THROW.get();
    }

    // ---------------------------------------------------------------- 已拉栓标记

    /** 该堆是否已拉栓（驱动 {@code primed} 模型谓词）。 */
    public static boolean isPrimed(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.getUnsafe().getBoolean(PRIMED_KEY);
    }

    public static void setPrimed(ItemStack stack, boolean primed) {
        stack.update(DataComponents.CUSTOM_DATA, CustomData.EMPTY, data -> {
            CompoundTag tag = data.getUnsafe().copy();
            tag.putBoolean(PRIMED_KEY, primed);
            return CustomData.of(tag);
        });
    }

    // ---------------------------------------------------------------- 服务端投出

    /**
     * 服务端把雷扔出去（消耗 1 个 + 生成实体）。
     *
     * @param power  投掷力度（客户端算好，服务端 clamp 到 {@link #MAX_POWER}）
     * @param cooked 已烹饪 tick 数（{@code > 0} 时把剩余引信压到 {@code fuse - cooked}）
     */
    public void throwGrenade(ServerPlayer player, ItemStack stack, float power, int cooked) {
        Level level = player.level();
        float p = Math.min(power, MAX_POWER);
        level.playSound(null, player.getX(), player.getY(), player.getZ(), throwSound(),
                SoundSource.PLAYERS, 1.0F, 0.9F + 0.2F * level.getRandom().nextFloat());
        if (!player.isCreative()) {
            stack.shrink(1);
        }
        ThrownGrenadeEntity entity = new ThrownGrenadeEntity(player, level);
        entity.setItem(new ItemStack(this));
        entity.setOwner(player);
        entity.setFuse(FUSE_TICKS);
        if (cooked > 0) {
            // ★ 剩余引信 = 总引信 − 已烹饪：捏得越久，落地后炸得越快
            entity.setRemainingFuse(Math.max(1, FUSE_TICKS - Math.min(cooked, FUSE_TICKS)));
            entity.setCookedBeyondFuse(cooked >= FUSE_TICKS);
        }
        entity.shootFromRotation(player, player.getXRot(), player.getYRot(), 0.0F, p * 1.2F, 0.5F);
        level.addFreshEntity(entity);
        player.getCooldowns().addCooldown(this, THROW_COOLDOWN_TICKS);
    }

    // ---------------------------------------------------------------- 行为禁用

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        // 右键只用于烹饪（客户端状态机），不是原版「使用物品」
        return InteractionResultHolder.fail(player.getItemInHand(hand));
    }

    @Override
    public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        return false;
    }

    @Override
    public boolean canAttackBlock(BlockState state, Level level, BlockPos pos, Player player) {
        return false;
    }
}
