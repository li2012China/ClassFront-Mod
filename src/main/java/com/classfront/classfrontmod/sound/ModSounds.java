package com.classfront.classfrontmod.sound;

import com.classfront.classfrontmod.ClassFrontMod;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.Music;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

/**
 * 非枪械的通用音效注册（主菜单音乐等）。
 *
 * <p>注意：sounds.json 的 key 会被 MC 解析成 {@code <资源包命名空间>:<key>}，
 * 所以 SoundEvent 的 id 必须用点分隔形式（这里是 {@code classfrontmod:music.menu}），
 * 而条目里的 {@code classfrontmod:music/menu} 是 ogg 文件相对 {@code sounds/} 的路径（斜杠）。
 */
public final class ModSounds {

    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(net.minecraft.core.registries.Registries.SOUND_EVENT, ClassFrontMod.MODID);

    /** 主菜单音乐（BlockFront 的 menu.ogg，流式播放）。 */
    public static final Supplier<SoundEvent> MENU_MUSIC = SOUNDS.register("music.menu",
            () -> SoundEvent.createVariableRangeEvent(
                    ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "music.menu")));

    /**
     * 更新界面进场音（BlockFront 的 {@code gui.update.start}，{@code bC#init} 里播一次）。
     *
     * <p>对应还有一个 {@code loop.ogg}（82KB）在 BF 里<b>没有任何调用点</b>，没搬过来。</p>
     */
    public static final Supplier<SoundEvent> GUI_UPDATE_START = SOUNDS.register("gui.update.start",
            () -> SoundEvent.createVariableRangeEvent(
                    ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "gui.update.start")));

    /** 下载校验完成、进入「可安装」状态时播（BlockFront 的 {@code gui.update.complete}）。 */
    public static final Supplier<SoundEvent> GUI_UPDATE_COMPLETE = SOUNDS.register("gui.update.complete",
            () -> SoundEvent.createVariableRangeEvent(
                    ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "gui.update.complete")));

    /** 拉栓（BlockFront 的 {@code item.grenade.pin}，3 个候选随机一条）。 */
    public static final Supplier<SoundEvent> GRENADE_PIN = SOUNDS.register("item.grenade.pin",
            () -> SoundEvent.createVariableRangeEvent(
                    ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "item.grenade.pin")));

    /** 投出（BlockFront 的 {@code item.grenade.throw}，3 个候选随机一条）。 */
    public static final Supplier<SoundEvent> GRENADE_THROW = SOUNDS.register("item.grenade.throw",
            () -> SoundEvent.createVariableRangeEvent(
                    ResourceLocation.fromNamespaceAndPath(ClassFrontMod.MODID, "item.grenade.throw")));

    private ModSounds() {
    }

    /**
     * 主菜单用的 Music：只播 {@code music/menu}（menu.ogg）。
     *
     * <p>参数含义（见 {@code MusicManager#tick}）：
     * <ul>
     *   <li>min/maxDelay = 0/0 → 播完立刻重播，等价于循环（仍受「音乐」音量滑条控制）；</li>
     *   <li>{@code replaceCurrentMusic = true} → 一进主菜单就<b>立刻掐掉正在播的原版菜单音乐</b>。
     *       传 false 的话，进游戏时已起奏的那首原版曲会继续放完才轮到 menu.ogg，
     *       听起来就像「主菜单同时在放别的音乐」。</li>
     * </ul>
     */
    public static Music menuMusic() {
        return new Music(Holder.direct(MENU_MUSIC.get()), 0, 0, true);
    }
}
