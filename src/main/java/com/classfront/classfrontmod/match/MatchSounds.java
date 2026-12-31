package com.classfront.classfrontmod.match;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

/**
 * 征服模式音效 / 音乐注册。
 *
 * <p>资源全部来自 BlockFront（{@code assets/bf/sounds/match/**} 与
 * {@code assets/bf/sounds/music/sets/europe/**}），条目已复制进本模组的
 * {@code sounds/match/**}、{@code sounds/music/sets/europe/**}。</p>
 *
 * <p>SoundSource 不在这里声明 —— 1.21 起它是「播放时」的参数，不再由 sounds.json 决定。</p>
 */
public final class MatchSounds {

    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(Registries.SOUND_EVENT, ClassFrontMod.MODID);

    /** 占领完成（占领方，MUSIC 分类，5 个候选文件随机播一条）。 */
    public static final Supplier<SoundEvent> CAPTURED = register("match.capture.captured");
    /** 占领完成（失守方，MUSIC 分类）。 */
    public static final Supplier<SoundEvent> LOST = register("match.capture.lost");
    /** 争夺警报（AMBIENT，音量 15 → 半径 240 格）。 */
    public static final Supplier<SoundEvent> SIREN = register("match.capture.siren");
    /** 争夺滴答（PLAYERS，每 5 ST ≈ 5.25 秒一次）。 */
    public static final Supplier<SoundEvent> TICK = register("match.capture.tick");
    /** 弹药点补给。 */
    public static final Supplier<SoundEvent> AMMO_REFILL = register("match.ammo.refill");

    public static final Supplier<SoundEvent> MUSIC_WARMUP = register("music.warmup");
    public static final Supplier<SoundEvent> MUSIC_START = register("music.start");
    public static final Supplier<SoundEvent> MUSIC_SUSPENSE_ONE = register("music.suspense.one");
    public static final Supplier<SoundEvent> MUSIC_SUSPENSE_TWO = register("music.suspense.two");
    public static final Supplier<SoundEvent> MUSIC_SUSPENSE_THREE = register("music.suspense.three");
    public static final Supplier<SoundEvent> MUSIC_CONCLUDE = register("music.conclude");

    // ---- 战前动员语音（准备阶段开局播一条，中下方同步字幕）----
    public static final Supplier<SoundEvent> RALLY_STUDENT1 = register("voice.rally.student1");
    public static final Supplier<SoundEvent> RALLY_STUDENT2B = register("voice.rally.student2b");
    public static final Supplier<SoundEvent> RALLY_STUDENT2 = register("voice.rally.student2");
    public static final Supplier<SoundEvent> RALLY_UNION1 = register("voice.rally.union1");
    public static final Supplier<SoundEvent> RALLY_LEADER1 = register("voice.rally.leader1");
    public static final Supplier<SoundEvent> RALLY_CANTEEN1 = register("voice.rally.canteen1");

    private MatchSounds() {
    }

    private static Supplier<SoundEvent> register(String path) {
        return SOUNDS.register(path, () -> SoundEvent.createVariableRangeEvent(
                ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, path)));
    }
}
