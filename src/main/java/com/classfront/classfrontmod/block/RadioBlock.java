package com.classfront.classfrontmod.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.EnumMap;
import java.util.Map;

/**
 * 老式木壳收音机。占不满一整格：机身只有 14x9x8，顶上伸出提手和天线，
 * 所以自己算了碰撞/轮廓形状，并按朝向旋转。
 */
public class RadioBlock extends HorizontalDirectionalBlock {

    public static final BooleanProperty ON = BooleanProperty.create("on");

    /** 开着的收音机给 15 格红石信号，可以拿来当开关用。 */
    private static final int SIGNAL_STRENGTH = 15;
    private static final int LIGHT_WHEN_ON = 9;

    public static final MapCodec<RadioBlock> CODEC = simpleCodec(RadioBlock::new);

    /**
     * 朝向 -> 形状。模型是"正面朝北"建的，按方块状态的 y 旋转规则换算：
     * east: (x,z) -> (16-z, x) ; south: (16-x, 16-z) ; west: (z, 16-x)
     */
    private static final Map<Direction, VoxelShape> SHAPES = buildShapes();

    public RadioBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(ON, false));
    }

    @Override
    protected MapCodec<RadioBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, ON);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState()
                .setValue(FACING, context.getHorizontalDirection().getOpposite())
                .setValue(ON, false);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (!level.isClientSide) {
            boolean on = !state.getValue(ON);
            level.setBlock(pos, state.setValue(ON, on), Block.UPDATE_ALL);
            SoundEvent click = on ? SoundEvents.WOODEN_BUTTON_CLICK_ON : SoundEvents.WOODEN_BUTTON_CLICK_OFF;
            level.playSound(null, pos, click, SoundSource.BLOCKS, 0.5F, on ? 0.7F : 0.55F);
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

    @Override
    protected boolean isSignalSource(BlockState state) {
        return true;
    }

    @Override
    protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return state.getValue(ON) ? SIGNAL_STRENGTH : 0;
    }

    @Override
    protected int getDirectSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return state.getValue(ON) ? SIGNAL_STRENGTH : 0;
    }

    /** 开着的收音机自己会发一点光（刻度盘的暖光）。 */
    public static int lightEmission(BlockState state) {
        return state.getValue(ON) ? LIGHT_WHEN_ON : 0;
    }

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
        VoxelShape body = rotate(facing, 1.0, 0.0, 4.0, 15.0, 9.0, 12.0);
        VoxelShape handle = rotate(facing, 5.0, 9.0, 7.0, 11.0, 13.0, 9.0);
        VoxelShape antenna = rotate(facing, 13.0, 9.0, 5.0, 14.0, 15.0, 6.0);
        return Shapes.or(body, handle, antenna);
    }

    private static Map<Direction, VoxelShape> buildShapes() {
        Map<Direction, VoxelShape> map = new EnumMap<>(Direction.class);
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            map.put(direction, makeShape(direction));
        }
        return Map.copyOf(map);
    }
}
