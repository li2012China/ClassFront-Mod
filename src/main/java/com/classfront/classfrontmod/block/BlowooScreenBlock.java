package com.classfront.classfrontmod.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;
import java.util.EnumMap;
import java.util.Map;

/**
 * Blowoo 屏：壁挂教学一体机（3 格宽 × 2 格高），共 6 个方块组成。
 * FACING = 屏幕正面朝向（放置时面向玩家）；玩家视角的"右" = FACING 的逆时针方向。
 * PART = 6 个分块之一（bl/bm/br 底行，tl/tm/tr 顶行），bl 为锚点（点击放置的位置）。
 * 生存模式：只有 bl 掉落物品；创造模式敲任意一块整屏消失。
 * 背后的墙被挖掉时整屏塌落（同电铃）。
 */
public class BlowooScreenBlock extends HorizontalDirectionalBlock {

    public static final EnumProperty<Part> PART = EnumProperty.create("part", Part.class);

    public static final MapCodec<BlowooScreenBlock> CODEC = simpleCodec(BlowooScreenBlock::new);

    /** 屏幕是贴墙薄板：正面朝南时贴在北侧（z 0..2），整格面。 */
    private static final Map<Direction, VoxelShape> SHAPES = buildShapes();

    public BlowooScreenBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(PART, Part.BL)
                .setValue(FACING, Direction.SOUTH));
    }

    @Override
    protected MapCodec<BlowooScreenBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(PART, FACING);
    }

    /** 屏幕必须挂在实心墙上（背面那一侧）。 */
    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        Direction front = state.getValue(FACING);
        BlockPos wallPos = pos.relative(front.getOpposite());
        return level.getBlockState(wallPos).isFaceSturdy(level, wallPos, front);
    }

    /**
     * 放置：点击处 = 左下块（bl），向玩家视角的右方延伸 3 列、向上 2 行。
     * 6 个位置必须都能被替换，否则放不下。
     */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction front = context.getHorizontalDirection().getOpposite();
        Direction right = front.getCounterClockWise();
        BlockPos base = context.getClickedPos();
        for (int col = 0; col < 3; col++) {
            for (int row = 0; row < 2; row++) {
                BlockPos p = base.relative(right, col).above(row);
                if (!context.getLevel().getBlockState(p).canBeReplaced(context)) {
                    return null;
                }
            }
        }
        return this.defaultBlockState().setValue(PART, Part.BL).setValue(FACING, front);
    }

    /** 放置成功后补齐其余 5 块。 */
    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        if (!level.isClientSide) {
            Direction front = state.getValue(FACING);
            Direction right = front.getCounterClockWise();
            for (int col = 0; col < 3; col++) {
                for (int row = 0; row < 2; row++) {
                    if (col == 0 && row == 0) {
                        continue; // 锚点已放
                    }
                    BlockPos p = pos.relative(right, col).above(row);
                    if (level.getBlockState(p).canBeReplaced()) {
                        level.setBlock(p, state.setValue(PART, Part.of(col, row)), Block.UPDATE_ALL);
                    }
                }
            }
        }
        super.setPlacedBy(level, pos, state, placer, stack);
    }

    /** 敲掉任意一块时整屏一起消失（35 = UPDATE_ALL | UPDATE_SUPPRESS_DROPS，不掉落）。
     *  两种模式都清伙伴：生存模式下再用掉落表让「被敲的那一块」掉 1 个物品，
     *  伙伴已被抑制掉落，所以不会出现多掉/乱掉。 */
    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide) {
            Direction front = state.getValue(FACING);
            Direction right = front.getCounterClockWise();
            // 锚点 = 当前位置往左(col)下(row)退
            Part part = state.getValue(PART);
            BlockPos anchor = pos.relative(right.getOpposite(), part.col).below(part.row);
            for (int col = 0; col < 3; col++) {
                for (int row = 0; row < 2; row++) {
                    BlockPos p = anchor.relative(right, col).above(row);
                    if (p.equals(pos)) {
                        continue;
                    }
                    BlockState other = level.getBlockState(p);
                    if (other.is(this) && other.getValue(FACING) == front) {
                        level.setBlock(p, Blocks.AIR.defaultBlockState(), 35);
                        level.levelEvent(player, 2001, p, Block.getId(other));
                    }
                }
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    /**
     * 邻居变化检查：① 背后墙不结实 → 消失；② 屏内的右/左/上/下伙伴不见 → 消失。
     */
    @Override
    protected BlockState updateShape(BlockState state, Direction facing, BlockState neighborState,
                                     LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        Direction front = state.getValue(FACING);
        // 墙塌了
        if (facing == front.getOpposite()) {
            BlockPos wallPos = pos.relative(front.getOpposite());
            if (!level.getBlockState(wallPos).isFaceSturdy(level, wallPos, front)) {
                return Blocks.AIR.defaultBlockState();
            }
        }
        // 伙伴没了
        Direction right = front.getCounterClockWise();
        Part part = state.getValue(PART);
        if (facing == right && part.col < 2 && !(neighborState.is(this)
                && neighborState.getValue(PART) == Part.of(part.col + 1, part.row))) {
            return Blocks.AIR.defaultBlockState();
        }
        if (facing == right.getOpposite() && part.col > 0 && !(neighborState.is(this)
                && neighborState.getValue(PART) == Part.of(part.col - 1, part.row))) {
            return Blocks.AIR.defaultBlockState();
        }
        if (facing == Direction.UP && part.row == 0 && !(neighborState.is(this)
                && neighborState.getValue(PART) == Part.of(part.col, 1))) {
            return Blocks.AIR.defaultBlockState();
        }
        if (facing == Direction.DOWN && part.row == 1 && !(neighborState.is(this)
                && neighborState.getValue(PART) == Part.of(part.col, 0))) {
            return Blocks.AIR.defaultBlockState();
        }
        return super.updateShape(state, facing, neighborState, level, pos, neighborPos);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES.get(state.getValue(FACING));
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES.get(state.getValue(FACING));
    }

    /**
     * 模型按「正面朝南」建：薄板贴北侧 z 14..16。按 y 旋转规则换算：
     * east: (x,z)->(z,16-x) ; west: (x,z)->(16-z,x) ; north: (x,z)->(16-x,16-z)
     */
    private static VoxelShape rotate(Direction facing, double x0, double y0, double z0,
                                     double x1, double y1, double z1) {
        return switch (facing) {
            case EAST -> box(z0, y0, 16 - x1, z1, y1, 16 - x0);
            case WEST -> box(16 - z1, y0, x0, 16 - z0, y1, x1);
            case NORTH -> box(16 - x1, y0, 16 - z1, 16 - x0, y1, 16 - z0);
            default -> box(x0, y0, z0, x1, y1, z1);
        };
    }

    private static Map<Direction, VoxelShape> buildShapes() {
        Map<Direction, VoxelShape> map = new EnumMap<>(Direction.class);
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            map.put(direction, rotate(direction, 0.0, 0.0, 0.0, 16.0, 16.0, 2.0));
        }
        return Map.copyOf(map);
    }

    public enum Part implements net.minecraft.util.StringRepresentable {
        BL("bl", 0, 0),
        BM("bm", 1, 0),
        BR("br", 2, 0),
        TL("tl", 0, 1),
        TM("tm", 1, 1),
        TR("tr", 2, 1);

        private final String name;
        private final int col;
        private final int row;

        Part(String name, int col, int row) {
            this.name = name;
            this.col = col;
            this.row = row;
        }

        public static Part of(int col, int row) {
            for (Part p : values()) {
                if (p.col == col && p.row == row) {
                    return p;
                }
            }
            return BL;
        }

        @Override
        public String getSerializedName() {
            return this.name;
        }
    }
}
