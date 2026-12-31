package com.classfront.classfrontmod.gun.ballistic;

import com.classfront.classfrontmod.gun.GunBallistics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * 客户端 / 服务端共用的分段推进射线弹道模拟器。
 *
 * 区别仅在于 sink 注入的副作用：客户端=粒子/特效，服务端=伤害/贴花。
 *
 * <p>联机时两端看到的实体位置并不相同（客户端比服务端慢一个 RTT），所以
 * 服务端重放不能要求与客户端逐段一致 —— 但可以通过 {@code boxProvider}
 * 把实体的命中盒"回退"到客户端开枪那一刻，做延迟补偿（lag compensation），
 * 让两端尽量算出同一组命中。传 null 表示不做补偿（AI 开火 / 单机）。
 */
public final class BallisticPath {
    public static final int MAX_SEGMENTS_PER_TICK = 200; // 每 tick 最大射线段数
    public static final int MAX_BLOCK_PENETRATIONS = 8;  // 最多穿墙次数
    private static final double EPS = 1e-6;              // 几何容差
    private static final double SEGMENT_STEP = 0.5;      // 单段最大推进（格）

    private final Level level;
    private final Entity shooter;
    private final BallisticSink sink;
    /** 可选的命中盒覆盖（延迟补偿）。null = 用实体当前盒。 */
    private final Function<Entity, AABB> boxProvider;

    // 单颗弹丸状态
    private final List<EntityHit> entityHits = new ArrayList<>();
    private final Set<Integer> hitEntityIds = new HashSet<>();
    private final List<BlockImpact> blockImpacts = new ArrayList<>();
    private double traveledDistance;
    private double maxFlightDistance;
    private double accumulatedPenetration;
    private int penetrationCount;
    private Vec3 origin;
    private Vec3 dir;
    private boolean flightFinished;

    public BallisticPath(Level level, Entity shooter, BallisticSink sink) {
        this(level, shooter, sink, null);
    }

    /**
     * @param boxProvider 实体 → 参与射线检测的命中盒；null 表示用实体当前盒。
     *                    服务端联机用它做延迟补偿（把目标退回到客户端开枪时的位置）。
     */
    public BallisticPath(Level level, Entity shooter, BallisticSink sink,
                         @Nullable Function<Entity, AABB> boxProvider) {
        this.level = level;
        this.shooter = shooter;
        this.sink = sink;
        this.boxProvider = boxProvider;
    }

    /**
     * 模拟单颗弹丸完整飞行。
     * @param origin        起点（玩家眼睛）
     * @param dir           单位方向（已施加散布）
     * @param maxDistance   本 tick 推进上限（格）
     * @param penetrationLimit 该枪穿透上限（累计厚度）
     */
    public PelletResult simulatePellet(Vec3 origin, Vec3 dir, double maxDistance, double penetrationLimit) {
        this.origin = origin;
        this.dir = dir.normalize();
        this.maxFlightDistance = maxDistance;
        this.traveledDistance = 0;
        this.accumulatedPenetration = 0;
        this.penetrationCount = 0;
        this.entityHits.clear();
        this.hitEntityIds.clear();
        this.blockImpacts.clear();
        this.flightFinished = false;

        Vec3 start = origin;
        List<Vec3> path = new ArrayList<>();
        path.add(origin);
        int segments = 0;
        while (!flightFinished && segments < MAX_SEGMENTS_PER_TICK) {
            segments++;
            double delta = maxFlightDistance - traveledDistance;
            if (delta <= EPS) {
                flightFinished = true;
                break;
            }
            double step = Math.min(SEGMENT_STEP, delta);
            Vec3 end = origin.add(this.dir.scale(traveledDistance + step));

            scanEntities(start, end);

            BlockHitResult bhr = level.clip(new ClipContext(start, end,
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.WATER, shooter));
            if (bhr.getType() == HitResult.Type.MISS) {
                if (sink != null) sink.onSegment(start, end);
                path.add(end);
                traveledDistance += step;
                start = end;
                continue;
            }
            handleBlockHit(bhr, penetrationLimit);
            start = origin.add(this.dir.scale(traveledDistance));
        }

        // 补上终点（穿墙继续 / 命中墙面 / 飞到上限），保证折线闭合到真正停止的位置
        Vec3 fin = origin.add(this.dir.scale(traveledDistance));
        if (path.isEmpty() || path.get(path.size() - 1).distanceToSqr(fin) > 1e-9) {
            path.add(fin);
        }

        return new PelletResult(List.copyOf(entityHits), List.copyOf(blockImpacts),
                this.dir, traveledDistance, List.copyOf(path));
    }

