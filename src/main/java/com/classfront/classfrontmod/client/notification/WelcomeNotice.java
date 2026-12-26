package com.classfront.classfrontmod.client.notification;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.client.menu.ClassFrontMainMenuScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * 进游戏（主菜单出现）时弹一条欢迎通知。
 *
 * <p>时机：<strong>进入主菜单 3 秒后</strong>再弹，且必须等主菜单的黑色淡入遮罩完全消失 ——
 * 否则通知会被那层半透明黑遮罩一起压暗、跟着淡出来，观感像「没出现」。自定义菜单由
 * {@link ClassFrontMainMenuScreen#fadeInFinished()} 判定（{@code FADE_MS} = 700ms）。
 * 计时从「主菜单首次出现」那一刻起算，共 {@value #DELAY_TICKS} tick（3 秒）；
 * 遮罩没散完就先不往下数，所以实际出现时间只会更晚、不会更早。原版 TitleScreen 没有淡入。</p>
 *
 * <p>整个游戏进程只弹一次（{@link #done}）；因为在菜单里，靠 {@link Notifications#onRenderMenu}
 * 那条补渲染路径才能被看见。</p>
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class WelcomeNotice {
    /** 进入主菜单后到弹窗的延迟（tick）= 3 秒。 */
    private static final int DELAY_TICKS = 3 * 20;
    private static final int DURATION = 10 * 20;

    private static boolean done;
    private static int countdown = -1;

    private WelcomeNotice() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (done) {
            return;
        }
        Screen screen = Minecraft.getInstance().screen;
        boolean onMenu;
        if (screen instanceof ClassFrontMainMenuScreen menu) {
            onMenu = true;
            // 计时照走，但淡入遮罩没散完之前绝不弹（否则通知会跟着那层黑一起淡出来）
            if (!menu.fadeInFinished()) {
                onMenu = false;
            }
        } else {
            onMenu = screen instanceof TitleScreen;
        }
        if (countdown < 0) {
            if (!onMenu) {
                return; // 还没进主菜单，不开始计时
            }
            countdown = DELAY_TICKS;
            return;
        }
        if (--countdown > 0) {
            return;
        }
        if (!onMenu) {
            return; // 时间到了但遮罩还没散完 / 不在主菜单，等下一 tick
        }
        done = true;
        Notifications.push(builder -> builder
            .type(NotificationType.CHALLENGE)
            .title(Component.translatable("classfrontmod.notification.welcome.title"))
            .message(Component.translatable("classfrontmod.notification.welcome.message"))
            .duration(DURATION));
    }
}
