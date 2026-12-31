package com.classfront.classfrontmod.gun.client;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.gun.item.GunItem;
import com.classfront.classfrontmod.gun.sound.GunSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

/**
 * 客户端持枪状态（BlockFront 操作方式）：按住右键 = 机瞄（缩小 FOV + 提高精度）。
 * 只在客户端使用，切勿在服务端/通用代码里引用。
 */
public final class GunClientState {
    private static boolean aiming = false;
    /** 举枪进度 0..1（逻辑用，每 tick 更新）。 */
    private static float aimProgress = 0.0F;
    /** 上一 tick 的举枪进度：渲染端用 partialTick 在 prev→cur 之间插值，避免 20Hz 阶梯跳动。 */
    private static float prevAimProgress = 0.0F;
    /**
     * aimpos 对齐权重 0..1：换弹时平滑淡出到 0。
     * 对齐会把整把枪钉在屏幕中心，换弹动画里枪的位移/旋转会被这层平移抵消，看起来像「没播动画」。
     */
    private static float aimAlign = 1.0F;
    private static float prevAimAlign = 1.0F;
    /** 每 tick 的举枪进度逼近系数（剩余量的比例）。 */
    private static final float AIM_SPEED = 0.30F;
    /** 每个 tick 内把 AIM_SPEED 拆成的子步数：让 tick 内曲线更接近指数，插值后速度跳变更小。 */
    private static final int AIM_SUBSTEPS = 8;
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
            prevAimProgress = 0.0F;
            aimAlign = 1.0F;
            prevAimAlign = 1.0F;
            return;
        }
        ItemStack stack = mc.player.getMainHandItem();
        // ★ 换弹<b>不</b>打断机瞄：这里只看右键本身，不看换弹状态。
        //   右键判定用两个来源取或 —— options.keyUse.isDown()（KeyMapping 状态）和
        //   GLFW 的原始鼠标状态（兜底）。后者是关键：KeyMapping 的状态会被「使用物品被拒绝」
        //   之类的流程影响，而 GLFW 查的就是驱动层按键，不受任何游戏逻辑干扰。
        // 打开任何界面时不机瞄（鼠标型 KeyMapping 与 GLFW 都不受「界面里按下不计数」保护，得自己判）
        // 倒地 / 正在救援或拖动队友时右键另有用途（Sable 布娃娃 / 拖动）：不进入机瞄
        boolean handBlocked = com.classfront.classfrontmod.client.match.DownedClientState.selfDowned()
                || com.classfront.classfrontmod.client.match.DownedClientInput.handsBusy()
                || com.classfront.classfrontmod.client.match.DownedClientInput.wantsDrag(mc);
        boolean rightDown = mc.screen == null && !handBlocked
                && (mc.options.keyUse.isDown() || isRightButtonDown(mc));
        aiming = stack.getItem() instanceof GunItem && rightDown;
        trackEquipSound(stack);
        if (stack.getItem() instanceof GunItem gun && gun.getReloadFinish(stack) > 0 && ++diagTick % 20 == 0) {
            // 诊断：换弹期间每 20 tick 报一次，确认右键到底有没有被读到
            ClassFrontMod.LOGGER.info("[gun] 换弹中 → aiming={} keyUse={} glfw右键={} 进度={}",
                    aiming, mc.options.keyUse.isDown(), isRightButtonDown(mc), aimProgress);
        }
        prevAimProgress = aimProgress;
        float target = aiming ? 1.0F : 0.0F;
        // 把每 tick 的逼近拆成多子步，使 tick 内的指数曲线更平滑（渲染端再用 partialTick 插值）
        float step = 1.0F - (float) Math.pow(1.0F - AIM_SPEED, 1.0F / AIM_SUBSTEPS);
        for (int i = 0; i < AIM_SUBSTEPS; i++) {
            aimProgress += (target - aimProgress) * step;
        }
        if (Math.abs(target - aimProgress) < 0.005F) {
            aimProgress = target;
        }
        // 换弹期间 aimpos 对齐平滑淡出（见 aimAlign 注释），换弹结束再淡回
        boolean reloading = stack.getItem() instanceof GunItem g && g.getReloadFinish(stack) > 0;
        prevAimAlign = aimAlign;
        float alignTarget = reloading ? 0.0F : 1.0F;
        aimAlign += (alignTarget - aimAlign) * 0.30F;
        if (Math.abs(alignTarget - aimAlign) < 0.005F) {
            aimAlign = alignTarget;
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

    /** 举枪插值进度（当前 tick 值，逻辑/HUD 用）：0=腰射，1=完全瞄准。 */
    public static float aimProgress() {
        return aimProgress;
    }

    /**
     * 渲染用举枪进度：在上一 tick 与当前 tick 之间按 partialTick 线性插值。
     * 直接用 tick 值做 FOV/模型平移会在 20Hz 阶梯跳动，高刷新率下有明显卡顿感。
     */
    public static float aimProgress(float partialTick) {
        return Mth.lerp(Mth.clamp(partialTick, 0.0F, 1.0F), prevAimProgress, aimProgress);
    }

    /** 渲染用 aimpos 对齐权重（0..1，换弹时平滑归零）；同样用 partialTick 插值。 */
    public static float aimAlign(float partialTick) {
        return Mth.lerp(Mth.clamp(partialTick, 0.0F, 1.0F), prevAimAlign, aimAlign);
    }
}
