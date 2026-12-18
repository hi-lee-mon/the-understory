package com.understory.verify;

import com.understory.TheUnderstory;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/** 検証server停止前に、進行中のchunk generation claimが解放されるまで待つ。 */
public final class VerificationShutdownService {
    private static final int MAX_SETTLE_TICKS = 1200;
    private static Field updatingChunkMapField;
    private static Field pendingUnloadsField;
    private static PendingHalt pending;

    private VerificationShutdownService() {
    }

    public static void requestHalt(MinecraftServer server) {
        GenerationClaims claims = generationClaims(server);
        if (claims.totalClaims() == 0) {
            server.halt(false);
            return;
        }
        if (pending == null || pending.server != server) {
            pending = new PendingHalt(server);
            TheUnderstory.LOGGER.info("[UnderstoryVerify] shutdown waits for chunk generation: holders={} claims={} samples={}",
                    claims.holders(), claims.totalClaims(), claims.samples());
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        PendingHalt current = pending;
        if (current == null || current.server != event.getServer()) {
            return;
        }
        current.ticks++;
        GenerationClaims claims = generationClaims(current.server);
        if (claims.totalClaims() == 0) {
            TheUnderstory.LOGGER.info("[UnderstoryVerify] chunk generation settled for shutdown after {} ticks", current.ticks);
            pending = null;
            if (Boolean.parseBoolean(System.getProperty("understory.verificationHalt", "true"))) {
                current.server.halt(false);
            }
            return;
        }
        if (current.ticks >= MAX_SETTLE_TICKS) {
            TheUnderstory.LOGGER.error("[UnderstoryVerify] chunk generation did not settle for shutdown: holders={} claims={} samples={}",
                    claims.holders(), claims.totalClaims(), claims.samples());
            pending = null;
            current.server.halt(false);
        }
    }

    private static GenerationClaims generationClaims(MinecraftServer server) {
        int holders = 0;
        int totalClaims = 0;
        List<String> samples = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            int[] updating = countClaims(level, updatingChunks(level.getChunkSource().chunkMap), samples);
            int[] pendingUnloads = countClaims(level, pendingUnloadChunks(level.getChunkSource().chunkMap), samples);
            holders += updating[0] + pendingUnloads[0];
            totalClaims += updating[1] + pendingUnloads[1];
        }
        return new GenerationClaims(holders, totalClaims, samples);
    }

    private static int[] countClaims(ServerLevel level, Long2ObjectMap<ChunkHolder> chunks, List<String> samples) {
        int holders = 0;
        int totalClaims = 0;
        for (ChunkHolder holder : chunks.values()) {
            int claims = holder.getGenerationRefCount();
            if (claims == 0) {
                continue;
            }
            holders++;
            totalClaims += claims;
            if (samples.size() < 8) {
                samples.add(level.dimension().location() + " [" + holder.getPos().x + "," + holder.getPos().z + "]x" + claims);
            }
        }
        return new int[]{holders, totalClaims};
    }

    @SuppressWarnings("unchecked")
    private static Long2ObjectMap<ChunkHolder> updatingChunks(ChunkMap chunkMap) {
        try {
            if (updatingChunkMapField == null) {
                updatingChunkMapField = ChunkMap.class.getDeclaredField("updatingChunkMap");
                updatingChunkMapField.setAccessible(true);
            }
            return (Long2ObjectMap<ChunkHolder>) updatingChunkMapField.get(chunkMap);
        } catch (ReflectiveOperationException | ClassCastException e) {
            throw new IllegalStateException("検証shutdownのchunk generation settle判定を作れません", e);
        }
    }

    @SuppressWarnings("unchecked")
    private static Long2ObjectMap<ChunkHolder> pendingUnloadChunks(ChunkMap chunkMap) {
        try {
            if (pendingUnloadsField == null) {
                pendingUnloadsField = ChunkMap.class.getDeclaredField("pendingUnloads");
                pendingUnloadsField.setAccessible(true);
            }
            return (Long2ObjectMap<ChunkHolder>) pendingUnloadsField.get(chunkMap);
        } catch (ReflectiveOperationException | ClassCastException e) {
            throw new IllegalStateException("検証shutdownのchunk generation settle判定を作れません", e);
        }
    }

    private record GenerationClaims(int holders, int totalClaims, List<String> samples) {
    }

    private static final class PendingHalt {
        private final MinecraftServer server;
        private int ticks;

        private PendingHalt(MinecraftServer server) {
            this.server = server;
        }
    }
}
