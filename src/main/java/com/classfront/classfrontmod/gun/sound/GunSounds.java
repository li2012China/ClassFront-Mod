package com.classfront.classfrontmod.gun.sound;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 枪械音效事件。
 *
 * <p>每把枪一套 BlockFront 原声音效（fire / pre / reload / reload_empty / equip / bolt），
 * 路径统一为 {@code item/gun/<gunId>/<kind>}；另有 {@code item/gun/shared/...} 通用机械音
 * （拉栓、泵动、退壳）与命中音。全部路径由 {@link GunSoundPaths} 列出，这里逐一注册成
 * SoundEvent —— 注册表里必须有，否则服务端广播时网络包编解码会失败。
 */
public final class GunSounds {
    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(Registries.SOUND_EVENT, ClassFrontMod.MODID);

    /** 兜底：BF 没有对应音效的枪（becker / breda_safat）用它，资源缺失时静音。 */
    public static final DeferredHolder<SoundEvent, SoundEvent> GUN_SHOT =
            SOUNDS.register("gun_shot", () -> SoundEvent.createVariableRangeEvent(
                    ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "gun_shot")));
    public static final DeferredHolder<SoundEvent, SoundEvent> GUN_RELOAD =
            SOUNDS.register("gun_reload", () -> SoundEvent.createVariableRangeEvent(
                    ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "gun_reload")));

    /** 子弹擦身而过的呼啸声（随机变体由 sounds.json 的 item.gun.bullet.pass 提供）。 */
    public static final DeferredHolder<SoundEvent, SoundEvent> BULLET_PASS =
            SOUNDS.register("bullet_pass", () -> SoundEvent.createVariableRangeEvent(
                    ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "item.gun.bullet.pass")));

    private static final Map<String, DeferredHolder<SoundEvent, SoundEvent>> BY_PATH = new HashMap<>();

    /** 枪声的服务端广播半径（格）。非 fixed range 的事件 range 恒为 16，远处的人听不到。 */
    private static final float FIRE_RANGE = 72.0F;

    static {
        for (String path : GunSoundPaths.PATHS) {
            // MC 把 sounds.json 的 key 解析成 "<资源包命名空间>:<key>"，所以 SoundEvent 的 id
            // 必须是点分隔形式（item.gun.kar98k.fire）；ogg 文件本身仍按斜杠路径存放。
            String name = path.replace('/', '.');
            boolean loud = name.endsWith(".fire") || name.matches(".*\\.fire\\d+");
            BY_PATH.put(path, SOUNDS.register(name, () -> {
                ResourceLocation id = ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, name);
                return loud ? SoundEvent.createFixedRangeEvent(id, FIRE_RANGE)
                        : SoundEvent.createVariableRangeEvent(id);
            }));
        }
    }

    private GunSounds() {
    }

    /** BF 里没做音效的枪，借用同类型的原声音效（键为去掉 gun_ 前缀的名字）。 */
    private static final Map<String, String> SOUND_ALIAS = Map.of(
            "becker", "m1_garand",       // 半自动步枪
            "breda_safat", "mg34"        // 机枪
    );

    /** 按资源路径取音效；未收录则返回 {@code null}。 */
    public static @Nullable SoundEvent of(String path) {
        DeferredHolder<SoundEvent, SoundEvent> holder = BY_PATH.get(path);
        return holder == null ? null : holder.get();
    }

    /**
     * 枪 id → 音效目录名。
     *
     * <p>{@code getGunId()} 返回的是 <b>带 gun_ 前缀</b> 的 id（如 {@code gun_kar98k}，与
     * geo/animation 文件名一致），而 ogg 目录是不带前缀的 {@code kar98k}，这里统一剥掉前缀。
     */
    private static String dir(String gunId) {
        return gunId.startsWith("gun_") ? gunId.substring(4) : gunId;
    }

    /** 取某一把枪某个动作的 SoundEvent；本体没有就用同类型枪的音效。 */
    private static @Nullable SoundEvent forGun(String gunId, String kind) {
        String name = dir(gunId);
        SoundEvent e = of("item/gun/" + name + "/" + kind);
        if (e == null) {
            String alias = SOUND_ALIAS.get(name);
            if (alias != null) {
                e = of("item/gun/" + alias + "/" + kind);
            }
        }
        return e;
    }

    /** 开火主音（爆响）。喷火器一类没有 fire.ogg，用的是 fire0/1/2 变体，随机挑一个。 */
    public static SoundEvent fire(String gunId) {
        SoundEvent e = forGun(gunId, "fire");
        if (e == null) {
            String base = "item/gun/" + dir(gunId) + "/fire";
            int start = ThreadLocalRandom.current().nextInt(FIRE_VARIANTS);
            for (int k = 0; k < FIRE_VARIANTS && e == null; k++) {
                e = of(base + ((start + k) % FIRE_VARIANTS));
            }
        }
        return e == null ? GUN_SHOT.get() : e;
    }

    private static final int FIRE_VARIANTS = 3;

    /** 开火前的机械音（击锤 / 枪机），与 fire 同时播放更有层次；可为空。 */
    public static @Nullable SoundEvent pre(String gunId) {
        return forGun(gunId, "pre");
    }

    /**
     * 换弹；空仓时优先用 reload_empty。
     * BF 有十几把枪（bazooka / springfield / mosin 等）没做专属换弹音，
     * 它们原本在动画里靠通用机械音出声，这里回落成通用拉栓音。
     */
    public static SoundEvent reload(String gunId, boolean empty) {
        SoundEvent e = empty ? forGun(gunId, "reload_empty") : null;
        if (e == null) {
            e = forGun(gunId, "reload");
        }
        if (e == null) {
            e = shared("reload/bolt_back0");
        }
        return e == null ? GUN_RELOAD.get() : e;
    }

    /** 切枪 / 拿起时的装备音；可为空。 */
    public static @Nullable SoundEvent equip(String gunId) {
        return forGun(gunId, "equip");
    }

    /** 栓动枪拉栓音（kar98k 等）；可为空。 */
    public static @Nullable SoundEvent bolt(String gunId) {
        return forGun(gunId, "bolt");
    }

    /** 通用机械音，相对 shared 目录，如 {@code "reload/bolt_back0"}。 */
    public static @Nullable SoundEvent shared(String rel) {
        return of("item/gun/shared/" + rel);
    }

    /** 子弹擦身而过的呼啸声。 */
    public static SoundEvent bulletPass() {
        return BULLET_PASS.get();
    }
}
