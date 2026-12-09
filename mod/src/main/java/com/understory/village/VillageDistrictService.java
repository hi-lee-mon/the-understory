package com.understory.village;

import com.understory.TheUnderstory;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.discard.DiscardSiteService;
import com.understory.transfer.VillageCommonBinService;
import com.understory.world.SharedWorldStateData;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/**
 * VS-10：村区画の骨格に乗る最小実体。
 * 地形そのものは IslandSkeleton が作り、ここでは帰還の共同箱・灯り・村成立状態だけを結線する。
 */
public final class VillageDistrictService {
    private static final ResourceLocation DRIFT_BEACH = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "drift_beach");
    private static final String LIGHT_PREFIX = "village_light_";

    private VillageDistrictService() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        ServerLevel country = event.getServer().getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (country != null) {
            ensurePlaced(country, event.getServer());
        }
    }

    public static boolean ensurePlaced(ServerLevel country, MinecraftServer server) {
        boolean changed = VillageCommonBinService.ensurePlaced(country);
        ReefLayoutDefinition beach = UnderstoryContentManager.reefLayout(DRIFT_BEACH);
        if (beach != null) {
            for (LayoutAnchor anchor : beach.anchors()) {
                if (anchor.name().startsWith(LIGHT_PREFIX)) {
                    changed |= ensureLamp(country, anchor);
                }
            }
        }

        SharedWorldStateData shared = DiscardSiteService.sharedData(server);
        if (!shared.villageEstablished() || shared.villageLevel() < 1) {
            shared.setVillageState(true, Math.max(1, shared.villageLevel()));
            changed = true;
        }
        return changed;
    }

    private static boolean ensureLamp(ServerLevel level, LayoutAnchor anchor) {
        Position position = anchor.position();
        level.getChunkSource().getChunk(position.x() >> 4, position.z() >> 4, true);
        int groundY = groundY(level, position.x(), position.z());
        if (groundY < 0) {
            return false;
        }
        boolean tall = anchor.name().contains("route") || anchor.name().contains("plaza");
        int postHeight = tall ? 2 : 1;
        boolean changed = false;
        for (int offset = 1; offset <= postHeight; offset++) {
            changed |= placeIfFree(level, new BlockPos(position.x(), groundY + offset, position.z()), Blocks.OAK_FENCE.defaultBlockState());
        }
        changed |= placeIfFree(level, new BlockPos(position.x(), groundY + postHeight + 1, position.z()), Blocks.LANTERN.defaultBlockState());
        return changed;
    }

    private static boolean placeIfFree(ServerLevel level, BlockPos pos, BlockState desired) {
        BlockState current = level.getBlockState(pos);
        if (current.is(desired.getBlock())) {
            return false;
        }
        if (!current.isAir() && !current.canBeReplaced()) {
            return false;
        }
        return level.setBlock(pos, desired, 3);
    }

    /** 灯り柱そのものを地表と誤認しないよう、村の地表材へ限定して掘り下げる。 */
    private static int groundY(ServerLevel level, int x, int z) {
        for (int y = 95; y >= 35; y--) {
            BlockState state = level.getBlockState(new BlockPos(x, y, z));
            if (state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(Blocks.GRAVEL) || state.is(Blocks.STONE)) {
                return y;
            }
        }
        return -1;
    }
}
