package com.classfront.classfrontmod.client.menu;

import com.classfront.classfrontmod.sound.ModSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.sounds.Music;

/**
 * 主菜单流程里由本模组打开的二级界面（单人 / 多人 / 选项）。
 *
 * <p>原版这几个界面都没有覆写 {@link Screen#getBackgroundMusic}，
 * 于是 {@code Minecraft#getSituationalMusic} 会退回到 {@code Musics.MENU}，
 * 一点进去就换成原版音乐。这里统一继续播 {@code music/menu}（menu.ogg），
 * 保证整个菜单流程只听这一首。
 */
public final class ClassFrontMenuScreens {

    /** 二级界面共用的背景音乐。 */
    public static Music menuMusic() {
        return ModSounds.menuMusic();
    }

    public static final class Singleplayer extends SelectWorldScreen {
        public Singleplayer(Screen parent) {
            super(parent);
        }

        @Override
        public Music getBackgroundMusic() {
            return menuMusic();
        }
    }

    public static final class Multiplayer extends JoinMultiplayerScreen {
        public Multiplayer(Screen parent) {
            super(parent);
        }

        @Override
        public Music getBackgroundMusic() {
            return menuMusic();
        }
    }

    public static final class Options_ extends OptionsScreen {
        public Options_(Screen parent, Options options) {
            super(parent, options);
        }

        @Override
        public Music getBackgroundMusic() {
            return menuMusic();
        }
    }

    /** 打开选项界面（用 Minecraft 当前的 options）。 */
    public static Screen options(Screen parent, Minecraft mc) {
        return new Options_(parent, mc.options);
    }

    private ClassFrontMenuScreens() {
    }
}
