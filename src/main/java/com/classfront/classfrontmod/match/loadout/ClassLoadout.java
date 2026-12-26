package com.classfront.classfrontmod.match.loadout;

import com.classfront.classfrontmod.gun.item.GunItem;
import com.classfront.classfrontmod.item.BFItem;
import com.classfront.classfrontmod.item.ModGuns;
import com.classfront.classfrontmod.item.ModItems;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.registries.DeferredItem;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 一个兵种的具体配装模板（对应 BlockFront 的 {@code class_templates} 里的一条）。
 *
 * <p>它<b>只描述</b>「主武器 + 手枪 + 带哪些投掷物」，真正的 {@link Loadout}
 * 由 {@link #build} 现场拼出来。</p>
 *
 * <p>护甲不再按兵种给件数，而是<b>按阵营发一整套四件</b>（头 / 胸 / 腿 / 脚）：
 * {@code teamA == true} → 西装套装，{@code false} → 蓝白校服套装。这样两支队伍
 * 远看就能一眼分清（参考 BF 的阵营配色，只是换成了"套装"而不是染色的皮甲）。</p>
 *
 * <p>物品一律<b>按名字</b>解析（走 {@link BFItem#byName}），不在枚举常量里直接引用
 * {@code DeferredItem} —— 那样会在类初始化阶段就去摸注册表。</p>
 */
public final class ClassLoadout {

    /** 配装里的一项投掷物：<b>物品名 + 数量</b>（对应 BF 的 {@code qr}）。 */
    public record ThrowableSpec(String item, int count) {
    }

    private final String primary;
    private final String secondary;
    private final List<ThrowableSpec> throwables;

    public ClassLoadout(String primary, String secondary, ThrowableSpec... throwables) {
        this.primary = primary;
        this.secondary = secondary;
        this.throwables = List.of(throwables);
    }

    /** 主武器（满弹匣 + 满备弹）的展示用堆 —— 选择屏的 3D 预览直接拿它。 */
    public ItemStack primaryStack() {
        return gun(primary);
    }

    /** 手枪（满弹）的展示用堆。 */
    public ItemStack secondaryStack() {
        return gun(secondary);
    }

    /**
     * 拼出一份 {@link Loadout}（主武 + 手枪 + 战斗刀 + 投掷物 + 阵营护甲套装）。
     *
     * @param teamA {@code true} = TeamA（西装套装）；{@code false} = TeamB（蓝白校服套装）
     */
    public Loadout build(boolean teamA) {
        Loadout loadout = new Loadout();
        ItemStack primaryGun = gun(primary);
        if (!primaryGun.isEmpty()) {
            loadout.setPrimary(primaryGun);
        }
        ItemStack secondaryGun = gun(secondary);
        if (!secondaryGun.isEmpty()) {
            loadout.setSecondary(secondaryGun);
        }
        loadout.setMelee(new ItemStack(ModItems.COMBAT_KNIFE.get()));
        for (ThrowableSpec spec : throwables) {
            ItemStack stack = throwable(spec.item(), spec.count());
            if (!stack.isEmpty()) {
                loadout.add(stack);
            }
        }

        // 阵营护甲：一整套四件（头 → 胸 → 腿 → 脚）
        List<DeferredItem<ArmorItem>> set = teamA ? ModItems.SUIT_SET : ModItems.SCHOOL_SET;
        setArmor(loadout, set);
        return loadout;
    }

    /** 按 头/胸/腿/脚 顺序把一套护甲装进 loadout。 */
    private static void setArmor(Loadout loadout, List<DeferredItem<ArmorItem>> set) {
        // 顺序由 ModItems.SUIT_SET / SCHOOL_SET 保证：0=头 1=胸 2=腿 3=脚
        if (set.size() < 4) {
            return;
        }
        loadout.setHelmet(new ItemStack(set.get(0).get()));
        loadout.setChestplate(new ItemStack(set.get(1).get()));
        loadout.setLeggings(new ItemStack(set.get(2).get()));
        loadout.setBoots(new ItemStack(set.get(3).get()));
    }

    /** 造一把满弹的枪；id 不存在时返回空堆（宁可空手，也不要崩服）。 */
    public static ItemStack gun(@Nullable String id) {
        if (id == null || id.isEmpty()) {
            return ItemStack.EMPTY;
        }
        DeferredItem<GunItem> holder = ModGuns.GUNS.get(id);
        GunItem gun = holder == null ? null : holder.get();
        if (gun == null) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = new ItemStack(gun);
        gun.ensureInitialized(stack);
        gun.setReserve(stack, gun.getReserveSize());
        gun.setReloadFinish(stack, 0L);
        return stack;
    }

    /** 按名字取投掷物并设好数量。 */
    private static ItemStack throwable(String name, int count) {
        BFItem item = BFItem.byName(name);
        if (item == null) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = new ItemStack(item);
        if (count > 1) {
            stack.setCount(Math.min(count, stack.getMaxStackSize()));
        }
        return stack;
    }

    /** 这套配装的投掷物（选择屏展示用）。 */
    public List<ItemStack> throwableStacks() {
        List<ItemStack> out = new ArrayList<>(throwables.size());
        for (ThrowableSpec spec : throwables) {
            ItemStack stack = throwable(spec.item(), spec.count());
            if (!stack.isEmpty()) {
                out.add(stack);
            }
        }
        return out;
    }
}
