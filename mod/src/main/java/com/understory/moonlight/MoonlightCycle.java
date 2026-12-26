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



/** 月光cycleのデータと同期。MoonlightEnvironmentServiceからの責務分割（Issue #633）。 */
final class MoonlightCycle {
    private MoonlightCycle() {
    }

    public static MoonlightCycleData cycleData(MinecraftServer server) {
        return server.overworld().getDataStorage()
                .computeIfAbsent(MoonlightCycleData.factory(), MoonlightCycleData.DATA_NAME);
    }

    static Position anchorPosition(ReefLayoutDefinition reef, String name) {
        LayoutAnchor anchor = reef.anchor(name);
        if (anchor == null) {
            throw new IllegalStateException("月の林アンカーが不足: " + name);
        }
        return anchor.position();
    }

    public static boolean isMoonlit(ServerLevel level, BlockPos pos) {
        for (int dx = -3; dx <= 3; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -3; dz <= 3; dz++) {
                    if (level.getBlockState(pos.offset(dx, dy, dz)).is(UnderstoryBlocks.MOONLIGHT_STREAK.get())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    static void firePhaseCue(ServerLevel level, MoonlightCycleData cycle) {
        firePhaseCue(level, cycle, level.players());
    }

    public static void firePhaseCue(ServerLevel level, MoonlightCycleData cycle, List<ServerPlayer> players) {
        boolean fullWindow = cycle.phase() == MoonlightCycleData.Phase.FULL_MOON_WINDOW;
        for (ServerPlayer player : players) {
            if (player.level() != level) {
                continue;
            }
            player.playNotifySound(
                    com.understory.sound.UnderstorySoundEvents.WORLD_MOON_PHASE.get(),
                    SoundSource.AMBIENT,
                    fullWindow ? 0.95F : 0.7F,
                    fullWindow ? 1.0F : 0.82F);
        }
    }

    public static void syncCycle(MinecraftServer server, ServerLevel level, MoonlightCycleData cycle) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.level() == level) {
                syncCycleToPlayer(player, cycle);
            }
        }
    }

    public static void syncCycleToPlayer(ServerPlayer player, MoonlightCycleData cycle) {
        PacketDistributor.sendToPlayer(player, new MoonlightCycleSyncPayload(
                cycle.active(), cycle.phase().ordinal(), cycle.phaseTicks(), cycle.cycleTicks()));
    }

}
