package com.classfront.classfrontmod.gun.config;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.List;
import java.util.Optional;

/**
 * 枪械动画/换弹配置（由 BlockFront 的 {@code assets/bf/guns/gun_*.json} 与动画 JSON 生成，
 * 放在 {@code data/classfrontmod/gun_anim/<gunId>.json}）。
 *
 * <p>字段含义：</p>
 * <ul>
 *   <li>{@code anims}：该枪动画文件里实际存在的动画名（去掉 {@code animation.<gunId>.} 前缀），
 *       动画状态机据此决定用 {@code idle_empty} / {@code fire_empty} / {@code reload_empty} /
 *       {@code reload_start} / {@code reload_N} / {@code reload_stop} 等变体，缺哪个就退回通用名。</li>
 *   <li>{@code reload}：换弹编排。{@code simple} 只有一次换弹动画（{@code time} 正常 /
 *       {@code emptyTime} 空仓）；{@code dynamic} 是逐发/逐夹压弹（{@code reload_start} +
 *       N 次 {@code reload}（或编号 {@code reload_1..N}）+ {@code reload_stop}），
 *       段落时长 {@code start / perRound / end}，与动画长度一一对应。</li>
 * </ul>
 */
public record GunAnimConfig(List<String> anims, boolean dryFireAnimation, Reload reload) {

    public record Reload(String type, float time, Optional<Float> emptyTime, float start,
                         float perRound, float end, int roundsPerInsert,
                         boolean numberedInserts, boolean unloads) {

        public static final Codec<Reload> CODEC = RecordCodecBuilder.create(in -> in.group(
                Codec.STRING.optionalFieldOf("type", "simple").forGetter(Reload::type),
                Codec.FLOAT.optionalFieldOf("time", 0.0F).forGetter(Reload::time),
                Codec.FLOAT.optionalFieldOf("emptyTime").forGetter(Reload::emptyTime),
                Codec.FLOAT.optionalFieldOf("start", 0.0F).forGetter(Reload::start),
                Codec.FLOAT.optionalFieldOf("perRound", 0.0F).forGetter(Reload::perRound),
                Codec.FLOAT.optionalFieldOf("end", 0.0F).forGetter(Reload::end),
                Codec.INT.optionalFieldOf("roundsPerInsert", 1).forGetter(Reload::roundsPerInsert),
                Codec.BOOL.optionalFieldOf("numberedInserts", false).forGetter(Reload::numberedInserts),
                Codec.BOOL.optionalFieldOf("unloads", false).forGetter(Reload::unloads)
        ).apply(in, Reload::new));

        public boolean isDynamic() {
            return "dynamic".equals(type);
        }
    }

    public static final Codec<GunAnimConfig> CODEC = RecordCodecBuilder.create(in -> in.group(
            Codec.STRING.listOf().optionalFieldOf("anims", List.of()).forGetter(GunAnimConfig::anims),
            Codec.BOOL.optionalFieldOf("dryFireAnimation", false).forGetter(GunAnimConfig::dryFireAnimation),
            Reload.CODEC.optionalFieldOf("reload").forGetter(c -> Optional.ofNullable(c.reload()))
    ).apply(in, (anims, dry, reload) -> new GunAnimConfig(anims, dry, reload.orElse(null))));

    public boolean hasAnim(String name) {
        return anims.contains(name);
    }
}
