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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;
import java.util.EnumMap;
import java.util.Map;

/**
 * 食堂桌：长 2 格的双格桌（HEAD + FOOT 两个方块组成），桌面木纹 + 两端金属腿。
 * FACING 表示「从头到尾」的延伸方向（放置时沿玩家朝向延伸）。
 * 生存模式：破坏任意一半掉 1 个物品，另一半经 updateShape 静默消失（同原版门）；
 * 创造模式：playerWillDestroy 同时清掉另一半。
 */
public class CanteenTableBlock extends HorizontalDirectionalBlock {

    public static final EnumProperty<Part> PART = EnumProperty.create("part", Part.class);

    public static final MapCodec<CanteenTableBlock> CODEC = simpleCodec(CanteenTableBlock::new);

    /** 每一半的形状：桌面板(整格, y14..16) + 该端 2 条金属腿。 */
    private static final Map<Direction, VoxelShape> HEAD_SHAPES = buildShapes(true);
    private static final Map<Direction, VoxelShape> FOOT_SHAPES = buildShapes(false);

    public CanteenTableBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(PART, Part.HEAD)
                .setValue(FACING, Direction.EAST));
    }

    @Override
    protected MapCodec<CanteenTableBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(PART, FACING);
    }

    /** 放置时沿玩家朝向延伸；尾格必须能被替换，否则放不下。 */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction dir = context.getHorizontalDirection();
        BlockPos footPos = context.getClickedPos().relative(dir);
        if (!context.getLevel().getBlockState(footPos).canBeReplaced(context)) {
            return null;
        }
        return this.defaultBlockState().setValue(PART, Part.HEAD).setValue(FACING, dir);
    }

    /** 头方块放置成功后，立刻补上尾方块。 */
    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        if (!level.isClientSide) {
            Direction dir = state.getValue(FACING);
            BlockPos footPos = pos.relative(dir);
            BlockState foot = state.setValue(PART, Part.FOOT);
            if (level.getBlockState(footPos).canBeReplaced()) {
                level.setBlock(footPos, foot, Block.UPDATE_ALL);
            }
        }
        super.setPlacedBy(level, pos, state, placer, stack);
    }

    /** 敲掉一半时另一半一起消失（35 抑制掉落，两种模式都清）。掉落表对任一半都掉 1 个。 */
    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide) {
            BlockPos otherPos = partnerPos(pos, state);
            BlockState otherState = level.getBlockState(otherPos);
            if (otherState.is(this) && otherState.getValue(PART) != state.getValue(PART)) {
                level.setBlock(otherPos, Blocks.AIR.defaultBlockState(), 35);
                level.levelEvent(player, 2001, otherPos, Block.getId(otherState));
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    /** 另一半不见了（被炸/被挖）时，自己也消失。 */
    @Override
    protected BlockState updateShape(BlockState state, Direction facing, BlockState neighborState,
                                     LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        Direction partnerDir = state.getValue(PART) == Part.HEAD
                ? state.getValue(FACING)
                : state.getValue(FACING).getOpposite();
        if (facing == partnerDir
                && !(neighborState.is(this) && neighborState.getValue(PART) != state.getValue(PART))) {
            return Blocks.AIR.defaultBlockState();
        }
        return super.updateShape(state, facing, neighborState, level, pos, neighborPos);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shapesFor(state).get(state.getValue(FACING));
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shapesFor(state).get(state.getValue(FACING));
    }

    private static Map<Direction, VoxelShape> shapesFor(BlockState state) {
        return state.getValue(PART) == Part.HEAD ? HEAD_SHAPES : FOOT_SHAPES;
    }

    private static BlockPos partnerPos(BlockPos pos, BlockState state) {
        Direction dir = state.getValue(FACING);
        return state.getValue(PART) == Part.HEAD ? pos.relative(dir) : pos.relative(dir.getOpposite());
    }

    /**
     * 模型按「延伸方向朝东(+X)」建：HEAD 半段的腿在 x1..3（远离尾格的一端），
     * FOOT 半段的腿在 x13..15。按方块状态 y 旋转规则换算：
     * south: (x,z)->(16-z,x) ; west: (x,z)->(16-x,16-z) ; north: (x,z)->(z,16-x)
     */
    private static VoxelShape rotate(Direction facing, double x0, double y0, double z0,
                                     double x1, double y1, double z1) {
        return switch (facing) {
            case SOUTH -> box(16 - z1, y0, x0, 16 - z0, y1, x1);
            case WEST -> box(16 - x1, y0, 16 - z1, 16 - x0, y1, 16 - z0);
            case NORTH -> box(z0, y0, 16 - x1, z1, y1, 16 - x0);
            default -> box(x0, y0, z0, x1, y1, z1);
        };
    }

    private static VoxelShape makeShape(Direction facing, boolean head) {
        VoxelShape top = rotate(facing, 0.0, 14.0, 0.0, 16.0, 16.0, 16.0);
        VoxelShape legA = head
                ? rotate(facing, 1.0, 0.0, 1.0, 3.0, 14.0, 3.0)
                : rotate(facing, 13.0, 0.0, 1.0, 15.0, 14.0, 3.0);
        VoxelShape legB = head
                ? rotate(facing, 1.0, 0.0, 13.0, 3.0, 14.0, 15.0)
                : rotate(facing, 13.0, 0.0, 13.0, 15.0, 14.0, 15.0);
        return Shapes.or(top, legA, legB);
    }

    private static Map<Direction, VoxelShape> buildShapes(boolean head) {
        Map<Direction, VoxelShape> map = new EnumMap<>(Direction.class);
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            map.put(direction, makeShape(direction, head));
        }
        return Map.copyOf(map);
    }

    public enum Part implements net.minecraft.util.StringRepresentable {
        HEAD("head"),
        FOOT("foot");

        private final String name;

        Part(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return this.name;
        }
    }
}
