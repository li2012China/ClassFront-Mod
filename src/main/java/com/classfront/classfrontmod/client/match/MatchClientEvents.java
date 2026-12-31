package com.classfront.classfrontmod.client.match;

import com.classfront.classfrontmod.ClassFrontMod;
import com.classfront.classfrontmod.client.corpse.CorpseManager;
import com.classfront.classfrontmod.match.MatchStage;
import com.classfront.classfrontmod.client.match.BulletTracerManager;
import com.classfront.classfrontmod.entity.RecruitEntity;
import com.classfront.classfrontmod.match.CapturePoint;
import com.classfront.classfrontmod.match.MatchTeam;
import com.classfront.classfrontmod.match.loadout.Loadout;
import com.classfront.classfrontmod.update.ClientUpdateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.util.TriState;
import org.joml.Vector3f;

import java.util.Random;
import java.util.Set;

/**
 * 客户端主循环胶水：状态插值、区域粒子、世界标记渲染、名牌规则。
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class MatchClientEvents {

    /** 粒子发射周期（tick）。 */
    private static final int PARTICLE_INTERVAL = 4;
    /** 每次发射的点数。 */
    private static final int PARTICLE_BATCH = 4;
    /** 占领点可视半径（与服务端一致）。 */
    private static final double ZONE_RADIUS = 3.0;
    /** 名牌可见距离。 */
    /** 友方名牌最大显示距离（格）。拉远一些，远处队友也能看清。 */
    private static final double NAME_TAG_DISTANCE = 64.0;

    /**
     * 对局中<b>被我们的 HUD 接管</b>的原版层：快捷栏（→ {@link com.classfront.classfrontmod.client.hud.LoadoutHud}）、
     * 生命值（→ {@link com.classfront.classfrontmod.client.hud.HealthHud}），顺带把对局里没有意义的
     * 饱食度 / 护甲 / 经验 / 选中物品名一起收掉。
     *
     * <p>为什么走「取消原版层」而不是自己画一层遮住：{@code RenderGuiLayerEvent.Pre} 可取消，
     * 取消后原版层压根不画，也不占它的屏幕位置（快捷栏会在底部留一整条空白）。</p>
     */
    private static final Set<ResourceLocation> SUPPRESSED_LAYERS = Set.of(
            VanillaGuiLayers.HOTBAR,
            VanillaGuiLayers.PLAYER_HEALTH,
            VanillaGuiLayers.FOOD_LEVEL,
            VanillaGuiLayers.ARMOR_LEVEL,
            VanillaGuiLayers.EXPERIENCE_BAR,
            VanillaGuiLayers.EXPERIENCE_LEVEL,
            VanillaGuiLayers.SELECTED_ITEM_NAME,
            VanillaGuiLayers.JUMP_METER,
            VanillaGuiLayers.VEHICLE_HEALTH,
            VanillaGuiLayers.TAB_LIST,
            VanillaGuiLayers.BOSS_OVERLAY);

    /**
     * 对局阶段切换时的收尾：把上一局的尸体（含它们的死亡相机）全部回收。
     *
     * <p>只认两个边界 —— ① 任意阶段 → {@code none}（本局结束，含结算阶段走完）；
     * ② {@code none} → 任意阶段（新一局开始，可能残留上一局没被清干净的尸体）。
     * 阶段内部切换（warmup → game → post）不清，避免对局中途尸体凭空消失。</p>
     */
    private static void clearCorpsesOnStageChange() {
        String now = DominationClientState.stage();
        if (now.equals(lastMatchStage)) {
            return;
        }
        boolean ended = MatchStage.ID_NONE.equals(now);
        boolean started = MatchStage.ID_NONE.equals(lastMatchStage) && !ended;
        lastMatchStage = now;
        if (!ended && !started) {
            return;
        }
        CorpseManager.instance().clearCorpses();
        ClassFrontMod.LOGGER.info("[match] {} -> {}: cleared {} ragdolls", ended ? "match ended" : "match started", now,
                CorpseManager.instance().corpses().size());
    }

    private static final Random RANDOM = new Random();
    /** 上一次看到的对局阶段，用于检测「阶段刚变过」（安排清场）。 */
    private static String lastMatchStage = MatchStage.ID_NONE;

    private MatchClientEvents() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            // ★ 无条件清一次：既包括对局激活，也包括「点位/分数已残留但 stage 已回到 NONE」的情况，
            //   否则换存档后 HUD 会先闪一下上一个存档的比赛数据。
            // 若此刻还在死亡镜头里（renderHand 被关掉），先把第一人称手持渲染还原，别带到主菜单/新世界。
            DeathCamController.reset(mc);
            DeathCinematic.reset(mc);
            WarmupCinematic.reset(mc);
            DownedClientState.reset();
            DownedClientInput.reset(mc);
            com.classfront.classfrontmod.client.voice.VoiceSettingsClient.reset();
            TeamSettingsClient.reset();
            DownedScreenFilter.tick(mc);
            if (DominationClientState.active() || !DominationClientState.points().isEmpty()) {
                DominationClientState.reset();
                ClassSelectState.reset();
            }
            lastMatchStage = MatchStage.ID_NONE;
            return;
        }
        DominationClientState.clientTick();
        ClassSelectState.clientTick();
        // ★ 对局边界清场：一局打完（→ none）/ 新一局开始（none → 任意）时把上一局的尸体全清掉，
        //   否则尸体、以及挂在它们上面的死亡相机都会残留到下一局。
        clearCorpsesOnStageChange();
        // 倒地（DBNO）：刷新状态快照、处理「彻底死亡→立即重生」、轮询 救援(F)/拖动(右键) 输入
        DownedClientState.clientTick(mc);
        DownedClientInput.tick(mc);
        DownedScreenFilter.tick(mc);
        // 彻底死亡镜头：尸体 → 上空俯视 → 出生点新玩家视角（镜头飞完才请求重生）
        DeathCinematic.tick(mc);
        // 准备阶段过场运镜：沿路径点播放电影式运镜（结束时自动交还相机）
        WarmupCinematic.tick(mc);
        lockOffhand(mc);
        // M 键：请求服务端开兵种选择屏
        MatchKeyBindings.poll(mc);
        // B 键：切换 AI 语音总开关
        MatchKeyBindings.pollBotVoice(mc);
        // V 键：打开喊话径向轮
        MatchKeyBindings.pollCallout(mc);
        // Modrinth 自检（5 分钟一次，启动即检）：有更新时由入口界面拦截
        ClientUpdateManager.clientTick();
        spawnZoneParticles(mc.level);
        // 飞行子弹（曳光）推进 + 呼啸判定
        BulletTracerManager.tick();
    }

    /**
     * 对局期间<b>禁用副手</b>：把「交换副手」这次点击直接吃掉，别让它走到原版逻辑。
     *
     * <p>为什么不用 {@code InputEvent.Key} 取消：1.21.1 的 {@code InputEvent.Key}
     * <b>不可取消</b>（不是 {@code ICancellableEvent}）。而 {@code KeyMapping#consumeClick}
     * 是把点击<b>记下来</b>留给 {@code Minecraft#handleKeybinds} 消费的，每 tick 把待处理的
     * 点击清空就等于从源头掐掉。</p>
     */
    private static void lockOffhand(Minecraft mc) {
        if (!DominationClientState.active() || mc.player == null) {
            return;
        }
        while (mc.options.keySwapOffhand.consumeClick()) {
            // 吞掉：对局中副手槽不可用
        }
        lockReservedSlots(mc);
        lockInventory(mc);
    }

    /**
     * 对局期间<b>锁死热键栏 7、8（第 8、9 格）</b> + <b>空格子数字键禁用</b>：BF 只用 0..6，
     * 这两格是预留位；空着的格子按数字键也没意义。
     *
     * <p>两条路径都要拦：
     * <ul>
     *   <li>数字键 1~7（热键栏 0..6）—— 对应格子是空的就<b>吞掉点击</b>，该键失效；</li>
     *   <li>数字键 8 / 9（keyHotbarSlots[7]、[8]）—— 预留位，永远吞掉；</li>
     *   <li>滚轮 / 其它路径 —— 选中槽一旦落到 7、8 就绕回可用区（0 或 6，见
     *       {@link #onMouseScroll} 与下方兜底）。</li>
     * </ul>
     * 服务端 {@code DominationGameMode#lockReservedHotbar} 是第二道闸（拖拽 / 命令等路径）。</p>
     */
    private static void lockReservedSlots(Minecraft mc) {
        if (!DominationClientState.active() || mc.player == null) {
            return;
        }
        Inventory inv = mc.player.getInventory();
        // 数字键 1~7：空格子对应的键直接失效（吞掉点击，不切换到空槽）
        for (int i = 0; i <= Loadout.THROWABLE_LAST_SLOT; i++) {
            if (i >= mc.options.keyHotbarSlots.length) {
                break;
            }
            if (inv.getItem(i).isEmpty()) {
                while (mc.options.keyHotbarSlots[i].consumeClick()) {
                    // 吞掉：空格子没有可切换的物品
                }
            }
        }
        // 数字键 8 / 9（keyHotbarSlots[7]、[8]）：预留位
        for (int i = Loadout.RESERVED_FIRST_SLOT; i <= Loadout.HOTBAR_LAST_SLOT; i++) {
            if (i >= mc.options.keyHotbarSlots.length) {
                break;
            }
            while (mc.options.keyHotbarSlots[i].consumeClick()) {
                // 吞掉：这两格是预留位
            }
        }
        int sel = inv.selected;
        if (sel > Loadout.THROWABLE_LAST_SLOT || sel < 0) {
            // 7 = 从 6 继续往下滚 → 回到 0；8 = 从 0 往上滚 → 回到 6（滚轮在 0..6 之间循环）
            inv.selected = sel == Loadout.RESERVED_FIRST_SLOT ? 0 : Loadout.THROWABLE_LAST_SLOT;
        }
    }

    /**
     * 滚轮切换热键栏：拦在<b>原版 swapPaint 之前</b>。
     *
     * <p>改动点（对应需求「物品栏空则滚轮跳过」）：<b>只落到有物品的格子</b>——
     * 在 0..6 内沿滚动方向找下一个非空格子（跳过空格、循环），整条 0..6 都为空时
     * 滚轮无效果（{@code setCanceled} 后不改 {@code selected}）。</p>
     */
    @SubscribeEvent
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (!DominationClientState.active() || mc.player == null || mc.screen != null) {
            return;
        }
        double dy = event.getScrollDeltaY();
        double dx = event.getScrollDeltaX();
        // 原版：竖直量优先；竖直为 0 时用「水平量取负」
        double step = dy != 0 ? Math.signum(dy) : -Math.signum(dx);
        if (step == 0) {
            return;
        }
        Inventory inv = mc.player.getInventory();
        int range = Loadout.THROWABLE_LAST_SLOT + 1;   // 0..6 共 7 格
        int dir = -(int) step;                          // 与 vanilla 一致的移动方向
        // 沿 dir 在 0..6 内找下一个非空格（跳过空格、循环）；全空则不动
        int target = -1;
        for (int k = 1; k <= range; k++) {
            int idx = ((inv.selected + dir * k) % range + range) % range;
            if (!inv.getItem(idx).isEmpty()) {
                target = idx;
                break;
            }
        }
        event.setCanceled(true);
        if (target >= 0) {
            inv.selected = target;
        }
    }

    /**
     * 对局期间<b>禁止打开物品栏</b>（E 键）：战斗物品栏已经把 0..6 固定好了，
     * 打开原版物品栏只会让玩家把枪拖乱、或者塞东西进预留位。
     *
     * <p>只拦 {@code InventoryScreen} 一族 —— 我们自己的兵种屏、暂停菜单照常能开。</p>
     */
    private static void lockInventory(Minecraft mc) {
        if (!DominationClientState.active() || mc.player == null) {
            return;
        }
        while (mc.options.keyInventory.consumeClick()) {
            // 吞掉：对局中不给打开物品栏
        }
    }

    /** 兜底：哪怕有别的代码路径调 {@code setScreen}，也进不去物品栏 / 死亡界面。 */
    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        if (!DominationClientState.active()) {
            return;
        }
        Screen next = event.getNewScreen();
        if (next instanceof InventoryScreen || next instanceof CreativeModeInventoryScreen) {
            event.setCanceled(true);
        }
        // 对局阵亡不走原版死亡界面：直接掐掉，让死亡镜头（尸体头部相机）接管
        if (next instanceof DeathScreen) {
            event.setCanceled(true);
        }
    }

    /**
     * {@code keySwapOffhand} 的点击在 {@code Minecraft#handleKeybinds} 里才被消费，
     * 而那个调用发生在 tick 中段 —— 在 tick 头尾各吞一次，尽可能赶在它被消费之前。
     * 真漏了也没事：服务端 {@code DominationGameMode#lockOffhand} 会把这次交换撤销掉。
     */
    @SubscribeEvent
    public static void onClientTickPre(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        lockOffhand(mc);
        lockReservedSlots(mc);
        lockInventory(mc);
    }

    /** 沿占领点边界洒归属色的尘土粒子 —— 零方块方案里「这块地是谁的」的最直观提示。 */
    private static void spawnZoneParticles(ClientLevel level) {
        if (!DominationClientState.active() || level.getGameTime() % PARTICLE_INTERVAL != 0) {
            return;
        }
        for (CapturePoint point : DominationClientState.points()) {
            if (!point.visibleFrom(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition(), 128.0)) {
                continue;
            }
            int color = DominationClientState.colorOf(point.getCurrentOwner());
            Vector3f rgb = new Vector3f(
                    ((color >> 16) & 0xFF) / 255.0F,
                    ((color >> 8) & 0xFF) / 255.0F,
                    (color & 0xFF) / 255.0F);
            DustParticleOptions dust = new DustParticleOptions(rgb, 1.0F);
            Vec3 center = point.getCenter();
            AABB box = point.getCaptureBox((int) ZONE_RADIUS);
            double halfX = (box.maxX - box.minX) * 0.5;
            double halfZ = (box.maxZ - box.minZ) * 0.5;
            for (int i = 0; i < PARTICLE_BATCH; i++) {
                double angle = RANDOM.nextDouble() * Mth.TWO_PI;
                double x = center.x + Math.cos(angle) * halfX;
                double z = center.z + Math.sin(angle) * halfZ;
                level.addParticle(dust, x, center.y + 0.12, z, 0.0, 0.005, 0.0);
            }
        }
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }
        // ColorModulator 是全局 uniform（由 RenderSystem.setShaderColor 控制），原版实体 / 方块
        // 渲染后可能残留非白色值（常见如洋红 (1,0,1,~0)）。我们的世界环与子弹曳光都用顶点色 +
        // RenderType.lines（其着色器会乘 ColorModulator），残留洋红会把曳光染成紫色、世界环也变色。
        // 只在本阶段复位：RenderLevelStageEvent 每个阶段都会触发，若在所有阶段无条件重置，
        // 会打断其它阶段的 shader 颜色状态（实体多时表现为画面明暗乱闪）。
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        MatchWorldRender.render(event);
        BulletTracerManager.render(event);
    }

    /**
     * 对局进行中隐藏原版快捷栏 / 生命值 / 饱食度等（见 {@link #SUPPRESSED_LAYERS}）。
     *
     * <p>只在征服模式进行时接管 —— 离开对局后原版 HUD 原样回来。</p>
     */
    @SubscribeEvent
    public static void onRenderGuiLayer(RenderGuiLayerEvent.Pre event) {
        if (!SUPPRESSED_LAYERS.contains(event.getName())) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) {
            return;
        }
        if (!DominationClientState.active()) {
            return;
        }
        event.setCanceled(true);
    }

    /**
     * 名牌：对局中只让「同队 + 有视线 + ≤20 格」的单位显示名字，敌人不显示。
     *
     * <p>只在征服模式进行时接管 —— 单人挖矿时名牌行为完全不受影响。</p>
     */
    @SubscribeEvent
    public static void onNameTag(RenderNameTagEvent event) {
        if (!DominationClientState.active()) {
            return;
        }
        Entity entity = event.getEntity();
        if (!(entity instanceof Player) && !(entity instanceof RecruitEntity)) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer self = mc.player;
        if (self == null || entity == self) {
            return;
        }
        // 倒地单位（玩家与 AI）的名称标签统一由 DownedNameplateRenderer 手动画（带呼救呼吸灯），
        // 这里必须禁掉原版名牌避免重复；彻底死亡后状态快照里移除。
        if (DownedClientState.view(entity.getUUID()) != null) {
            event.setCanRender(TriState.FALSE);
            return;
        }
        MatchTeam mine = DominationClientState.myTeam();
        MatchTeam theirs = teamOf(entity);
        boolean friendly = mine != null && mine.equals(theirs);
        // 友方：同队 + 有视线 + ≤64 格才显示；敌方永不显示。
        boolean visible = friendly && self.hasLineOfSight(entity)
                && self.distanceTo(entity) <= NAME_TAG_DISTANCE;
        if (!visible) {
            event.setCanRender(TriState.FALSE);
            return;
        }
        // 友方名牌染成队伍色（TeamA 橄榄 / TeamB 褐红），一眼区分阵营。
        if (theirs != null) {
            event.setContent(Component.literal(entity.getName().getString())
                    .withStyle(style -> style.withColor(
                            net.minecraft.network.chat.TextColor.fromRgb(theirs.getColor()))));
        }
    }

    /**
     * 准备阶段过场运镜期间冻结移动输入（不能边看运镜边乱跑）。
     * 事件在 {@code input.tick()} 之后、原版移动结算之前触发。
     */
    @SubscribeEvent
    public static void onMovementInput(net.neoforged.neoforge.client.event.MovementInputUpdateEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || event.getEntity() != mc.player || !WarmupCinematic.locksInput()) {
            return;
        }
        net.minecraft.client.player.Input input = event.getInput();
        input.up = false;
        input.down = false;
        input.left = false;
        input.right = false;
        input.jumping = false;
        input.shiftKeyDown = false;
        input.forwardImpulse = 0.0F;
        input.leftImpulse = 0.0F;
        if (mc.player.isSprinting()) {
            mc.player.setSprinting(false);
        }
    }

    private static MatchTeam teamOf(Entity entity) {
        if (entity instanceof RecruitEntity recruit) {
            return DominationClientState.teamByName(recruit.getTeamName());
        }
        return DominationClientState.playerTeam(entity.getUUID());
    }
}
