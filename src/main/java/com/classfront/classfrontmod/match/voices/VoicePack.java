package com.classfront.classfrontmod.match.voices;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 运行期语音包（BlockFront 的 {@code VoicePack}）。
 *
 * <p><b>关键设计</b>：语音包<b>不持有 {@code SoundEvent} 实例</b>，只持有事件 id（{@link ResourceLocation}），
 * 用的时候再由 {@link BotVoiceSounds} 反查。好处是数据包重载时自动生效，JSON 里写错 id 只会
 * 静默返回 {@code null}（调用方判空跳过），不会崩。</p>
 */
public final class VoicePack {

    private static final List<VoicePack> ALL = new ArrayList<>();
    private static final Map<ResourceLocation, VoicePack> BY_ID = new LinkedHashMap<>();
    private static final Map<String, VoicePack> BY_KEY = new LinkedHashMap<>();

    private final String key;
    private final ResourceLocation id;
    private final ResourceLocation go, grenade, hurt, reloading, spotted, taunt, intro;

    public VoicePack(String key, ResourceLocation go, ResourceLocation grenade,
                     ResourceLocation hurt, ResourceLocation reloading,
                     ResourceLocation spotted, ResourceLocation taunt, ResourceLocation intro) {
        this.key = key;
        this.id = ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, key);
        this.go = go;
        this.grenade = grenade;
        this.hurt = hurt;
        this.reloading = reloading;
        this.spotted = spotted;
        this.taunt = taunt;
        this.intro = intro;
    }

    public String key() {
        return key;
    }

    public ResourceLocation id() {
        return id;
    }

    public ResourceLocation goSound() {
        return go;
    }

    public ResourceLocation grenadeSound() {
        return grenade;
    }

    public ResourceLocation hurtSound() {
        return hurt;
    }

    public ResourceLocation reloadingSound() {
        return reloading;
    }

    public ResourceLocation spottedSound() {
        return spotted;
    }

    public ResourceLocation tauntSound() {
        return taunt;
    }

    public ResourceLocation introSound() {
        return intro;
    }

    public static VoicePack byId(ResourceLocation id) {
        return BY_ID.get(id);
    }

    public static VoicePack byKey(String key) {
        return BY_KEY.get(key);
    }

    public static List<VoicePack> all() {
        return ALL;
    }

    /** 重载开始时清空静态表。 */
    public static void clearAll() {
        ALL.clear();
        BY_ID.clear();
        BY_KEY.clear();
    }

    /** 把一个解析好的语音包写入静态表。 */
    public static void add(VoicePack pack) {
        ALL.add(pack);
        BY_ID.put(pack.id, pack);
        BY_KEY.put(pack.key, pack);
    }
}
