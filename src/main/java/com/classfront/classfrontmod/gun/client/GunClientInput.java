package com.classfront.classfrontmod.gun.client;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.gun.item.GunItem;
import com.classfront.classfrontmod.gun.sound.GunSounds;
import com.classfront.classfrontmod.item.client.GrenadeClientInput;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import com.classfront.classfrontmod.gun.network.ServerboundReloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.world.InteractionHand;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ComputeFovModifierEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.minecraft.util.Mth;

/**
 * 客户端射击输入循环：检测自定义开火键（按下 + 射速 + 半自动翻转），
 * 触发立即本地表现并发送射击包。仅在客户端（FORGE 总线）加载。
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class GunClientInput {
    private static boolean wasFiring = false;
    private static boolean wasReloading = false;
    /**
     * 客户端自己的单调 tick 计数（每 {@code ClientTickEvent} +1）。
     *
     * <p>射速判定必须用它、不能用 {@code level.getGameTime()} —— 后者在世界被暂停 /
     * 时间被 {@code /gamerule doDaylightCycle} 之类影响时不会稳定推进，射速就会莫名变长。</p>
     */
    private static long localTick = 0L;
    // 注意：不能用 Long.MIN_VALUE —— now - Long.MIN_VALUE 会 long 溢出成负数，
    // 导致 `now - last >= fireInterval` 永远为假（表现为完全无法开火）。
    private static long lastShotTick = Long.MIN_VALUE / 4;
    /**
     * 最近一次「按下沿」发生在哪个本地 tick。
     *
     * <p>半自动枪以前只在 {@code firing && !wasFiring} 的那一 tick 才开火，于是：
     * 按住不放只出一发（原版 MC 是按住连击，玩家习惯性按住就以为枪坏了）；
     * 快速点击时按下沿还可能整个落在两次 ClientTick 之间被采样漏掉。
     * 现在按下沿会被记住，射速冷却一到就补发这一枪。</p>
     */
    private static long lastClickTick = Long.MIN_VALUE / 4;
    /** 按下沿的有效期（tick）：超过这么久还没能打出去就作废，避免“松手后隔半天突然走火”。 */
    private static final long CLICK_BUFFER_TICKS = 8L;
    /** 由 {@code InputEvent} 捕获的按下沿（tick 采样可能漏掉短于一 tick 的点击）。 */
    private static boolean pendingClick = false;
    /** 哑火 / 换弹中扣扳机后的重试冷却（tick）—— 不该占用整个射速间隔。 */
    private static final long MISFIRE_RETRY_TICKS = 3L;
    private static long lastAutoReloadTick = Long.MIN_VALUE / 4;
    /** 自动换弹重试冷却（tick）。 */
    private static final long AUTO_RELOAD_COOLDOWN = 10L;
    /**
     * 机瞄时的前进量上限：必须 &lt; 0.8 —— 原版正好用 {@code forwardImpulse >= 0.8}
     * 判定「够不够冲劲起跑」，压到它下面就起不了跑（副作用是移动也慢一点，正是机瞄该有的样子）。
     */
    private static final float AIM_MAX_FORWARD = 0.79F;

    private GunClientInput() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            wasFiring = false;
            pendingClick = false;
            return;
        }
        localTick++;
        LocalPlayer p = mc.player;
        // 阵亡期间不响应开火 / 换弹
        if (p.isDeadOrDying()) {
            wasFiring = false;
            pendingClick = false;
            return;
        }
        // 倒地（DBNO）：不能开火 / 换弹 / 瞄准（鼠标键交给 Sable 布娃娃的手臂动作）。
        // 同时让举枪进度自然回落，避免 FOV 停在开镜状态。
        if (com.classfront.classfrontmod.client.match.DownedClientState.selfDowned()) {
            wasFiring = false;
            wasReloading = false;
            pendingClick = false;
            GunClientState.update();
            GunRecoil.reset();
            return;
        }
        // 正在救援(F) / 拖动(右键)附近倒地队友：同理屏蔽枪械输入
        if (com.classfront.classfrontmod.client.match.DownedClientInput.handsBusy()) {
            wasFiring = false;
            wasReloading = false;
            pendingClick = false;
            GunClientState.update();
            GunRecoil.reset();
            return;
        }
        // 准备阶段过场运镜：镜头被接管，屏蔽枪械输入
        if (com.classfront.classfrontmod.client.match.WarmupCinematic.locksInput()) {
            wasFiring = false;
            wasReloading = false;
            pendingClick = false;
            GunClientState.update();
            GunRecoil.reset();
            return;
        }
        GunClientState.update();
        ItemStack stack = p.getMainHandItem();
        if (!(stack.getItem() instanceof GunItem gun)) {
            wasFiring = false;
            wasReloading = false;
            pendingClick = false;
            GunRecoil.reset();
            return;
        }
        GunRecoil.tick(p);
        // 打开背包 / 箱子 / 任何界面时一律不响应开火与换弹 ——
        // 鼠标类型的 KeyMapping 走的是 glfwGetMouseButton，不受“界面里按下不计数”那条规则保护。
        if (mc.screen != null) {
            wasFiring = false;
            wasReloading = false;
            pendingClick = false;
            return;
        }
        long now = mc.level.getGameTime();
        GunClientEffects.tickClient(now);
        // ★ 投掷冷却是跨武器的：刚扔完雷这 0.5 秒里不能开枪（BF 的 vB.wz = 10）
        if (GrenadeClientInput.throwCooldown() > 0) {
            wasFiring = false;
            pendingClick = false;
            return;
        }
        // 自定义开火键（默认左键）+ 原版攻击键兜底：玩家把「攻击」改到别的键上也能照常开火。
        boolean held = GunKeyBindings.FIRE.isDown() || mc.options.keyAttack.isDown();
        // 按下沿 = tick 采样到的跳变，或 InputEvent 捕获到的那一次（后者才不会漏掉极短的点击）
        boolean clicked = (held && !wasFiring) || consumePendingClick();
        if (clicked) {
            lastClickTick = localTick;
        }
        // 冷却期间点下的那一次不能就这么丢掉 —— 记着，射速一到立刻补发
        boolean buffered = localTick - lastClickTick <= CLICK_BUFFER_TICKS;
        boolean wantFire = held || clicked || buffered;
        if (wantFire && localTick - lastShotTick >= gun.getFireIntervalTicks()) {
            boolean fired = GunClientEffects.fire(p, mc.level, gun, stack, now,
                    gun.poseSpreadScale(p, GunClientState.isAiming()));
            if (fired) {
                lastShotTick = localTick;
                lastClickTick = Long.MIN_VALUE / 4;
            } else {
                // 换弹中 / 空仓 / 哑火：只吃一小段冷却，别把整个射速间隔都占掉
                int interval = Math.max(1, gun.getFireIntervalTicks());
                lastShotTick = localTick - interval + Math.min(MISFIRE_RETRY_TICKS, interval);
            }
        }
        wasFiring = held;

        // R 键换弹（按下沿触发，由服务端执行）
        boolean reloadKey = GunKeyBindings.RELOAD.isDown();
        if (reloadKey && !wasReloading && mc.getConnection() != null) {
            mc.getConnection().send(new ServerboundCustomPayloadPacket(new ServerboundReloadPacket()));
            playLocalReload(p, gun, stack);
        }
        wasReloading = reloadKey;

        // BlockFront：弹匣打空且还有备弹 → 自动换弹（带冷却，避免服务端同步回来前狂发包）
        if (mc.getConnection() != null && gun.getReloadFinish(stack) == 0
                && gun.getAmmo(stack) <= 0 && (gun.getReserve(stack) > 0 || p.isCreative())
                && now - lastAutoReloadTick >= AUTO_RELOAD_COOLDOWN) {
            lastAutoReloadTick = now;
            mc.getConnection().send(new ServerboundCustomPayloadPacket(new ServerboundReloadPacket()));
            playLocalReload(p, gun, stack);
        }
    }

    /** 取走（并清空）由 {@code InputEvent} 捕获到的那一次按下沿。 */
    private static boolean consumePendingClick() {
        boolean c = pendingClick;
        pendingClick = false;
        return c;
    }

    /**
     * 换弹音自己先本地播一遍：服务端广播用的是“排除本人”的 playSeededSound，
     * 否则玩家自己的换弹声会晚一个 RTT。
     */
    private static void playLocalReload(LocalPlayer player, GunItem gun, ItemStack stack) {
        if (gun.getReloadFinish(stack) != 0 || gun.getAmmo(stack) >= gun.getMagSize()
                || (gun.getReserve(stack) <= 0 && !player.isCreative())) {
            return;
        }
        // 本地预测：立刻写换弹计时，换弹动画 / HUD 进度条不必等服务端回包即可开始
        // （服务端随后的 ClientboundAmmoPacket 会按权威剩余 tick 覆盖校正；被拒绝时置 0 清掉）。
        long now = player.level().getGameTime();
        int duration = gun.reloadDurationTicks(stack, gun.getAmmo(stack));
        gun.setReloadTiming(stack, now, now + duration, duration);
        player.level().playSound(player, player.blockPosition(),
                GunSounds.reload(gun.getGunId(), gun.getAmmo(stack) <= 0),
                SoundSource.PLAYERS, 1.0f, 1.0f);
    }

    /**
     * 持枪时接管原版左右键：
     * <ul>
     *   <li>左键（attack）→ 取消原版攻击，避免挥手（近战动画）与打实体/破坏方块；开火由本类 tick 循环驱动。</li>
     *   <li>右键（use）→ 保留换弹逻辑，但取消挥手动画。</li>
     * </ul>
     * 注意：自定义 FIRE 键是独立的 KeyMapping，取消原版 attack 不影响它 isDown() 的取值。
     */
    @SubscribeEvent
    public static void onInteractionKey(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        // 阵亡 / 倒地 / 正在救援或拖动时：拦截原版左右键（不记录开火按下沿、也不让原版使用物品）
        // 阵亡（含死亡镜头/等待重生）同样要吞掉攻击：否则对着地上的掉落物等无效实体点击会被服务端
        // 以「试图攻击无效实体」踢出。
        boolean downedHands = mc.player.isDeadOrDying()
                || com.classfront.classfrontmod.client.match.DownedClientState.selfDowned()
                || com.classfront.classfrontmod.client.match.DownedClientInput.handsBusy()
                || com.classfront.classfrontmod.client.match.DeathCinematic.active()
                || com.classfront.classfrontmod.client.match.WarmupCinematic.locksInput();
        if (downedHands) {
            if (event.isAttack() || event.isUseItem()) {
                event.setSwingHand(false);
                event.setCanceled(true);
            }
            return;
        }
        ItemStack stack = mc.player.getItemInHand(event.getHand() == null ? InteractionHand.MAIN_HAND : event.getHand());
        if (!(stack.getItem() instanceof GunItem)) {
            return;
        }
        if (event.isAttack()) {
            // 记住这一次按下：即使它短于一 tick 被 tick 采样漏掉，也能在射速冷却结束时补发
            pendingClick = true;
            event.setSwingHand(false);
            event.setCanceled(true);
        } else if (event.isUseItem()) {
            event.setSwingHand(false);
        }
    }

    /**
     * 机瞄时禁止跑步（BlockFront 手感：端着枪就走不快）。
     *
     * <p>原版 {@code LocalPlayer#aiStep} 的起跑条件是 {@code input.forwardImpulse >= 0.8}
     * （见 {@code hasEnoughImpulseToStartSprinting}），双击 W 和按住 Ctrl 两条路径都过这道闸。
     * 所以这里把前进量压到 0.8 以下就能从源头掐掉起跑；同时已经在跑的直接
     * {@code setSprinting(false)} 打断（否则会一直跑下去，因为原版只在「没有前向量」时才停）。</p>
     *
     * <p>事件在 {@code input.tick()} 之后、原版冲刺判定之前触发，正好卡在中间。</p>
     */
    @SubscribeEvent
    public static void onMovementInput(MovementInputUpdateEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getEntity() != mc.player || mc.player == null) {
            return;
        }
        if (!(mc.player.getMainHandItem().getItem() instanceof GunItem) || !GunClientState.isAiming()) {
            return;
        }
        Input input = event.getInput();
        if (mc.player.isSprinting()) {
            mc.player.setSprinting(false);
        }
        if (input.forwardImpulse > AIM_MAX_FORWARD) {
            input.forwardImpulse = AIM_MAX_FORWARD;
        }
    }

    /** 机瞄时缩小 FOV（BlockFront 手感）。 */
    @SubscribeEvent
    public static void onComputeFov(ComputeFovModifierEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getPlayer() != mc.player) {
            return;
        }
        // 机瞄 FOV 随举枪进度平滑收缩（用 partialTick 插值后的进度，避免每 tick 跳一下）
        float partial = mc.getTimer().getGameTimeDeltaPartialTick(false);
        float progress = GunClientState.aimProgress(partial);
        if (progress > 0.0F) {
            event.setNewFovModifier(event.getNewFovModifier() * Mth.lerp(progress, 1.0F, 0.7F));
        }
    }
}
