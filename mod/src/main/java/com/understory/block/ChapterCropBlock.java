package com.understory.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** VS-26：結末差分を示す骨格作物。成長・収穫経済は後続チケットへ残し、共有世界の見た目差だけを持つ。 */
public class ChapterCropBlock extends BushBlock {
    public static final MapCodec<ChapterCropBlock> CODEC = simpleCodec(ChapterCropBlock::new);
    private static final VoxelShape SHAPE = box(2.0D, 0.0D, 2.0D, 14.0D, 13.0D, 14.0D);

    public ChapterCropBlock(Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<ChapterCropBlock> codec() {
        return CODEC;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected boolean mayPlaceOn(BlockState state, BlockGetter level, BlockPos pos) {
        return state.is(Blocks.FARMLAND);
    }
}
