package com.understory.discard;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ReefLayoutDefinitions.AllocationRegion;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.foreign.UnderstoryEntities;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.salvage.ContentPlacementIds;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectData;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.world.SharedWorldStateData;
import com.understory.worldgen.IslandSkeleton;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;



/** 共同区画の割当と床の実体化。DiscardHeapServiceからの責務分割（Issue #629）。 */
final class DiscardHeapPlots {
    private DiscardHeapPlots() {
    }

    public static BlockPos assignCommunalPlot(MinecraftServer server, UUID owner) {
        SharedWorldStateData data = DiscardSiteService.sharedData(server);
        Long existing = data.communalPlotAssignments().get(owner);
        if (existing != null) {
            return BlockPos.of(existing);
        }
        AllocationRegion region = allocationRegion(DiscardHeapService.COMMUNAL_PLOT_PURPOSE);
        Set<Long> occupiedColumns = new HashSet<>();
        for (long packed : data.communalPlotAssignments().values()) {
            BlockPos assigned = BlockPos.of(packed);
            occupiedColumns.add(BlockPos.asLong(assigned.getX(), 0, assigned.getZ()));
        }
        long mixed = owner.getMostSignificantBits()
                ^ Long.rotateRight(owner.getLeastSignificantBits(), 29)
                ^ 0x51A7D1E5L;
        int start = (int) Math.floorMod(mixed, region.slotCount());
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            throw new IllegalStateException("The Understory 次元が登録されていません");
        }
        for (int offset = 0; offset < region.slotCount(); offset++) {
            Position slot = region.slotCenter((start + offset) % region.slotCount());
            level.getChunkSource().getChunk(slot.x() >> 4, slot.z() >> 4, true);
            BlockPos candidate = new BlockPos(slot.x(), IslandSkeleton.firstAirYAt(slot.x(), slot.z()), slot.z());
            if (!occupiedColumns.contains(BlockPos.asLong(candidate.getX(), 0, candidate.getZ()))) {
                data.assignCommunalPlot(owner, candidate.asLong());
                return candidate;
            }
        }
        throw new IllegalStateException("共同堆積の個別区画割当領域が満杯です: " + region.name());
    }

    static AllocationRegion allocationRegion(String purpose) {
        ReefLayoutDefinition beach = UnderstoryContentManager.reefLayout(DiscardHeapService.DRIFT_BEACH);
        if (beach == null) {
            throw new IllegalStateException("漂着浜の環礁アンカー配置表が読み込まれていません");
        }
        for (AllocationRegion region : beach.allocationRegions()) {
            if (region.purpose().equals(purpose)) {
                return region;
            }
        }
        throw new IllegalStateException("漂着浜に割当領域がありません: " + purpose);
    }

    static void materializeFloor(ServerLevel level, BlockPos center, int radius, boolean communal) {
        boolean needsShaping = !level.getBlockState(center.offset(0, 0, -1)).is(Blocks.OAK_SIGN);
        for (int dx = -radius; dx <= radius && !needsShaping; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                BlockState floor = floorStateFor(dx, dz, radius, communal);
                BlockState current = level.getBlockState(center.offset(dx, -1, dz));
                if (!current.is(floor.getBlock()) && isNaturalTerrainAtFloor(current)) {
                    needsShaping = true;
                    break;
                }
            }
        }
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                BlockPos floorPos = center.offset(dx, -1, dz);
                BlockState floor = floorStateFor(dx, dz, radius, communal);
                BlockState floorState = level.getBlockState(floorPos);
                if (!floorState.is(floor.getBlock())
                        && (floorState.isAir() || (needsShaping && (floorState.canBeReplaced() || isNaturalTerrainAtFloor(floorState))))) {
                    level.setBlock(floorPos, floor, 3);
                }
                if (needsShaping && Math.abs(dx) <= 1 && Math.abs(dz) <= 1) {
                    for (int dy = 0; dy <= 2; dy++) {
                        BlockPos airPos = center.offset(dx, dy, dz);
                        if (isNaturalTerrain(level.getBlockState(airPos))) {
                            level.setBlock(airPos, Blocks.AIR.defaultBlockState(), 3);
                        }
                    }
                }
            }
        }
    }

    static BlockState floorStateFor(int dx, int dz, int radius, boolean communal) {
        boolean edge = Math.abs(dx) == radius || Math.abs(dz) == radius;
        if (edge) {
            return Blocks.GRAVEL.defaultBlockState();
        }
        if (communal) {
            return Blocks.COARSE_DIRT.defaultBlockState();
        }
        return (dx + dz) % 2 == 0
                ? Blocks.COARSE_DIRT.defaultBlockState()
                : Blocks.MUD.defaultBlockState();
    }

    static boolean isNaturalTerrainAtFloor(BlockState state) {
        return isNaturalTerrain(state) || state.is(Blocks.COARSE_DIRT);
    }

    static boolean isNaturalTerrain(BlockState state) {
        return state.is(Blocks.SAND)
                || state.is(Blocks.SANDSTONE)
                || state.is(Blocks.DIRT)
                || state.is(Blocks.GRASS_BLOCK)
                || state.is(Blocks.GRAVEL)
                || state.is(Blocks.STONE)
                || state.is(Blocks.CLAY);
    }

    static void clearCommunalPlot(ServerLevel level, BlockPos center) {
        if (!level.getBlockState(center.offset(0, 0, -1)).is(Blocks.OAK_SIGN)) {
            return;
        }
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = 0; dy <= 2; dy++) {
                    BlockPos pos = center.offset(dx, dy, dz);
                    Block block = level.getBlockState(pos).getBlock();
                    if (block == Blocks.OAK_SIGN
                            || block == Blocks.SMOOTH_STONE_SLAB
                            || block == Blocks.OAK_PLANKS
                            || block == Blocks.COARSE_DIRT
                            || block == Blocks.COBBLESTONE
                            || block == Blocks.WHITE_WOOL
                            || block == Blocks.MOSS_BLOCK) {
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                    }
                }
            }
        }
    }

}
