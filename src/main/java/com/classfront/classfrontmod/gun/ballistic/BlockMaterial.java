package com.classfront.classfrontmod.gun.ballistic;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.resources.ResourceLocation;

/**
 * 方块材质穿透表。penetrationThickness 为单格穿透“厚度”（格单位，约数）；
 * -1 表示不可穿透（黑曜石 / 基岩）。
 */
public enum BlockMaterial {
    WOOD(0.5),
    DIRT(0.4),
    SAND(0.4),
    METAL(0.2),
    STONE(0.8),
    GLASS(0.1),
    UNBREAKABLE(-1.0);

    public final double penetrationThickness;

    BlockMaterial(double thickness) {
        this.penetrationThickness = thickness;
    }

    public boolean canPenetrate() {
        return penetrationThickness >= 0.0;
    }

    /** 由方块推断材质（1.21 已移除 BlockMaterial，改用方块注册名启发式）。 */
    public static BlockMaterial forBlock(Block block) {
        if (block == Blocks.OBSIDIAN || block == Blocks.BEDROCK
                || block == Blocks.END_PORTAL_FRAME || block == Blocks.REINFORCED_DEEPSLATE) {
            return UNBREAKABLE;
        }
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
        String name = id.getPath();
        if (name.contains("glass") || name.contains("pane")) return GLASS;
        if (name.contains("wood") || name.contains("plank") || name.contains("log")
                || name.contains("door") || name.contains("fence") || name.contains("trapdoor")) return WOOD;
        if (name.contains("metal") || name.contains("iron") || name.contains("copper")
                || name.contains("gold") || name.contains("diamond") || name.contains("netherite")
                || block == Blocks.ANVIL || block == Blocks.CHAIN) return METAL;
        if (name.contains("sand") || name.contains("gravel") || name.contains("mud")) return SAND;
        if (name.contains("dirt") || name.contains("grass") || name.contains("mycelium")
                || name.contains("podzol") || name.contains("farm")) return DIRT;
        return STONE;
    }

    public static BlockMaterial forState(BlockState state) {
        return forBlock(state.getBlock());
    }

    /** 供体积方块判定复用（避免未使用警告）。 */
    public static BlockMaterial at(net.minecraft.world.level.Level level, BlockPos pos) {
        return forState(level.getBlockState(pos));
    }
}
