package com.classfront.classfrontmod.client.menu;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.sound.ModSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.Music;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.SelectMusicEvent;

/**
 * 主菜单流程的背景音乐兜底。
 *
 * <p>{@code MusicManager} 每一 tick 都会重算一次「当前该放哪首曲子」：
 * {@code Minecraft#getSituationalMusic()} 先看 {@code Screen#getBackgroundMusic()}，
 * 拿不到就退回 {@code Musics.MENU}（原版菜单音乐）。而 {@code MusicManager} 只认曲目 id ——
 * 只要拿到的 id 和正在播的不一样，且 {@code replaceCurrentMusic} 为真，就会
 * {@code stop()} 掉正在播的那首，再等 min/max delay 才起新曲。</p>
 *
 * <p>主菜单里绝大多数界面（选项、音乐与音效、资源包、语言、控制……）都是原版 Screen，
 * 没有 {@code getBackgroundMusic()}，于是一进这些界面曲目 id 就变了 —— 音乐被掐断，
 * 之后还要等原版 menu 音乐的一大段随机延迟才有声音。逐个子类化这些界面既啰嗦又会漏，
 * 所以这里直接在 NeoForge 的 {@link SelectMusicEvent} 上做统一兜底：
 * 只要不在世界里（{@code level == null && player == null}），就恒返回 {@code music/menu}。</p>
 *
 * <p>进世界后 {@code level != null}，这里立刻放手，交回原版 / 生物群系音乐。</p>
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class MenuMusicGuard {

    private MenuMusicGuard() {
    }

    @SubscribeEvent
    public static void onSelectMusic(SelectMusicEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level != null || mc.player != null) {
            return; // 在世界里：按原版规则走（生物群系 / 下界 / 创造模式……）
        }
        Music ours = ModSounds.menuMusic();
        Music picked = event.getMusic();
        // 已经是我们的曲子就别动：MusicManager 只比 id，换对象引用也不会打断播放，
        // 但少一次 setMusic 可以让别的 mod 的监听器表现正常。
        if (picked != null && picked.getEvent().value().getLocation()
                .equals(ours.getEvent().value().getLocation())) {
            return;
        }
        event.setMusic(ours);
    }
}
