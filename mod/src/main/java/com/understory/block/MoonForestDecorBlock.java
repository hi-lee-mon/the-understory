package com.understory.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** S2-11：月の林の小型装飾。tickや物理を持たず、視覚密度だけを担当する。 */
public class MoonForestDecorBlock extends Block {
    private final VoxelShape shape;

    public MoonForestDecorBlock(Properties properties, VoxelShape shape) {
        super(properties);
        this.shape = shape;
    }

    public static VoxelShape smallCenteredShape(double size) {
        double min = 8.0D - size / 2.0D;
        double max = 8.0D + size / 2.0D;
        return Block.box(min, min, min, max, max, max);
    }

    public static VoxelShape paperShape() {
        return Block.box(2.0D, 0.0D, 2.0D, 14.0D, 14.0D, 14.0D);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shape;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.empty();
    }
}
