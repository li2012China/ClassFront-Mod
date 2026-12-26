package com.classfront.classfrontmod.match.loadout;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.gun.item.GunItem;
import com.classfront.classfrontmod.item.GrenadeItem;
import com.classfront.classfrontmod.item.MeleeItem;
import com.classfront.classfrontmod.item.ThrowableMarker;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 一套战斗配装，对应 BlockFront 的 {@code qn}。
 *
 * <p><b>不要新建 UI 物品栏</b>：它只是一个数据模型，{@link #applyToPlayer} 把 8 个命名字段
 * 按固定映射写进原版 {@link Inventory}，把物品栏「变成」射击游戏的固定槽位。</p>
 *
 * <table>
 *   <caption>固定槽位表</caption>
 *   <tr><td>热键栏 0</td><td>主武器（枪 1）</td><td>按键 1</td></tr>
 *   <tr><td>热键栏 1</td><td>副武器（枪 2）</td><td>按键 2</td></tr>
 *   <tr><td>热键栏 2</td><td>近战（刀 / 刺刀）</td><td>按键 3</td></tr>
 *   <tr><td>热键栏 3..6</td><td>投掷物（按 {@link com.classfront.classfrontmod.item.GrenadeType} 顺序）</td><td>按键 4~7</td></tr>
 *   <tr><td>热键栏 7、8</td><td><b>预留，不要使用</b></td><td>—</td></tr>
 *   <tr><td>副手</td><td>盾牌</td><td>—</td></tr>
 *   <tr><td>头 / 胸 / 腿 / 脚</td><td>4 件护甲</td><td>—</td></tr>
 * </table>
 *
 * <p>★ {@link #MAX_THROWABLES} 是硬上限，超过就 <b>FIFO 挤掉最旧的</b>。
 * 想扩容必须同时改：这个常量、{@link #applyToPlayer} 的 {@code slot > 6}、
 * HUD 的 {@code for (i < 4)}、以及按键号数组 —— 四处一起改。</p>
 */
public final class Loadout {

    /** 投掷物硬上限（BF 的 {@code rV = 4}）。 */
    public static final int MAX_THROWABLES = 4;
    /** 投掷物在热键栏里的起始槽位。 */
    public static final int THROWABLE_FIRST_SLOT = 3;
    /** 投掷物在热键栏里的最后一个槽位（BF 只用 0..6，7/8 预留）。 */
    public static final int THROWABLE_LAST_SLOT = 6;
    /** 热键栏最后一个格子（原版 9 格，所以是 8）。 */
    public static final int HOTBAR_LAST_SLOT = 8;
    /** 预留位起点：第 8 格（下标 7）起，到 {@link #HOTBAR_LAST_SLOT} 都不许放东西。 */
    public static final int RESERVED_FIRST_SLOT = 7;

    private ItemStack primary = ItemStack.EMPTY;
    private ItemStack secondary = ItemStack.EMPTY;
    private ItemStack melee = ItemStack.EMPTY;
    private ItemStack shield = ItemStack.EMPTY;
    private ItemStack helmet = ItemStack.EMPTY;
    private ItemStack chestplate = ItemStack.EMPTY;
    private ItemStack leggings = ItemStack.EMPTY;
    private ItemStack boots = ItemStack.EMPTY;
    private final List<ItemStack> throwables = new ArrayList<>();

    // ---------------------------------------------------------------- 装配

    /**
     * 按物品类型自动分派到对应槽（对应 BF 的 {@code qn.e}）。
     *
     * <p>投掷物进列表；超出 {@link #MAX_THROWABLES} 时<b>最旧的被挤掉</b>（不报错、不溢出）。</p>
     */
    public void add(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        Item item = stack.getItem();
        if (item instanceof GunItem) {
            if (primary.isEmpty()) {
                primary = stack;
            } else {
                secondary = stack;
            }
        } else if (item instanceof MeleeItem) {
            melee = stack;
        } else if (item instanceof ShieldItem) {
            shield = stack;
        } else if (item instanceof ArmorItem armor) {
            switch (armor.getType()) {
                case HELMET -> helmet = stack;
                case CHESTPLATE -> chestplate = stack;
                case LEGGINGS -> leggings = stack;
                case BOOTS -> boots = stack;
            }
        } else if (item instanceof ThrowableMarker) {
            throwables.add(stack);
            if (throwables.size() > MAX_THROWABLES) {
                throwables.removeFirst();   // ★ FIFO 淘汰
            }
        } else {
            ClassFrontMod.LOGGER.error("[loadout] 不知道怎么处理的物品：{}",
                    BuiltInRegistries.ITEM.getKey(item));
        }
    }

    public void setPrimary(ItemStack stack) {
        this.primary = stack == null ? ItemStack.EMPTY : stack;
    }

    public void setSecondary(ItemStack stack) {
        this.secondary = stack == null ? ItemStack.EMPTY : stack;
    }

    public void setMelee(ItemStack stack) {
        this.melee = stack == null ? ItemStack.EMPTY : stack;
    }

    /** 盾牌 → 副手。⚠ 本模组对局中副手是锁死的（右键要留给机瞄），所以默认不填。 */
    public void setShield(ItemStack stack) {
        this.shield = stack == null ? ItemStack.EMPTY : stack;
    }

    public void setHelmet(ItemStack stack) {
        this.helmet = stack == null ? ItemStack.EMPTY : stack;
    }

    public void setChestplate(ItemStack stack) {
        this.chestplate = stack == null ? ItemStack.EMPTY : stack;
    }

    public void setLeggings(ItemStack stack) {
        this.leggings = stack == null ? ItemStack.EMPTY : stack;
    }

    public void setBoots(ItemStack stack) {
        this.boots = stack == null ? ItemStack.EMPTY : stack;
    }

    // ---------------------------------------------------------------- 读取

    public ItemStack getPrimary() {
        return primary;
    }

    public ItemStack getSecondary() {
        return secondary;
    }

    public ItemStack getMelee() {
        return melee;
    }

    public ItemStack getShield() {
        return shield;
    }

    public ItemStack getHelmet() {
        return helmet;
    }

    public ItemStack getChestplate() {
        return chestplate;
    }

    public ItemStack getLeggings() {
        return leggings;
    }

    public ItemStack getBoots() {
        return boots;
    }

    /** 按投掷物类型枚举顺序排序（对应 BF 的 {@code qn.P()}）。 */
    public List<ItemStack> sortedThrowables() {
        List<ItemStack> list = new ArrayList<>(throwables);
        list.sort(Comparator.comparingInt(Loadout::throwableOrder));
        return Collections.unmodifiableList(list);
    }

    private static int throwableOrder(ItemStack stack) {
        if (stack.getItem() instanceof GrenadeItem grenade) {
            return grenade.type().ordinal();
        }
        return 8;   // 非 GrenadeItem 的投掷物排最后
    }

    /** 全部非空物品（护甲按槽装备时用）。 */
    public List<ItemStack> all() {
        List<ItemStack> out = new ArrayList<>(8 + throwables.size());
        addIfNotEmpty(out, primary, secondary, melee, shield, helmet, chestplate, leggings, boots);
        out.addAll(throwables);
        return out;
    }

    private static void addIfNotEmpty(List<ItemStack> out, ItemStack... stacks) {
        for (ItemStack stack : stacks) {
            if (stack != null && !stack.isEmpty()) {
                out.add(stack);
            }
        }
    }

    // ---------------------------------------------------------------- 写入物品栏

    /**
     * 把这套配装写进玩家物品栏（对应 BF 的 {@code pZ.a(ServerLevel, ServerPlayer, qn, boolean)}）。
     *
     * <p>⚠ <b>别照抄 BOT 版</b>：{@code pZ.a(Level, LivingEntity, qn)} 只写主手 + 副手 + 护甲，
     * 而且主手会被连续覆盖（最后只剩近战）—— 那是给 BOT 用的另一条路径。</p>
     *
     * @param keepExisting {@code false} 时先清空整个物品栏（发新套装用）
     */
    public static void applyToPlayer(@Nullable Level level, ServerPlayer player, Loadout loadout,
                                     boolean keepExisting) {
        if (level == null || level.isClientSide()) {
            return;
        }
        Inventory inv = player.getInventory();
        if (!keepExisting) {
            inv.clearContent();
        }
        if (!loadout.primary.isEmpty()) {
            inv.setItem(0, loadout.primary.copy());
        }
        if (!loadout.secondary.isEmpty()) {
            inv.setItem(1, loadout.secondary.copy());
        }
        if (!loadout.melee.isEmpty()) {
            inv.setItem(2, loadout.melee.copy());
        }
        if (!loadout.shield.isEmpty()) {
            player.setItemInHand(InteractionHand.OFF_HAND, loadout.shield.copy());
        }
        int slot = THROWABLE_FIRST_SLOT;
        for (ItemStack throwable : loadout.sortedThrowables()) {
            if (throwable == null || throwable.isEmpty()) {
                continue;
            }
            while (slot <= THROWABLE_LAST_SLOT && !inv.getItem(slot).isEmpty()) {
                slot++;
            }
            if (slot > THROWABLE_LAST_SLOT) {
                break;                 // ★ 只允许 3..6，多出来的投掷物直接丢掉
            }
            inv.setItem(slot, throwable.copy());
            slot++;
        }
        // 护甲按槽装备（护甲槽不在 Inventory 的热键栏里，要用 setItemSlot）
        for (ItemStack stack : loadout.all()) {
            if (stack.getItem() instanceof ArmorItem armor) {
                player.setItemSlot(armor.getEquipmentSlot(), stack.copy());
            }
        }
        player.containerMenu.broadcastChanges();
    }
}
