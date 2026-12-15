package com.understory.chapter.effect.handlers;

import com.understory.chapter.effect.EndingEffectHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

/**
 * HG-0108g：test章用の章クリアeffect。望む状態＝アリーナ中心へsea lanternの目印が置かれていること。
 * desired-state冪等：既に置かれていれば何もせず完了、なければ置いて完了する。
 * 実害のない検証専用typeで、本番章は参照しない（contract scope=test）。
 */
public final class TestChapterClearEffectHandler implements EndingEffectHandler {
    public static final String TYPE = "test_chapter_clear";

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public boolean reconcile(Context context) {
        BlockPos marker = markerPos(context);
        if (context.level().getBlockState(marker).is(Blocks.SEA_LANTERN)) {
            return true;
        }
        context.level().setBlock(marker, Blocks.SEA_LANTERN.defaultBlockState(), 3);
        return context.level().getBlockState(marker).is(Blocks.SEA_LANTERN);
    }

    /** fixtureが世界側の状態を確かめるための公開入口。 */
    public static BlockPos markerPos(Context context) {
        return arenaPos(context);
    }

    public static BlockPos arenaPos(Context context) {
        return com.understory.chapter.GameplayAdapters.resolve(com.understory.chapter.TestChapter02Adapter.ID)
                .flatMap(adapter -> adapter.arenaCenter(context.server()))
                .map(pos -> pos.above())
                .orElse(new BlockPos(480, 65, -170));
    }
}
