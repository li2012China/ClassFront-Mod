package com.classfront.classfrontmod.gun.client;

import com.classfront.classfrontmod.ClassFrontMod;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import org.lwjgl.glfw.GLFW;

/**
 * 客户端专用：自定义射击/换弹按键。瞄准沿用原版右键（options.keyUse）。
 * 放在 Dist.CLIENT 的 MOD 总线订阅中，避免专用服务器加载任何客户端类。
 * 网络包统一在 ModGunPackets 中注册（含 playToClient 命中反馈）。
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class GunKeyBindings {
    /**
     * 开火键：默认鼠标左键。
     *
     * <p><b>必须用 {@code InputConstants.Type.MOUSE} 那个构造函数。</b>
     * {@code new KeyMapping(name, int, category)} 里的 int 是<b>键盘</b>键码，
     * 传 {@code GLFW_MOUSE_BUTTON_LEFT}(=0) 会被当成 {@code GLFW_KEY_UNKNOWN}，
     * 结果 {@code isDown()} 永远为 false —— 表现为「完全开不了枪」，
     * 而且 GLFW 每帧吐一条 {@code Invalid key 0}。鼠标键只能走 Type.MOUSE 这条重载。</p>
     */
    public static final KeyMapping FIRE = new KeyMapping("key.classfrontmod.fire",
            InputConstants.Type.MOUSE, GLFW.GLFW_MOUSE_BUTTON_LEFT, "key.classfrontmod.category");

    /** 换弹键：默认 R（键盘键，用 int 重载没问题）。 */
    public static final KeyMapping RELOAD =
            new KeyMapping("key.classfrontmod.reload", GLFW.GLFW_KEY_R, "key.classfrontmod.category");

    private GunKeyBindings() {
    }

    @SubscribeEvent
    public static void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(FIRE);
        event.register(RELOAD);
    }
}
