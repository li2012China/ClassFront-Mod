package com.classfront.classfrontmod.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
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
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.EnumMap;
import java.util.Map;

/**
 * 广播铃：壁挂式扩音喇叭。必须吸附在墙上（只能贴墙放，墙没了就掉落），
 * 且背面紧贴墙面（模型背面在 z=16 的墙边界，放置后不留缝）。
 * 白色盒体 + 深色穿孔格栅，顶部一小块贴墙支架。空手右键摇一下，"叮"一声。
 */
public class BroadcastBellBlock extends HorizontalDirectionalBlock {

    public static final MapCodec<BroadcastBellBlock> CODEC = simpleCodec(BroadcastBellBlock::new);

    private static final Map<Direction, VoxelShape> SHAPES = buildShapes();

    public BroadcastBellBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<BroadcastBellBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    /** 只能贴在墙的侧面：点击墙的侧面就把正面朝外；点地面/天花板则朝玩家看的方向。 */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction dir = context.getClickedFace();
        dir = dir.getAxis() == Direction.Axis.Y
                ? context.getHorizontalDirection().getOpposite()
                : dir.getOpposite();
        BlockState state = this.defaultBlockState().setValue(FACING, dir);
        return state.canSurvive(context.getLevel(), context.getClickedPos()) ? state : null;
    }

    /** 背后必须有结实的墙，否则不吸附、放不上。 */
    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        Direction dir = state.getValue(FACING);
        BlockPos wall = pos.relative(dir.getOpposite());
        return level.getBlockState(wall).isFaceSturdy(level, wall, dir);
    }

    /** 支撑墙被敲掉时，喇叭跟着掉落。 */
    @Override
    public BlockState updateShape(BlockState state, Direction facing, BlockState neighborState,
                                  LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (state.getValue(FACING).getOpposite() == facing && !state.canSurvive(level, pos)) {
            return Blocks.AIR.defaultBlockState();
        }
        return super.updateShape(state, facing, neighborState, level, pos, neighborPos);
    }

    /** 右键摇一下铃。 */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (!level.isClientSide) {
            level.playSound(null, pos, SoundEvents.BELL_BLOCK, SoundSource.BLOCKS, 1.0F, 1.0F);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES.get(state.getValue(FACING));
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES.get(state.getValue(FACING));
    }

    /** 模型是"正面朝北"建的（背面在 z=16 的墙边界），按方块状态 y 旋转规则换算（同 RadioBlock）。 */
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
        VoxelShape body = rotate(facing, 3.5, 2.0, 10.0, 12.5, 12.5, 16.0);
        VoxelShape grille = rotate(facing, 5.0, 4.0, 9.4, 11.0, 10.5, 10.0);
        VoxelShape bracket = rotate(facing, 5.0, 11.0, 15.3, 11.0, 12.5, 16.0);
        return Shapes.or(body, grille, bracket);
    }

    private static Map<Direction, VoxelShape> buildShapes() {
        Map<Direction, VoxelShape> map = new EnumMap<>(Direction.class);
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            map.put(direction, makeShape(direction));
        }
        return Map.copyOf(map);
    }
}
