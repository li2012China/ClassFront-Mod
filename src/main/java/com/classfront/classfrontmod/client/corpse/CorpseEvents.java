package com.classfront.classfrontmod.client.corpse;

import com.boehmod.blockfront.client.corpse.physics.RustCorpsePhysics;
import com.classfront.classfrontmod.ClassFrontMod;
import com.mojang.blaze3d.vertex.PoseStack;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import org.jetbrains.annotations.NotNull;

/**
 * 把布娃娃系统挂到客户端主循环上的那一层胶水。
 *
 * <p>这里刻意保持很薄 —— 所有决策都在 {@link CorpseManager} 里，本类只负责
 * 「什么时候 tick、什么时候画、世界换没换、哪个实体不该让原版画」。</p>
 */
@EventBusSubscriber(modid = ClassFrontMod.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class CorpseEvents {
    /** 客户端唯一的尸体管家。整个进程共享一份 —— Rust 世界里也只有一个物理世界。 */
    private static final CorpseManager MANAGER = CorpseManager.instance();
    /** 当前已绑定善后善的世界，用于检测进/退世界。 */
    @Nullable
    private static Level boundLevel;
    private static boolean loggedFailure;

    private CorpseEvents() {
    }

    @NotNull
    public static CorpseManager manager() {
        return MANAGER;
    }

    // ------------------------------------------------------------------ 收包

    /** 收到服务端的死亡包：找到那个实体，为它生成布娃娃。 */
    public static void onRagdollDeath(int entityId, @NotNull RagdollSetup setup) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer viewer = mc.player;
        ClientLevel level = mc.level;
        if (viewer == null || level == null || !MANAGER.available()) {
            return;
        }
        Entity entity = level.getEntity(entityId);
        if (!(entity instanceof LivingEntity dead)) {
            return;
        }
        MANAGER.spawnDeath(mc, level, viewer, dead, setup, dead.getRandom());
    }

    // ------------------------------------------------------------------ 主循环

    @SubscribeEvent
    public static void onClientTick(@NotNull ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        Level level = mc.level;
        if (level != boundLevel) {
            if (level instanceof ClientLevel clientLevel) {
                MANAGER.beginLevel(clientLevel);
            } else {
                MANAGER.endLevel();
            }
            boundLevel = level;
            reportFailureOnce();
        }
        LocalPlayer viewer = mc.player;
        if (level instanceof ClientLevel clientLevel && viewer != null) {
            MANAGER.tick(mc, clientLevel, viewer);
        }
    }

    /** 原生库加载失败只报告一次，并说明系统会怎么降级。 */
    private static void reportFailureOnce() {
        if (loggedFailure || RustCorpsePhysics.LOADED) {
            return;
        }
        loggedFailure = true;
        Throwable failure = RustCorpsePhysics.FAILURE;
        ClassFrontMod.LOGGER.warn("[corpse] Native physics library unavailable; ragdolls are disabled. {}",
                failure == null ? "no matching binary for this OS/arch" : failure.getMessage());
    }

    @SubscribeEvent
    public static void onRenderLevel(@NotNull RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            return;
        }
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        PoseStack poseStack = event.getPoseStack();
        MANAGER.render(mc, level, poseStack, event.getPartialTick().getGameTimeDeltaPartialTick(true), buffers);
    }

    /**
     * 已经有布娃娃在演的实体，别再让原版画一遍它的死亡动画。
     *
     * <p>否则会看到「尸体同时存在两份」：一份站着缓缓倒下并淡出，一份已经在地上滚。</p>
     */
    @SubscribeEvent
    public static void onRenderLiving(@NotNull RenderLivingEvent.Pre<?, ?> event) {
        Entity entity = event.getEntity();
        // 只让「正在死亡」的实体给布娃娃让位。复活后的活人即使 ragdolled 集合里
        // 还残留旧 UUID（如结算阶段尸体未消散），也必须正常渲染，否则总结屏左侧人物会消失。
        if (!(entity instanceof LivingEntity living) || !living.isDeadOrDying()) {
            return;
        }
        if (MANAGER.hasCorpse(entity.getUUID())) {
            event.setCanceled(true);
            return;
        }
        // 已改用 Sable: Ragdolls：尸体由 Sable 的物理布娃娃渲染，原版垂死模型（躺倒/淡出）
        // 不能再画一遍，否则同一名玩家/士兵会同时存在两具尸体。
        if (living.isDeadOrDying()
                && (entity instanceof net.minecraft.world.entity.player.Player
                    || entity instanceof com.classfront.classfrontmod.entity.RecruitEntity)
                && com.classfront.classfrontmod.server.corpse.SableCorpseSpawner.available()) {
            event.setCanceled(true);
        }
    }

    /** 客户端方块更新：让已上传的体素立即生效（炸掉脚下的方块，尸体就该塌下去）。 */
    public static void onBlockChanged(@NotNull BlockPos pos, @NotNull BlockState state) {
        MANAGER.handleBlockChange(pos, state);
    }
}
