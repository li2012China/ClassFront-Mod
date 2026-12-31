package com.classfront.classfrontmod.client.voice;

import com.classfront.classfrontmod.ClassFrontMod;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * 客户端胶水：字幕倒计时 tick。
 *
 * <p>语音设置界面不再挂在暂停菜单上 —— 只能由 OP（等级 &gt; 2）执行
 * {@code /classfront voice} 打开（服务端下发 {@code ClientboundOpenVoiceScreenPacket}）。</p>
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class VoiceClientEvents {

    private VoiceClientEvents() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        RallyClientState.tick();
    }
}
