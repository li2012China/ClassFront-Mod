package com.classfront.classfrontmod.gun.client;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.gun.item.GunItem;
import com.classfront.classfrontmod.gun.sound.GunSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

/**
 * 客户端持枪状态（BlockFront 操作方式）：按住右键 = 机瞄（缩小 FOV + 提高精度）。
 * 只在客户端使用，切勿在服务端/通用代码里引用。
 */
public final class GunClientState {
    private static boolean aiming = false;
    /** 举枪进度 0..1（用于平滑地把瞄准点移到屏幕中心、平滑 FOV）。 */
    private static float aimProgress = 0.0F;
    private static final float AIM_SPEED = 0.30F;
    /** 诊断日志用的 tick 计数（换弹时才递增）。 */
    private static int diagTick = 0;

    private GunClientState() {
    }

    /** 每 tick 由 GunClientInput 刷新。 */
    public static void update() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            aiming = false;
            aimProgress = 0.0F;
            return;
        }
        ItemStack stack = mc.player.getMainHandItem();
        // ★ 换弹<b>不</b>打断机瞄：这里只看右键本身，不看换弹状态。
        //   右键判定用两个来源取或 —— options.keyUse.isDown()（KeyMapping 状态）和
        //   GLFW 的原始鼠标状态（兜底）。后者是关键：KeyMapping 的状态会被「使用物品被拒绝」
        //   之类的流程影响，而 GLFW 查的就是驱动层按键，不受任何游戏逻辑干扰。
        // 打开任何界面时不机瞄（鼠标型 KeyMapping 与 GLFW 都不受「界面里按下不计数」保护，得自己判）
        boolean rightDown = mc.screen == null && (mc.options.keyUse.isDown() || isRightButtonDown(mc));
        aiming = stack.getItem() instanceof GunItem && rightDown;
        trackEquipSound(stack);
        if (stack.getItem() instanceof GunItem gun && gun.getReloadFinish(stack) > 0 && ++diagTick % 20 == 0) {
            // 诊断：换弹期间每 20 tick 报一次，确认右键到底有没有被读到
            ClassFrontMod.LOGGER.info("[gun] 换弹中 → aiming={} keyUse={} glfw右键={} 进度={}",
                    aiming, mc.options.keyUse.isDown(), isRightButtonDown(mc), aimProgress);
        }
        float target = aiming ? 1.0F : 0.0F;
        aimProgress += (target - aimProgress) * AIM_SPEED;
        if (Math.abs(target - aimProgress) < 0.005F) {
            aimProgress = target;
        }
    }

    public static boolean isAiming() {
        return aiming;
    }

    /** 上一 tick 主手的枪 id（null = 空手/非枪），用于切枪时补装备音。 */
    private static String heldGunId = null;

    /** 切到另一把枪（或从空手拿起枪）时播放 BF 的 equip 音。 */
    private static void trackEquipSound(ItemStack stack) {
        Minecraft mc = Minecraft.getInstance();
        String id = stack.getItem() instanceof GunItem gun ? gun.getGunId() : null;
        if (id == null || id.equals(heldGunId)) {
            heldGunId = id;
            return;
        }
        heldGunId = id;
        SoundEvent equip = GunSounds.equip(id);
        if (equip != null && mc.player != null) {
            mc.player.level().playSound(mc.player, mc.player.blockPosition(), equip,
                    SoundSource.PLAYERS, 0.9f, 1.0f);
        }
    }

    /** 直接问驱动：鼠标右键现在是不是按下的（不受 KeyMapping 状态机影响）。 */
    private static boolean isRightButtonDown(Minecraft mc) {
        try {
            if (mc.getWindow() == null) {
                return false;
            }
            return GLFW.glfwGetMouseButton(mc.getWindow().getWindow(), GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS;
        } catch (Throwable error) {
            return false;
        }
    }

    /** 举枪插值进度：0=腰射，1=完全瞄准（瞄准镜与视线同轴）。 */
    public static float aimProgress() {
        return aimProgress;
    }
}
