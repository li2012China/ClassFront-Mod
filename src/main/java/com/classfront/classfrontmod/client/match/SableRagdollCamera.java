package com.classfront.classfrontmod.client.match;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Sable: Ragdolls 的客户端只读查询：找到「自己的」布娃娃头部部件当前的<b>世界坐标</b>。
 *
 * <p>供死亡镜头把相机绑定到尸体头部上。Sable 的每个布娃娃部件都是独立子世界（{@code ClientSubLevel}），
 * 部件模型画在该子世界中心方块 {@code centerBlock + (0.5, 0.5, 0.5)} 处，头部渲染器还会把模型
 * 在局部 Y 上抬一点点（{@code centerVisiblePart} 的 nudge）—— 这里取部件中心作为头部锚点，
 * 用子世界的 {@code renderPose(partialTick)} 变换到主世界坐标（与渲染同源，不会滞后一帧）。</p>
 *
 * <p>所有碰到 Sable 类的代码都隔离在 {@link Bridge} 中，只有确认模组已加载后才会类加载它。</p>
 */
public final class SableRagdollCamera {

    private static final String RAGDOLL_MOD = "sable_player_ragdoll";
    private static final String SABLE_MOD = "sable";

    /** 缓存找到的头部子世界（避免每帧遍历全部子世界）。 */
    @Nullable
    private static Object cachedHeadSubLevel;
    @Nullable
    private static UUID cachedOwner;

    private SableRagdollCamera() {
    }

    public static boolean available() {
        return ModList.get().isLoaded(RAGDOLL_MOD) && ModList.get().isLoaded(SABLE_MOD);
    }

    /** 清除缓存（重生 / 退出对局时调用）。 */
    public static void reset() {
        cachedHeadSubLevel = null;
        cachedOwner = null;
    }

    /**
     * 查询指定玩家布娃娃的头部世界坐标（含 {@code partialTick} 插值）。
     *
     * @return 找不到布娃娃（未装 Sable / 布娃娃已消散 / 不含头部部件）时返回 {@code null}
     */
    @Nullable
    public static Vec3 headPosition(ClientLevel level, UUID ownerId, float partialTick) {
        if (!available()) {
            return null;
        }
        try {
            return Bridge.headPosition(level, ownerId, partialTick);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 延迟加载的 Sable 桥。 */
    private static final class Bridge {

        static Vec3 headPosition(ClientLevel level, UUID ownerId, float partialTick) {
            dev.ryanhcode.sable.sublevel.ClientSubLevel cached = cachedFor(ownerId);
            if (cached != null) {
                Vec3 head = headOf(cached, ownerId, partialTick);
                if (head != null) {
                    return head;
                }
                cachedHeadSubLevel = null;
                cachedOwner = null;
            }
            dev.ryanhcode.sable.api.sublevel.ClientSubLevelContainer container =
                    dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level);
            if (container == null) {
                return null;
            }
            for (dev.ryanhcode.sable.sublevel.ClientSubLevel sub : container.getAllSubLevels()) {
                Vec3 head = headOf(sub, ownerId, partialTick);
                if (head != null) {
                    cachedHeadSubLevel = sub;
                    cachedOwner = ownerId;
                    return head;
                }
            }
            return null;
        }

        @Nullable
        private static dev.ryanhcode.sable.sublevel.ClientSubLevel cachedFor(UUID ownerId) {
            if (cachedHeadSubLevel instanceof dev.ryanhcode.sable.sublevel.ClientSubLevel sub
                    && ownerId.equals(cachedOwner) && !sub.isRemoved()) {
                return sub;
            }
            return null;
        }

        @Nullable
        private static Vec3 headOf(dev.ryanhcode.sable.sublevel.ClientSubLevel sub, UUID ownerId, float partialTick) {
            try {
                dev.ryanhcode.sable.sublevel.plot.ClientLevelPlot plot = sub.getPlot();
                if (plot == null) {
                    return null;
                }
                // 主路径：子世界的方块实体 actor 表
                for (dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor actor : plot.getBlockEntityActors()) {
                    if (actor instanceof dev.leo.sableplayerragdoll.block.entity.RagdollPartBlockEntity part) {
                        Vec3 head = headFromPart(sub, part, ownerId, partialTick);
                        if (head != null) {
                            return head;
                        }
                    }
                }
                // 兜底：直接扫已加载区块的方块实体（某些同步时序下 actor 表可能还没登记）
                for (dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder holder : plot.getLoadedChunks()) {
                    if (holder == null || holder.getChunk() == null) {
                        continue;
                    }
                    for (net.minecraft.world.level.block.entity.BlockEntity be
                            : holder.getChunk().getBlockEntities().values()) {
                        if (be instanceof dev.leo.sableplayerragdoll.block.entity.RagdollPartBlockEntity part) {
                            Vec3 head = headFromPart(sub, part, ownerId, partialTick);
                            if (head != null) {
                                return head;
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {
                // 子世界正在销毁 / 部件未同步：当作没找到
            }
            return null;
        }

        @Nullable
        private static Vec3 headFromPart(dev.ryanhcode.sable.sublevel.ClientSubLevel sub,
                                         dev.leo.sableplayerragdoll.block.entity.RagdollPartBlockEntity part,
                                         UUID ownerId, float partialTick) {
            try {
                if (part.bodyPart() != dev.leo.sableplayerragdoll.block.entity.RagdollPartBlockEntity.BodyPart.HEAD) {
                    return null;
                }
                GameProfile profile = part.skinProfile();
                if (profile == null || !ownerId.equals(profile.getId())) {
                    return null;
                }
                BlockPos pos = part.getBlockPos();
                // 头部部件渲染在子世界该方块正中；再接头部渲染器的局部上移量（约 0.06 格）
                Vec3 local = new Vec3(pos.getX() + 0.5, pos.getY() + 0.56, pos.getZ() + 0.5);
                return sub.renderPose(partialTick).transformPosition(local);
            } catch (Throwable ignored) {
                return null;
            }
        }
    }
}
