package com.classfront.classfrontmod.entity.ai.gun;

import com.classfront.classfrontmod.gun.item.GunItem;
import com.classfront.classfrontmod.item.ModGuns;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.registries.DeferredItem;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 一把枪给 AI 用的「战术画像」：交战距离带、点射长度、瞄准速度。
 *
 * <p>数值思路来自 Steve's Army：距离不是硬阈值，而是通过瞄准速率、散布、
 * 点射长度逐层渗透；这里把它的思路压缩成一张按枪械类别查的表，
 * 类别直接取自 {@link GunItem#category()}（即伤害曲线 id），不需要改枪械注册。
 */
public final class RecruitGunProfile {

    /** 理想交战距离下限：比这还近就后撤（贴脸除外，见 CQB）。 */
    public final float minRange;
    /** 理想交战距离上限：比这远就推进。 */
    public final float maxRange;
    /** 硬上限：超过这个距离不开火（再远只推进）。 */
    public final float engageRange;
    /** 一次点射的基准发数。 */
    public final int burstShots;
    /** 点射之间的恢复 tick（越重越长）。 */
    public final int recoveryTicks;
    /** 瞄准质量累积速率（每 tick 向目标值插值的比例）。 */
    public final float aimRate;
    /** 开火所需的最低瞄准质量（起手阈值；续发阈值 = ×0.6）。 */
    public final float fireThreshold;
    /** 压制型武器：更长点射、容忍更低瞄准质量。 */
    public final boolean suppressive;

    RecruitGunProfile(float minRange, float maxRange, float engageRange, int burstShots,
                      int recoveryTicks, float aimRate, float fireThreshold, boolean suppressive) {
        this.minRange = minRange;
        this.maxRange = maxRange;
        this.engageRange = engageRange;
        this.burstShots = burstShots;
        this.recoveryTicks = recoveryTicks;
        this.aimRate = aimRate;
        this.fireThreshold = fireThreshold;
        this.suppressive = suppressive;
    }

    private static final RecruitGunProfile RIFLE = new RecruitGunProfile(14F, 28F, 48F, 2, 14, 0.055F, 0.45F, false);
    private static final RecruitGunProfile CARBINE = new RecruitGunProfile(10F, 22F, 40F, 3, 12, 0.065F, 0.42F, false);
    private static final RecruitGunProfile SMG = new RecruitGunProfile(6F, 14F, 26F, 5, 8, 0.085F, 0.35F, false);
    private static final RecruitGunProfile PISTOL = new RecruitGunProfile(5F, 12F, 22F, 2, 10, 0.075F, 0.40F, false);
    private static final RecruitGunProfile SHOTGUN = new RecruitGunProfile(4F, 10F, 18F, 1, 6, 0.100F, 0.30F, false);
    private static final RecruitGunProfile MG = new RecruitGunProfile(16F, 30F, 56F, 9, 12, 0.045F, 0.38F, true);
    private static final RecruitGunProfile AT = new RecruitGunProfile(15F, 40F, 64F, 1, 30, 0.035F, 0.55F, false);
    private static final RecruitGunProfile FLAME = new RecruitGunProfile(2F, 6F, 9F, 8, 6, 0.120F, 0.20F, true);

    /** 按伤害曲线 id 推断类别。未知类别按步枪处理。 */
    public static RecruitGunProfile of(GunItem gun) {
        String c = gun.category() == null ? "" : gun.category().toLowerCase(Locale.ROOT);
        if (c.contains("mg")) {
            return MG;
        }
        if (c.contains("smg")) {
            return SMG;
        }
        if (c.contains("shotgun")) {
            return SHOTGUN;
        }
        if (c.contains("pistol") || c.contains("revolver") || c.contains("welrod")) {
            return PISTOL;
        }
        if (c.contains("carbine")) {
            return CARBINE;
        }
        if (c.contains("anti_tank")) {
            return AT;
        }
        if (c.contains("none")) {
            return FLAME;
        }
        return gun.isFullAuto() && gun.getMagSize() >= 25 ? MG : RIFLE;
    }

    /** 贴脸距离：进入后不再走位，站定速射（CQB）。 */
    public static final float CQB_RANGE = 5.0F;

    /** 一次点射的实际发数（带随机抖动，避免所有 AI 节奏完全一致）。 */
    public int burstShots(RandomSource rng) {
        int base = burstShots;
        if (suppressive) {
            base += rng.nextInt(4);
        } else if (base > 1) {
            base += rng.nextInt(2) - 0;
        }
        return Math.max(1, base);
    }

    /** 适合发给 AI 的枪（排除喷火器与反坦克这类极端武器）。 */
    private static final List<DeferredItem<GunItem>> AI_POOL = new ArrayList<>();
    /** 按槽位分好的池：0 = 主武器，1 = 手枪。 */
    private static final List<List<DeferredItem<GunItem>>> AI_POOL_BY_SLOT = new ArrayList<>();

    public static List<DeferredItem<GunItem>> aiPool() {
        if (AI_POOL.isEmpty()) {
            for (DeferredItem<GunItem> holder : ModGuns.GUN_LIST) {
                String c = holder.get().category().toLowerCase(Locale.ROOT);
                if (c.contains("anti_tank") || c.contains("none")) {
                    continue;
                }
                AI_POOL.add(holder);
            }
        }
        return AI_POOL;
    }

    /** 指定槽位（主武器 / 手枪）的可用枪械池。 */
    public static List<DeferredItem<GunItem>> aiPool(RecruitLoadout.Slot slot) {
        if (AI_POOL_BY_SLOT.isEmpty()) {
            for (RecruitLoadout.Slot s : RecruitLoadout.Slot.values()) {
                List<DeferredItem<GunItem>> list = new ArrayList<>();
                for (DeferredItem<GunItem> holder : aiPool()) {
                    if (RecruitLoadout.slotOf(holder.get()) == s) {
                        list.add(holder);
                    }
                }
                AI_POOL_BY_SLOT.add(list);
            }
        }
        return AI_POOL_BY_SLOT.get(slot.ordinal());
    }

    /** 随机一把适合 AI 的枪（已装满弹）。 */
    public static ItemStack randomGun(RandomSource rng) {
        List<DeferredItem<GunItem>> pool = aiPool();
        if (pool.isEmpty()) {
            return ItemStack.EMPTY;
        }
        GunItem gun = pool.get(rng.nextInt(pool.size())).get();
        return loaded(gun);
    }

    /** 随机一把指定槽位的枪（已装满弹）。槽位池为空时给 EMPTY。 */
    public static ItemStack randomGun(RandomSource rng, RecruitLoadout.Slot slot) {
        List<DeferredItem<GunItem>> pool = aiPool(slot);
        if (pool.isEmpty()) {
            return ItemStack.EMPTY;
        }
        return loaded(pool.get(rng.nextInt(pool.size())).get());
    }

    private static ItemStack loaded(GunItem gun) {
        ItemStack stack = new ItemStack(gun);
        gun.ensureInitialized(stack);
        return stack;
    }
}
