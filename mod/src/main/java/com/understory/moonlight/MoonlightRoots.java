package com.understory.moonlight;

import com.understory.block.UnderstoryBlocks;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.PlacementIndex;
import com.understory.content.UnderstoryContentManager;
import com.understory.foreign.UnderstoryEntities;
import com.understory.network.MoonlightCycleSyncPayload;
import com.understory.persistence.PersistentEntityLifecycleService;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;



/** 月光の根の開閉と実体化。MoonlightEnvironmentServiceからの責務分割（Issue #633）。 */
final class MoonlightRoots {
    private MoonlightRoots() {
    }

    public static boolean materializeRoot(ServerLevel level, String placementId, PlacementDefinition placement, Position pos, ContentPlacementData state) {
        if (state.isMaterialized(placementId)) {
            return true;
        }
        BlockPos base = new BlockPos(pos.x(), pos.y(), pos.z());
        for (BlockPos rootPos : rootWallPositions(base, rootAxis(placement), rootRadius(placement))) {
            BlockState current = level.getBlockState(rootPos);
            if (current.is(UnderstoryBlocks.MOONLIGHT_STREAK.get()) || current.is(Blocks.CHEST) || current.is(Blocks.OAK_SIGN)) {
                continue;
            }
            level.setBlock(rootPos, UnderstoryBlocks.MOLDER_ROOT.get().defaultBlockState(), 3);
        }
        // 枝路の根は主径の月光の筋から外れる。根口へだけ落ちる小さな月光を添え、
        // 「光が鍵」のルールを保ちながら枝路全体へ誘導線を伸ばさない。
        BlockPos glint = rootGlintPosition(base, placement);
        BlockState glintCurrent = level.getBlockState(glint);
        if (yieldsToMoonlight(glintCurrent) || glintCurrent.is(Blocks.MANGROVE_ROOTS)) {
            level.setBlock(glint, UnderstoryBlocks.MOONLIGHT_STREAK.get().defaultBlockState(), 3);
        }
        state.markMaterializedAt(placementId, ContentPlacementService.PLACEMENT_SCHEMA_VERSION, base.asLong());
        return true;
    }

    static boolean yieldsToMoonlight(BlockState state) {
        return state.isAir()
                || state.canBeReplaced()
                || state.is(Blocks.OAK_LEAVES)
                || state.is(UnderstoryBlocks.LETTER_LEAF.get())
                || state.is(UnderstoryBlocks.FIREFLY_GLOW.get());
    }

    public static String rootAxis(PlacementDefinition placement) {
        return placement.subject().orElse("x").endsWith("_z") ? "z" : "x";
    }

    public static BlockPos rootGlintPosition(BlockPos base, PlacementDefinition placement) {
        return "z".equals(rootAxis(placement)) ? base.offset(-1, 1, 0) : base.offset(0, 1, 1);
    }

    public static int rootRadius(PlacementDefinition placement) {
        return placement.subject().orElse("").startsWith("forced") ? 4 : 2;
    }

    public static List<BlockPos> rootWallPositions(BlockPos base, String axis, int radius) {
        List<BlockPos> positions = new ArrayList<>();
        for (int side = -radius; side <= radius; side++) {
            for (int dy = 1; dy <= 2; dy++) {
                positions.add("z".equals(axis)
                        ? new BlockPos(base.getX(), base.getY() + dy, base.getZ() + side)
                        : new BlockPos(base.getX() + side, base.getY() + dy, base.getZ()));
            }
        }
        return positions;
    }

    public static List<BlockPos> rootPassagePositions(BlockPos base) {
        return List.of(base.above(), base.above(2));
    }

    public static boolean rootIsOpen(ServerLevel level, BlockPos base) {
        return rootPassagePositions(base).stream().anyMatch(pos -> level.getBlockState(pos).isAir());
    }

    static void updateRoots(ServerLevel level) {
        for (ServerPlayer player : level.players()) {
            if (MoonlightEnvironmentService.isInMoonForest(player.blockPosition())) {
                tryOpenRootsForPlayer(level, player);
            }
        }
        closeEmptyDynamicRoots(level, level.getServer().getTickCount());
    }

