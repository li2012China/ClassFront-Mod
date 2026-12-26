package com.classfront.classfrontmod.gun.config;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.util.RandomSource;

import java.util.List;

/**
 * 弹丸点阵图案（gun_spread/patterns/*.json）。
 * 第 i 颗弹丸取 points[i % points.size()]，可选 jitter 随机圆盘偏移、
 * randomRotation 每弹丸随机旋转。
 */
public final class PelletPattern {
    private static final Codec<double[]> PAIR = Codec.list(Codec.DOUBLE).xmap(
            l -> new double[]{l.get(0), l.get(1)},
            d -> List.of(d[0], d[1]));

    public final List<double[]> points;
    public final boolean randomRotation;
    public final double jitter;

    public PelletPattern(List<double[]> points, boolean randomRotation, double jitter) {
        this.points = points;
        this.randomRotation = randomRotation;
        this.jitter = jitter;
    }

    public static final Codec<PelletPattern> CODEC = RecordCodecBuilder.create(in -> in.group(
            Codec.list(PAIR).fieldOf("points").forGetter(p -> p.points),
            Codec.BOOL.optionalFieldOf("randomRotation", true).forGetter(p -> p.randomRotation),
            Codec.DOUBLE.optionalFieldOf("jitter", 0.0).forGetter(p -> p.jitter)
    ).apply(in, PelletPattern::new));

    /** 采样第 i 颗弹丸的归一化偏移 [x, y]（单位与 spreadScale 相乘后为角度）。 */
    public double[] sample(int i, long seed) {
        double[] p = points.get(Math.floorMod(i, points.size()));
        double x = p[0];
        double y = p[1];
        if (jitter > 0) {
            RandomSource r = RandomSource.create(seed);
            double ang = r.nextDouble() * 2 * Math.PI;
            double rad = Math.sqrt(r.nextDouble()) * jitter;
            x += Math.cos(ang) * rad;
            y += Math.sin(ang) * rad;
        }
        if (randomRotation) {
            RandomSource r = RandomSource.create(seed - i);
            double rot = r.nextDouble() * 2 * Math.PI;
            double nx = x * Math.cos(rot) - y * Math.sin(rot);
            double ny = x * Math.sin(rot) + y * Math.cos(rot);
            x = nx;
            y = ny;
        }
        return new double[]{x, y};
    }
}
