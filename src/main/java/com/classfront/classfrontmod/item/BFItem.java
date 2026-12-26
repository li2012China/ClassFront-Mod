package com.classfront.classfrontmod.item;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * 战斗物品基类，对应 BlockFront 的 {@code uU}。
 *
 * <p>构造时把自己塞进「名字 → 物品」表（对应 BF 的 {@code yq.i}）——
 * 装备模板（{@code class_templates} 那种 JSON）里写的是物品<b>名字</b>而不是注册 id，
 * 解析时靠这张表把名字换回物品。</p>
 *
 * <p>本模组的兵种配装是直接写死在 {@code SoldierClass} 里的（没有走 JSON 模板），
 * 所以这张表主要用于<b>按名字取物品</b>与日志排错，代价几乎为零，保留它。</p>
 */
public class BFItem extends Item {

    private static final Map<String, BFItem> NAME_MAP = new HashMap<>();

    private final String bfName;

    public BFItem(String name, Properties props) {
        super(props);
        this.bfName = name;
        NAME_MAP.put(name, this);
    }

    /** 物品名（与注册名一致）。 */
    public String bfName() {
        return bfName;
    }

    /** 按名字取物品；找不到返回 {@code null}。 */
    @Nullable
    public static BFItem byName(String name) {
        return NAME_MAP.get(name);
    }

    /** 全表（只读），调试用。 */
    public static Map<String, BFItem> nameMap() {
        return Collections.unmodifiableMap(NAME_MAP);
    }

    /**
     * ★ 别让「组件变了」触发原版的换装下压动画。
     *
     * <p>{@code ItemInHandRenderer#tick} 每 tick 拿当前手上的 stack 和上一帧比，
     * 不等就让手持高度掉到 0 再抬回来 —— 也就是「这个东西被换掉了」那一下下压。
     * NeoForge 的默认判定是 {@code !oldStack.equals(newStack)}（<b>连组件一起比</b>），
     * 而我们的物品频繁改 CUSTOM_DATA（手雷拉栓写 {@code bf_primed}、投出后扣数量），
     * <b>每次改动都会被当成换了个东西</b>，手里物品就一直被压下去抬起来。</p>
     *
     * <p>这里只认「真的换了东西」：<b>换了槽位</b>，或<b>同一个槽里换成了别的物品</b>。
     * 单纯组件变化一律不算。</p>
     */
    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged || oldStack.getItem() != newStack.getItem();
    }
}
