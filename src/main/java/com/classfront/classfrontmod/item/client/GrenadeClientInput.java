package com.classfront.classfrontmod.item.client;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.gun.item.GunItem;
import com.classfront.classfrontmod.item.GrenadeItem;
import com.classfront.classfrontmod.match.ServerboundGrenadeCookStartPacket;
import com.classfront.classfrontmod.match.ServerboundGrenadeThrowPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import org.lwjgl.glfw.GLFW;

/**
 * 手雷的客户端输入端，对应 BlockFront 的 {@code vt.a / vt.b}。
 *
 * <ul>
 *   <li><b>右键按住</b>：开始烹饪（潜行 = 下手轻抛，否则上手重抛）+ 发 CookStart 包。</li>
 *   <li><b>右键松开</b>：投出（力度 = 基础 + 前进输入 + 疾跑加成）+ 发 Throw 包。</li>
 *   <li><b>左键</b>：快投，不烹饪；准星命中点 {@code ≤ 0.8} 格时不投（避免糊自己脸）。</li>
 * </ul>
 *
 * <p>★ {@link #throwCooldown()} 是<b>跨武器</b>的：投完雷 0.5 秒里既不能再投也不能开枪
 * （BF 的 {@code vB.wz = 10}）。{@code GunClientInput} 每 tick 会问一次。</p>
 */
@OnlyIn(Dist.CLIENT)
@EventBusSubscriber(modid = ClassFrontMod.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.GAME)
public final class GrenadeClientInput {

    /** 投掷后全局冷却（tick）。投完雷这半秒里不能开枪也不能再投。 */
    private static final int THROW_COOLDOWN = GrenadeItem.THROW_COOLDOWN_TICKS;

    private static int throwCooldown = 0;
    private static boolean rightHeld = false;
    private static boolean quickThrowPending = false;

    private GrenadeClientInput() {
    }

    /** 投掷冷却剩余 tick（{@code > 0} 时禁止开枪与再投）。 */
    public static int throwCooldown() {
        return throwCooldown;
    }

    /** 当前手上是不是投掷物。 */
    public static boolean holdingGrenade(LocalPlayer player) {
        return player.getMainHandItem().getItem() instanceof GrenadeItem;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            rightHeld = false;
            quickThrowPending = false;
            GrenadeCooking.reset();
            return;
        }
        if (throwCooldown > 0) {
            throwCooldown--;
        }
        ItemStack stack = player.getMainHandItem();
        if (!(stack.getItem() instanceof GrenadeItem grenade)) {
            // 切走了 / 扔光了：正在捏的这颗直接取消（不消耗）
            rightHeld = false;
            quickThrowPending = false;
            GrenadeCooking.reset();
            return;
        }
        // 打开任何界面时一律不响应（鼠标型按键与 GLFW 都不受「界面里按下不计数」保护）
        if (mc.screen != null) {
            rightHeld = false;
            quickThrowPending = false;
            GrenadeCooking.reset();
            return;
        }
        GrenadeCooking.tick(player, reloading(player));
        // 「已拉栓」外观只由本地烹饪状态驱动（纯表现，不需要走网络）：切枪/死亡/握爆之后
        // 烹饪一复位，这里会立刻把手上这颗雷的标记清掉，不会出现「永远显示已拉栓」。
        boolean primed = GrenadeCooking.isCooking();
        if (GrenadeItem.isPrimed(stack) != primed) {
            GrenadeItem.setPrimed(stack, primed);
        }
        // 右键用来拖动倒地队友：优先于投掷物，不捏雷也不投
        if (com.classfront.classfrontmod.client.match.DownedClientInput.wantsDrag(mc)) {
            rightHeld = false;
            GrenadeCooking.reset();
            return;
        }
        boolean down = mc.options.keyUse.isDown() || rightButtonDown(mc);
        if (down && !rightHeld) {
            // 按下沿：可烹饪的雷进入烹饪；绷带 / 弹药箱 / 地雷不能捏，直接扔
            if (!GrenadeCooking.isCooking() && throwCooldown <= 0) {
                boolean underhand = player.isShiftKeyDown();
                if (grenade.isCookable()) {
                    GrenadeCooking.start(grenade, underhand);
                    send(new ServerboundGrenadeCookStartPacket(underhand));
                } else {
                    throwNow(player, grenade, underhand);
                }
            }
        } else if (!down && rightHeld) {
            // 松开沿：只有「正在捏 + 抛法一致」才投（潜行状态中途变了就作废）
            if (GrenadeCooking.isCooking() && GrenadeCooking.isUnderhand() == player.isShiftKeyDown()) {
                throwNow(player, grenade, GrenadeCooking.isUnderhand());
            } else {
                GrenadeCooking.reset();
            }
        }
        rightHeld = down;

        if (quickThrowPending) {
            quickThrowPending = false;
            if (throwCooldown <= 0 && crosshairDistance(mc) > GrenadeItem.QUICK_THROW_MIN_DISTANCE) {
                throwNow(player, grenade, player.isShiftKeyDown());
            }
        }
    }

    /** 投出：挥手 + 上冷却 + 发包 + 复位烹饪。 */
    private static void throwNow(LocalPlayer player, GrenadeItem grenade, boolean underhand) {
        float power = underhand ? GrenadeItem.UNDERHAND_POWER : GrenadeItem.OVERHAND_POWER;
        power += Math.round(player.zza) * 0.13F;
        if (player.isSprinting()) {
            power += 0.13F;
        }
        player.swing(InteractionHand.MAIN_HAND);
        throwCooldown = THROW_COOLDOWN;
        send(new ServerboundGrenadeThrowPacket(power));
        GrenadeCooking.reset();
    }

    /**
     * 接管原版左右键：拿着手雷时左键不挥刀打人、右键不触发原版「使用」。
     *
     * <p>左键那一次按下沿记下来，交给 tick 循环处理 —— 和枪械开火一个套路
     * （tick 采样会漏掉短于一 tick 的点击）。</p>
     */
    @SubscribeEvent
    public static void onInteractionKey(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        ItemStack stack = mc.player.getItemInHand(
                event.getHand() == null ? InteractionHand.MAIN_HAND : event.getHand());
        if (!(stack.getItem() instanceof GrenadeItem)) {
            return;
        }
        if (event.isAttack()) {
            quickThrowPending = true;
            event.setSwingHand(false);
            event.setCanceled(true);
        } else if (event.isUseItem()) {
            event.setSwingHand(false);
        }
    }

    /** 玩家是否正在换弹（换弹中不能捏雷）。 */
    private static boolean reloading(LocalPlayer player) {
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = player.getItemInHand(hand);
            if (stack.getItem() instanceof GunItem gun && gun.getReloadFinish(stack) > 0) {
                return true;
            }
        }
        return false;
    }

    /** 准星命中点到玩家眼睛的距离（快投太近就不投）。 */
    private static double crosshairDistance(Minecraft mc) {
        HitResult hit = mc.hitResult;
        if (hit == null || hit.getType() == HitResult.Type.MISS) {
            return Double.MAX_VALUE;
        }
        return hit.getLocation().distanceTo(mc.player.getEyePosition());
    }

    private static boolean rightButtonDown(Minecraft mc) {
        try {
            if (mc.getWindow() == null) {
                return false;
            }
            return GLFW.glfwGetMouseButton(mc.getWindow().getWindow(), GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS;
        } catch (Throwable error) {
            return false;
        }
    }

    private static void send(net.minecraft.network.protocol.common.custom.CustomPacketPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() != null) {
            mc.getConnection().send(new ServerboundCustomPayloadPacket(payload));
        }
    }
}
