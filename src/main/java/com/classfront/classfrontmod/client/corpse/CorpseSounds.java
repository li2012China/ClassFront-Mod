package com.classfront.classfrontmod.client.corpse;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.sound.ModSounds;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.RandomSource;
import org.jetbrains.annotations.NotNull;

/**
 * 尸体氛围音效：苍蝇（{@code entity.corpse.fly0..6}）。
 *
 * <p>注册挂在 {@link ModSounds#SOUNDS} 上，跟其它音效一起在 mod 构造时被一次性注册。</p>
 */
public final class CorpseSounds {
    private static final int FLY_VARIANTS = 7;

    @NotNull
    public static final List<Supplier<SoundEvent>> FLIES = IntStream.range(0, FLY_VARIANTS)
            .mapToObj(i -> ModSounds.SOUNDS.register("entity.corpse.fly" + i, () -> SoundEvent.createVariableRangeEvent(
                    ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "entity.corpse.fly" + i))))
            .collect(Collectors.toList());

    private CorpseSounds() {
    }

    @NotNull
    public static SoundEvent randomFly(@NotNull RandomSource random) {
        return FLIES.get(random.nextInt(FLIES.size())).get();
    }
}
