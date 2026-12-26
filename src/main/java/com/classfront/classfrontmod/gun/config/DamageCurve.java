package com.classfront.classfrontmod.gun.config;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.Comparator;
import java.util.List;

/**
 * 距离伤害阶梯曲线。按距离升序排列，查询为阶梯函数（不插值）：
 * 取 ≤ 距离 的最近一档的 (damage, headshotDamage)。
 */
public final class DamageCurve {
    public record Entry(double distance, double damage, double headshotDamage) {
        public static final Codec<Entry> CODEC = RecordCodecBuilder.create(in -> in.group(
                Codec.DOUBLE.optionalFieldOf("distance", 0.0).forGetter(Entry::distance),
                Codec.DOUBLE.fieldOf("damage").forGetter(Entry::damage),
                Codec.DOUBLE.optionalFieldOf("damageHeadshot", -1.0).forGetter(Entry::headshotDamage)
        ).apply(in, (d, dm, hm) -> new Entry(d, dm, hm < 0 ? dm : hm)));
    }

    private final List<Entry> entries;

    public DamageCurve(List<Entry> entries) {
        this.entries = entries.stream()
                .sorted(Comparator.comparingDouble(Entry::distance))
                .toList();
    }

    /** 顶层 JSON 为数组。 */
    public static final Codec<DamageCurve> CODEC =
            Codec.list(Entry.CODEC).xmap(DamageCurve::new, c -> c.entries);

    /** 阶梯查询：返回 ≤ dist 最近一档数值。 */
    public double damageAt(double dist, boolean headshot) {
        if (entries.isEmpty()) {
            return 0;
        }
        Entry best = entries.get(0);
        for (Entry e : entries) {
            if (dist + 1e-9 >= e.distance) {
                best = e;
            } else {
                break;
            }
        }
        return headshot ? best.headshotDamage : best.damage;
    }

    public int size() {
        return entries.size();
    }
}