    public static void closeEmptyDynamicRoots(ServerLevel level, long now) {
        ContentPlacementData placements = ContentPlacementService.placementData(level.getServer());
        String dimension = level.dimension().location().toString();
        for (PlacementIndex.IndexedPlacement indexed : com.understory.content.UnderstoryContentManager.placementIndex().ofType(dimension, "molder_root")) {
            String placementId = indexed.id().toString();
            if (indexed.definition().subject().orElse("").startsWith("forced")
                    || !ContentPlacementService.isPlacementActive(level, indexed.definition())) {
                continue;
            }
            Optional<Long> materialized = placements.materializedPosition(placementId);
            if (materialized.isEmpty()) {
                continue;
            }
            BlockPos base = BlockPos.of(materialized.orElseThrow());
            if (!level.isLoaded(base) || !rootIsOpen(level, base)) {
                MoonlightEnvironmentService.EMPTY_DYNAMIC_ROOT_SINCE.remove(placementId);
                continue;
            }
            boolean occupied = level.players().stream()
                    .filter(player -> player.isAlive() && !player.isSpectator())
                    .anyMatch(player -> player.distanceToSqr(base.getCenter()) <= 6.0D * 6.0D);
            if (occupied) {
                MoonlightEnvironmentService.EMPTY_DYNAMIC_ROOT_SINCE.remove(placementId);
                continue;
            }
            long emptySince = MoonlightEnvironmentService.EMPTY_DYNAMIC_ROOT_SINCE.computeIfAbsent(placementId, ignored -> now);
            if (now - emptySince >= MoonlightEnvironmentService.ROOT_CLOSE_DELAY_TICKS) {
                closeRoot(level, base);
                MoonlightEnvironmentService.EMPTY_DYNAMIC_ROOT_SINCE.remove(placementId);
            }
        }
    }

    public static void tryOpenRootsForPlayer(ServerLevel level, ServerPlayer player) {
        ContentPlacementData placements = ContentPlacementService.placementData(level.getServer());
        String dimension = level.dimension().location().toString();
        for (PlacementIndex.IndexedPlacement indexed : com.understory.content.UnderstoryContentManager.placementIndex().ofType(dimension, "molder_root")) {
            String placementId = indexed.id().toString();
            if (!ContentPlacementService.isPlacementActive(level, indexed.definition())) {
                continue;
            }
            Optional<Long> materialized = placements.materializedPosition(placementId);
            if (materialized.isEmpty()) {
                continue;
            }
            BlockPos base = BlockPos.of(materialized.orElseThrow());
            if (!level.isLoaded(base) || rootIsOpen(level, base) || player.distanceToSqr(base.getCenter()) > 4.0D * 4.0D) {
                continue;
            }
            if (!MoonlightCycle.isMoonlit(level, base)) {
                continue;
            }
            openRoot(level, base);
            com.understory.measurement.MeasurementGameplayService.recordMoonRootOpened(player);
        }
    }

    public static void openRoot(ServerLevel level, BlockPos base) {
        for (BlockPos passage : rootPassagePositions(base)) {
            if (level.getBlockState(passage).is(com.understory.block.UnderstoryBlocks.MOLDER_ROOT.get())) {
                level.setBlock(passage, Blocks.AIR.defaultBlockState(), 3);
            }
        }
        level.playSound(null, base, com.understory.sound.UnderstorySoundEvents.WORLD_MOONROOT_OPEN.get(), SoundSource.BLOCKS, 0.8F, 1.0F);
    }

    public static void closeRoot(ServerLevel level, BlockPos base) {
        for (BlockPos passage : rootPassagePositions(base)) {
            if (level.getBlockState(passage).isAir()) {
                level.setBlock(passage, UnderstoryBlocks.MOLDER_ROOT.get().defaultBlockState(), 3);
            }
        }
        level.playSound(null, base, com.understory.sound.UnderstorySoundEvents.WORLD_MOONROOT_CLOSE.get(), SoundSource.BLOCKS, 0.75F, 1.0F);
    }

}
