package com.classfront.classfrontmod.client.match;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.match.ServerboundSwitchTeamPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

/**
 * 暂停菜单里的「切换队伍」按钮，对应 BlockFront 的 {@code cZ.ay}。
 *
 * <p><b>只在当前模式 {@code implements TeamSwitchable} 时出现</b>。客户端拿不到服务端的模式
 * 对象，这里用「对局进行中」来近似 —— 我们的征服模式 {@code DominationGameMode} 是这个接口的
 * 唯一实现，所以两者等价；以后加了别的模式，只要让它别实现 {@code TeamSwitchable}，
 * 再把这里的判定换成一次服务端状态同步即可。</p>
 *
 * <p>按钮在<b>热身期</b>与<b>冷却中</b>是灰的（BF 的 {@code active = !match.d() && cd <= 0}）。</p>
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class PauseMenuTeamSwitch {

    private PauseMenuTeamSwitch() {
    }

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof PauseScreen)) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !DominationClientState.active()) {
            return;
        }
        boolean usable = !DominationClientState.isWarmup() && ClassSelectState.canSwitchTeam();
        int width = 150;
        int height = 20;
        int x = event.getScreen().width / 2 - width / 2;
        int y = event.getScreen().height - 28;
        Button button = Button.builder(Component.translatable("classfrontmod.switchteam.button"),
                        btn -> confirm(mc))
                .bounds(x, y, width, height)
                .tooltip(Tooltip.create(Component.translatable("classfrontmod.switchteam.tip")))
                .build();
        button.active = usable;
        event.addListener(button);
    }

    private static void confirm(Minecraft mc) {
        mc.setScreen(new ConfirmScreen(ok -> {
            if (ok && mc.getConnection() != null) {
                mc.getConnection().send(new ServerboundCustomPayloadPacket(
                        new ServerboundSwitchTeamPacket()));
                // 本地立刻开始倒计时（真值在服务端，这里只是让按钮马上变灰）
                ClassSelectState.markSwitched(ClassSelectState.COOLDOWN_TICKS);
            }
            mc.setScreen(null);
        }, Component.translatable("classfrontmod.switchteam.confirm.title"),
                Component.translatable("classfrontmod.switchteam.confirm.text")));
    }
}
