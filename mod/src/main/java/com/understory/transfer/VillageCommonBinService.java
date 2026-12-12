package com.understory.transfer;

import com.understory.block.UnderstoryBlocks;
import com.understory.discard.DiscardSiteService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/**
 * VS-03：村の共同箱の最小実体化。
 * 村の地形生成は VS-10 に委ね、ここでは配置表アンカーへ機能接触点だけを登録・配置する。
 */
public final class VillageCommonBinService {
    public static final String ANCHOR_NAME = "village_common_bin";

    private VillageCommonBinService() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        ServerLevel country = event.getServer().getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (country != null) {
            ensurePlaced(country);
        }
    }

    public static BlockPos anchorPos() {
        return DiscardSiteService.resolveDriftBeachAnchor(ANCHOR_NAME);
    }

    public static boolean ensurePlaced(ServerLevel country) {
        BlockPos pos = anchorPos();
        country.getChunkSource().getChunk(pos.getX() >> 4, pos.getZ() >> 4, true);
        boolean changed = false;
        var below = country.getBlockState(pos.below());
        if (below.getCollisionShape(country, pos.below()).isEmpty() || !below.getFluidState().isEmpty()) {
            changed |= country.setBlock(pos.below(), Blocks.COARSE_DIRT.defaultBlockState(), 3);
        }
        var current = country.getBlockState(pos);
        if (!current.is(UnderstoryBlocks.VILLAGE_COMMON_BIN.get())
                || current.getValue(com.understory.trashbin.PassageBlock.HALF) != net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER) {
            changed |= country.setBlock(pos, UnderstoryBlocks.VILLAGE_COMMON_BIN.get().defaultBlockState(), 3);
            current = country.getBlockState(pos);
        }
        if (current.is(UnderstoryBlocks.VILLAGE_COMMON_BIN.get())
                && country.getBlockState(pos.above()).canBeReplaced()) {
            changed |= country.setBlock(pos.above(), current.setValue(
                    com.understory.trashbin.PassageBlock.HALF,
                    net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER), 3);
        }
        return changed;
    }
}