    private void scanEntities(Vec3 start, Vec3 end) {
        double stepLen = end.distanceTo(start);
        AABB search = AABB.ofSize(start, 1, 4, 1).expandTowards(dir.scale(stepLen));
        List<Entity> candidates = new ArrayList<>();
        for (Entity e : level.getEntities(shooter, search, ent -> ent != shooter && ent.isAlive())) {
            candidates.add(e);
        }
        // 倒地玩家被 Sable 藏进子世界 plot 坐标，主世界 AABB 查询找不到，按布娃娃世界命中盒补进来
        if (!level.isClientSide && level instanceof net.minecraft.server.level.ServerLevel sl) {
            for (LivingEntity le : com.classfront.classfrontmod.match.DownedManager.get().downedInBox(sl, search)) {
                if (le != shooter && !candidates.contains(le)) {
                    candidates.add(le);
                }
            }
        }
        for (Entity e : candidates) {
            if (hitEntityIds.contains(e.getId())) {
                continue;
            }
            AABB bb;
            if (!level.isClientSide && e instanceof LivingEntity le
                    && com.classfront.classfrontmod.match.DownedManager.get().isDowned(le)) {
                // 倒地玩家的实体被 Sable 藏进子世界 plot 坐标（0.01 格盒子），
                // 命中盒必须用布娃娃躯干的世界坐标另算，否则子弹永远打不到倒地者。
                bb = com.classfront.classfrontmod.match.DownedManager.get().hitBox(le);
            } else {
                bb = boxProvider == null ? e.getBoundingBox() : boxProvider.apply(e);
            }
            double h = bb.getYsize();
            double headH = Math.min(0.5, h * 0.25);
            AABB body = new AABB(bb.minX, bb.minY, bb.minZ, bb.maxX, bb.maxY - headH, bb.maxZ);
            AABB head = new AABB(bb.minX, bb.maxY - headH, bb.minZ, bb.maxX, bb.maxY, bb.maxZ);

            double headD = GunBallistics.rayHitDistance(head, start, end);
            double bodyD = GunBallistics.rayHitDistance(body, start, end);
            boolean hasHead = !Double.isNaN(headD);
            boolean hasBody = !Double.isNaN(bodyD);
            if (!hasHead && !hasBody) {
                continue;
            }
            boolean headshot = hasHead && (!hasBody || headD <= bodyD);
            double d = headshot ? headD : bodyD;
            AABB hitBox = headshot ? head : body;
            Direction face = GunBallistics.faceOf(hitBox, start, end);
            Vec3 hitPos = start.add(dir.scale(d));
            EntityHit hit = new EntityHit(e.getId(), (float) accumulatedPenetration,
                    headshot, accumulatedPenetration > EPS, accumulatedPenetration > EPS,
                    !headshot, face, hitPos, dir);
            entityHits.add(hit);
            hitEntityIds.add(e.getId());
            if (sink != null) sink.onEntityHit(hit);
        }
    }

    private void handleBlockHit(BlockHitResult bhr, double penetrationLimit) {
        BlockPos bp = bhr.getBlockPos();
        BlockState state = level.getBlockState(bp);
        BlockMaterial mat = BlockMaterial.forState(state);
        Vec3 hitLoc = bhr.getLocation();
        double distToFace = origin.distanceTo(hitLoc);

        boolean stop = !mat.canPenetrate()
                || accumulatedPenetration + mat.penetrationThickness > penetrationLimit
                || penetrationCount >= MAX_BLOCK_PENETRATIONS;

        if (stop) {
            traveledDistance = distToFace;
            flightFinished = true;
            return;
        }

        // 穿透：穿过该材料厚度后继续飞
        accumulatedPenetration += mat.penetrationThickness;
        penetrationCount++;
        traveledDistance = distToFace + mat.penetrationThickness;

        // 仅在背面暴露在空气中时生成贴花，并与上一条去重
        BlockPos behind = bp.relative(bhr.getDirection().getOpposite());
        boolean added = false;
        if (level.getBlockState(behind).isAir()) {
            BlockImpact imp = new BlockImpact(bp, bhr.getDirection(), hitLoc);
            if (shouldAddDecal(imp)) {
                blockImpacts.add(imp);
                added = true;
            }
        }
        if (sink != null && added) {
            sink.onBlockImpact(blockImpacts.get(blockImpacts.size() - 1));
        }
        if (traveledDistance >= maxFlightDistance) {
            flightFinished = true;
        }
    }

    private boolean shouldAddDecal(BlockImpact imp) {
        if (blockImpacts.isEmpty()) {
            return true;
        }
        BlockImpact last = blockImpacts.get(blockImpacts.size() - 1);
        if (!last.pos().equals(imp.pos()) || last.face() != imp.face()) {
            return true;
        }
        // 同一方块同一面且位置距离² < 1e-6 视为同点，去重
        return last.hitPos().distanceToSqr(imp.hitPos()) >= 1e-6;
    }
}
