package com.understory.chapter.effect.handlers;

import com.understory.chapter.effect.EndingEffectHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * HG-0108g：test章用の選択世界差分effect。望む状態＝選択肢ごとのconfig `block` が
 * アリーナ脇へ置かれていること。選択肢A/Bで別のblockが出ることをfixtureが確認する。
 */
public final class TestWorldDifferenceEffectHandler implements EndingEffectHandler {
    public static final String TYPE = "test_world_difference";

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public boolean reconcile(Context context) {
        Block block = BuiltInRegistries.BLOCK.getOptional(
                ResourceLocation.parse(context.configString("block", "minecraft:glass"))).orElse(Blocks.GLASS);
        BlockPos pos = differencePos(context);
        if (context.level().getBlockState(pos).is(block)) {
            return true;
        }
        context.level().setBlock(pos, block.defaultBlockState(), 3);
        return context.level().getBlockState(pos).is(block);
    }

    public static BlockPos differencePos(Context context) {
        int offset = Math.floorMod(context.effect().id().hashCode(), 4) + 1;
        return TestChapterClearEffectHandler.arenaPos(context).east(offset);
    }

}
