package com.classfront.classfrontmod.client.match;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.match.ServerboundRequestClassPacket;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * 对局 / 语音 / 喊话的客户端按键绑定。
 *
 * <p>与枪械键同理：挂在 {@code Dist.CLIENT} 的 MOD 总线上，专用服务器不会加载。
 * 注册后由 MC 统一管理：绑定会持久化到 {@code options.txt}（键名 {@code key.classfrontmod.*}），
 * 玩家随时可在「选项 → 控制」里改，改完存档，不用本模组自己维护配置文件。</p>
 *
 * <p>默认键位一览（互不冲突，也不占原版默认键）：</p>
 * <ul>
 *   <li>{@code M} 选兵种 —— 原版默认未占用；</li>
 *   <li>{@code B} 切换 AI 语音 —— 原版默认未占用；</li>
 *   <li>{@code V} 喊话径向轮 —— 原版默认未占用。</li>
 * </ul>
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class MatchKeyBindings {

    /** 打开兵种选择屏，默认 M（键盘键，用 int 重载）。 */
    public static final KeyMapping CLASS_SELECT =
            new KeyMapping("key.classfrontmod.classselect", GLFW.GLFW_KEY_M, "key.classfrontmod.category");

    /** 切换 AI 语音总开关（默认开），默认 B。 */
    public static final KeyMapping TOGGLE_BOT_VOICE =
            new KeyMapping("key.classfrontmod.togglebotvoice", GLFW.GLFW_KEY_B, "key.classfrontmod.category");

    /** 打开喊话径向轮（10 类喊话，FORWARD 触发战吼），默认 V。 */
    public static final KeyMapping CALLOUT_WHEEL =
            new KeyMapping("key.classfrontmod.callout", GLFW.GLFW_KEY_V, "key.classfrontmod.category");

    /** 长按救援附近倒地队友，默认 F（原版 F 是交换副手，对局里副手已被锁死；本键只读 isDown，不冲突）。 */
    public static final KeyMapping REVIVE =
            new KeyMapping("key.classfrontmod.revive", GLFW.GLFW_KEY_F, "key.classfrontmod.category");

    private MatchKeyBindings() {
    }

    @SubscribeEvent
    public static void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(CLASS_SELECT);
        event.register(TOGGLE_BOT_VOICE);
        event.register(CALLOUT_WHEEL);
        event.register(REVIVE);
    }

    /**
     * 每客户端 tick 由 {@link MatchClientEvents#onClientTick} 调用。
     *
     * <p>服务端才是「什么时候能选兵种」的裁决者：这里只发一个请求包，
     * 由 {@code MatchManager#handleClassRequest} 回一份带人数快照的开屏包。</p>
     */
    public static void poll(Minecraft mc) {
        if (!CLASS_SELECT.consumeClick()) {
            return;
        }
        if (!DominationClientState.active() || mc.player == null || mc.getConnection() == null) {
            return;
        }
        // 界面里/死亡界面上不抢焦点，免得把玩家正在做的操作打断
        if (mc.screen != null) {
            return;
        }
        // 与喊话轮同一套通道发送（1.21.1 的 PacketDistributor 直接收 payload）
        PacketDistributor.sendToServer(new ServerboundRequestClassPacket());
    }

    /** 切换 AI 语音开关（任何界面/对局内都可用）。 */
    public static void pollBotVoice(Minecraft mc) {
        if (!TOGGLE_BOT_VOICE.consumeClick()) {
            return;
        }
        com.classfront.classfrontmod.client.BotVoiceSettings.toggle();
        if (mc.player != null) {
            boolean on = com.classfront.classfrontmod.client.BotVoiceSettings.audioBots();
            mc.player.displayClientMessage(
                    Component.translatable("hud.classfrontmod.botvoice." + (on ? "on" : "off")), true);
        }
    }

    /** 打开喊话径向轮（仅对局内、无其它界面时）。 */
    public static void pollCallout(Minecraft mc) {
        if (!CALLOUT_WHEEL.consumeClick()) {
            return;
        }
        if (!DominationClientState.active() || mc.player == null || mc.screen != null) {
            return;
        }
        mc.setScreen(new CalloutWheelScreen());
    }
}
