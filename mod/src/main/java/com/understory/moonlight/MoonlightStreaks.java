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



/** 月光の条（streak）の実体化と強度。MoonlightEnvironmentServiceからの責務分割（Issue #633）。 */
final class MoonlightStreaks {
    private MoonlightStreaks() {
    }

    public static List<BlockPos> streakPositions() {
        ReefLayoutDefinition reef = UnderstoryContentManager.reefLayout(
                ResourceLocation.fromNamespaceAndPath("understory", "moon_forest"));
        if (reef == null) {
            return List.of();
        }
        List<Position> spine = List.of(
                MoonlightCycle.anchorPosition(reef, "letter_path_entrance"),
                MoonlightCycle.anchorPosition(reef, "approach_path"),
                MoonlightCycle.anchorPosition(reef, "main_turn_before_orchard"),
                MoonlightCycle.anchorPosition(reef, "unwritten_orchard"),
                MoonlightCycle.anchorPosition(reef, "main_turn_before_hut"),
                MoonlightCycle.anchorPosition(reef, "moon_view_hut"),
                MoonlightCycle.anchorPosition(reef, "main_turn_before_reading"),
                MoonlightCycle.anchorPosition(reef, "moon_reading_hill"),
                MoonlightCycle.anchorPosition(reef, "picking_hill"));
        Set<BlockPos> positions = new LinkedHashSet<>();
        for (int i = 0; i + 1 < spine.size(); i++) {
            Position from = spine.get(i);
            Position to = spine.get(i + 1);
            double distance = Math.sqrt(Math.pow(to.x() - from.x(), 2) + Math.pow(to.y() - from.y(), 2) + Math.pow(to.z() - from.z(), 2));
            int steps = Math.max(1, (int) Math.floor(distance / 4.0D));
            for (int step = 0; step <= steps; step++) {
                double t = step / (double) steps;
                int x = (int) Math.round(from.x() + (to.x() - from.x()) * t);
                int y = (int) Math.round(from.y() + (to.y() - from.y()) * t) + 1;
                int z = (int) Math.round(from.z() + (to.z() - from.z()) * t);
                positions.add(new BlockPos(x, y, z));
            }
        }
        return List.copyOf(positions);
    }

    public static boolean materializeStreak(ServerLevel level, String placementId, Position pos, ContentPlacementData state) {
        if (state.isMaterialized(placementId)) {
            return true;
        }
        BlockState streak = UnderstoryBlocks.MOONLIGHT_STREAK.get().defaultBlockState();
        for (BlockPos lightPos : streakPositions()) {
            BlockState current = level.getBlockState(lightPos);
            if (current.is(UnderstoryBlocks.MOONLIGHT_STREAK.get()) || MoonlightRoots.yieldsToMoonlight(current)) {
                level.setBlock(lightPos, streak, 3);
            }
        }
        state.markMaterializedAt(placementId, ContentPlacementService.PLACEMENT_SCHEMA_VERSION,
                new BlockPos(pos.x(), pos.y(), pos.z()).asLong());
        return true;
    }

    public static void updateStreakIntensity(ServerLevel level, MoonlightCycleData cycle) {
        int intensity = !cycle.active() ? 1 : switch (cycle.phase()) {
            case WANING -> 0;
            case HALF, WAXING -> 1;
            case FULL_MOON_WINDOW -> 2;
        };
        for (BlockPos pos : dynamicMoonlightPositions(level)) {
            if (!level.isLoaded(pos)) {
                continue;
            }
            BlockState current = level.getBlockState(pos);
            if (current.is(UnderstoryBlocks.MOONLIGHT_STREAK.get())
                    && current.getValue(MoonlightStreakBlock.INTENSITY) != intensity) {
                level.setBlock(pos, current.setValue(MoonlightStreakBlock.INTENSITY, intensity), 3);
            }
        }
    }

    public static List<BlockPos> dynamicMoonlightPositions(ServerLevel level) {
        Set<BlockPos> positions = new LinkedHashSet<>(streakPositions());
        String dimension = level.dimension().location().toString();
        for (PlacementIndex.IndexedPlacement indexed : UnderstoryContentManager.placementIndex().ofType(dimension, "molder_root")) {
            if (!ContentPlacementService.isPlacementActive(level, indexed.definition())) {
                continue;
            }
            Position pos = indexed.position();
            BlockPos base = new BlockPos(pos.x(), pos.y(), pos.z());
            positions.add(MoonlightRoots.rootGlintPosition(base, indexed.definition()));
        }
        return List.copyOf(positions);
    }

    public static long closeDelayTicksForVerification() {
        return MoonlightEnvironmentService.ROOT_CLOSE_DELAY_TICKS;
    }

}
