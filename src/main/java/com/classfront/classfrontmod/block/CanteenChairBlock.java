package com.classfront.classfrontmod.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.EnumMap;
import java.util.Map;

/**
 * 食堂椅：木坐板 + 木靠背 + 4 条金属腿，占不满一整格，按朝向旋转。
 * 模型"座面朝北"建（靠背在 +Z 南侧），放置时正面朝向放置的玩家。
 */
public class CanteenChairBlock extends HorizontalDirectionalBlock {

    public static final MapCodec<CanteenChairBlock> CODEC = simpleCodec(CanteenChairBlock::new);

    private static final Map<Direction, VoxelShape> SHAPES = buildShapes();

    public CanteenChairBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<CanteenChairBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState()
                .setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES.get(state.getValue(FACING));
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES.get(state.getValue(FACING));
    }

    /** 模型"正面朝北"（靠背在 +Z），按方块状态 y 旋转规则换算（同 BroadcastBellBlock）。 */
    private static VoxelShape rotate(Direction facing, double x0, double y0, double z0,
                                     double x1, double y1, double z1) {
        return switch (facing) {
            case SOUTH -> box(16 - x1, y0, 16 - z1, 16 - x0, y1, 16 - z0);
            case WEST -> box(z0, y0, 16 - x1, z1, y1, 16 - x0);
            case EAST -> box(16 - z1, y0, x0, 16 - z0, y1, x1);
            default -> box(x0, y0, z0, x1, y1, z1);
        };
    }

    private static VoxelShape makeShape(Direction facing) {
        VoxelShape seat = rotate(facing, 2.0, 12.0, 2.0, 14.0, 14.0, 14.0);
        VoxelShape back = rotate(facing, 2.0, 14.0, 12.0, 14.0, 24.0, 14.0);
        VoxelShape legNw = rotate(facing, 2.0, 0.0, 2.0, 4.0, 12.0, 4.0);
        VoxelShape legNe = rotate(facing, 12.0, 0.0, 2.0, 14.0, 12.0, 4.0);
        VoxelShape legSw = rotate(facing, 2.0, 0.0, 12.0, 4.0, 12.0, 14.0);
        VoxelShape legSe = rotate(facing, 12.0, 0.0, 12.0, 14.0, 12.0, 14.0);
        return Shapes.or(seat, back, legNw, legNe, legSw, legSe);
    }

    private static Map<Direction, VoxelShape> buildShapes() {
        Map<Direction, VoxelShape> map = new EnumMap<>(Direction.class);
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            map.put(direction, makeShape(direction));
        }
        return Map.copyOf(map);
    }
}
