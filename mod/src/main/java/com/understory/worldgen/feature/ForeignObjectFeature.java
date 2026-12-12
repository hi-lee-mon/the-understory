package com.understory.worldgen.feature;

import com.understory.foreign.ForeignChunkService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/**
 * S2-06：共有異物の論理配置を正式worldgen契機へ乗せるfeature。
 * 偽表示ブロックは非発見者へ見せられないため、ここでは地形を書き換えず、
 * 世界一意のサイト種付けだけを行う。地表捕捉は後続の段階ジョブへ分ける。
 */
public class ForeignObjectFeature extends Feature<NoneFeatureConfiguration> {
    private static final java.util.concurrent.atomic.AtomicLong TARGET_EVALUATIONS = new java.util.concurrent.atomic.AtomicLong();

    public ForeignObjectFeature() {
        super(NoneFeatureConfiguration.CODEC);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        ServerLevel level = context.level().getLevel();
        if (!level.dimension().equals(Level.OVERWORLD)) {
            return false;
        }
        BlockPos planned = ForeignChunkService.plannedSharedForeignPlanarPosition(level.getServer());
        ChunkPos plannedChunk = new ChunkPos(planned);
        ChunkPos placedChunk = new ChunkPos(context.origin());
        if (!plannedChunk.equals(placedChunk)) {
            return false;
        }
        TARGET_EVALUATIONS.incrementAndGet();
        int surfaceY = context.level().getHeight(Heightmap.Types.WORLD_SURFACE_WG, planned.getX(), planned.getZ());
        BlockPos surfacePos = new BlockPos(planned.getX(), surfaceY - 1, planned.getZ());
        var surfaceState = context.level().getBlockState(surfacePos);
        if (surfaceY <= context.level().getSeaLevel() + 1 || !surfaceState.getFluidState().isEmpty()) {
            // 海上・水底へ固定すると初回の異物が読めない。目標chunkの評価後に限り、
            // 従来どおり陸地探索へ逃がす。未評価のままfallbackすると正式featureが死ぬ。
            return ForeignChunkService.queueSharedForeignFallbackFromWorldgen(level.getServer());
        }
        return ForeignChunkService.queueSharedForeignFromWorldgen(level.getServer(), surfaceY);
    }

    /** 起動時検証が、biome modifier経由で目標chunkまで評価されたことを確認する。 */
    public static long targetEvaluationsForVerification() {
        return TARGET_EVALUATIONS.get();
    }
}
