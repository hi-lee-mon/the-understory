package com.understory.verify;

import com.understory.GameplayHaltState;
import com.understory.TheUnderstory;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ChunkTaskPriorityQueueSorter;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * 検証server停止前に、進行中のchunk生成とその後処理が残っていないことを確認する。
 * generation claimだけでは、次tickへ積まれた生成taskやstructure load通知を逃す。
 */
public final class VerificationShutdownService {
    private static final int MAX_SETTLE_TICKS = 1200;
    // structure通知などの完了callbackは、1回目の静穏観測時点ではserver queueへ乗っているだけのことがある。
    // 2回連続で静穏なら、その間にserver側へ排出された後処理まで確認できる。
    private static final int REQUIRED_QUIET_TICKS = 2;
    private static Field updatingChunkMapField;
    private static Field pendingUnloadsField;
    private static Field pendingGenerationTasksField;
    private static Field queueSorterField;
    private static Field lightEngineField;
    private static PendingHalt pending;

    private VerificationShutdownService() {
    }

    /**
     * ここでは即停止しない。同じtickの後段listenerがchunkを触りうるため、
     * LOWESTで動くonServerTickが全listenerの後で静穏を確認してからhaltする。
     */
    public static void requestHalt(MinecraftServer server) {
        if (pending == null || pending.server != server) {
            pending = new PendingHalt(server);
            GameplayHaltState.markHaltPending(server);
            ShutdownReadiness readiness = shutdownReadiness(server);
            TheUnderstory.LOGGER.info("[UnderstoryVerify] shutdown settle requested: {}", describe(readiness));
        }
    }

    /** 検証終了後のsettle中か。本番ではhalt要求を積まないため常にfalse。 */
    public static boolean isHaltPending(MinecraftServer server) {
        return GameplayHaltState.isHaltPending(server);
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        PendingHalt current = pending;
        if (current == null || current.server != event.getServer()) {
            return;
        }
        current.ticks++;
        ShutdownReadiness readiness = shutdownReadiness(current.server);
        if (readiness.settled()) {
            current.quietTicks++;
            if (current.quietTicks >= REQUIRED_QUIET_TICKS) {
                TheUnderstory.LOGGER.info("[UnderstoryVerify] chunk async work settled for shutdown after {} ticks", current.ticks);
                pending = null;
                GameplayHaltState.clearHaltPending(current.server);
                if (Boolean.parseBoolean(System.getProperty("understory.verificationHalt", "true"))) {
                    current.server.halt(false);
                }
            }
            return;
        }
        current.quietTicks = 0;
        if (current.ticks >= MAX_SETTLE_TICKS) {
            // 未settleのままhaltすると保存停止hangへ落ちることがある。
            // serverを通常tickへ残し、runnerのtimeout診断が原因を取れる状態を優先する。
            if (current.ticks % 20 == 0) {
                TheUnderstory.LOGGER.error("[UnderstoryVerify] chunk async work did not settle for shutdown: {}", describe(readiness));
            }
        } else if (current.ticks == 1 || current.ticks % 20 == 0) {
            TheUnderstory.LOGGER.info("[UnderstoryVerify] shutdown waits for chunk async work: {}", describe(readiness));
        }
    }

    private static String describe(ShutdownReadiness readiness) {
        return "holders=" + readiness.holders()
                + " claims=" + readiness.totalClaims()
                + " pendingGenerationTasks=" + readiness.pendingGenerationTasks()
                + " savePending=" + readiness.savePendingHolders()
                + " queueSorterLevels=" + readiness.queueSorterLevels()
                + " lightWorkLevels=" + readiness.lightWorkLevels()
                + " samples=" + readiness.samples();
    }

    private static ShutdownReadiness shutdownReadiness(MinecraftServer server) {
        int holders = 0;
        int totalClaims = 0;
        int savePendingHolders = 0;
        int pendingGenerationTasks = 0;
        int queueSorterLevels = 0;
        int lightWorkLevels = 0;
        List<String> samples = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            ChunkMap chunkMap = level.getChunkSource().chunkMap;
            int[] updating = countHolders(level, updatingChunks(chunkMap), samples);
            int[] pendingUnloads = countHolders(level, pendingUnloadChunks(chunkMap), samples);
            holders += updating[0] + pendingUnloads[0];
            totalClaims += updating[1] + pendingUnloads[1];
            savePendingHolders += updating[2] + pendingUnloads[2];
            pendingGenerationTasks += pendingGenerationTasks(chunkMap);
            if (queueSorter(chunkMap).hasWork()) {
                queueSorterLevels++;
            }
            if (lightEngine(chunkMap).hasLightWork()) {
                lightWorkLevels++;
            }
        }
        return new ShutdownReadiness(holders, totalClaims, pendingGenerationTasks, savePendingHolders,
                queueSorterLevels, lightWorkLevels, samples);
    }

    private static int[] countHolders(ServerLevel level, Long2ObjectMap<ChunkHolder> chunks, List<String> samples) {
        int holders = 0;
        int totalClaims = 0;
        int savePending = 0;
        for (ChunkHolder holder : chunks.values()) {
            int claims = holder.getGenerationRefCount();
            if (claims != 0) {
                holders++;
                totalClaims += claims;
            }
            boolean ready = holder.isReadyForSaving();
            if (!ready) {
                savePending++;
            }
            if ((claims != 0 || !ready) && samples.size() < 8) {
                String state = claims != 0 ? "genx" + claims : "save-pending";
                samples.add(level.dimension().location() + " [" + holder.getPos().x + "," + holder.getPos().z + "]" + state);
            }
        }
        return new int[]{holders, totalClaims, savePending};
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

    private static int pendingGenerationTasks(ChunkMap chunkMap) {
        try {
            if (pendingGenerationTasksField == null) {
                pendingGenerationTasksField = ChunkMap.class.getDeclaredField("pendingGenerationTasks");
                pendingGenerationTasksField.setAccessible(true);
            }
            return ((List<?>) pendingGenerationTasksField.get(chunkMap)).size();
        } catch (ReflectiveOperationException | ClassCastException e) {
            throw new IllegalStateException("検証shutdownのgeneration task pending判定を作れません", e);
        }
    }

    private static ChunkTaskPriorityQueueSorter queueSorter(ChunkMap chunkMap) {
        try {
            if (queueSorterField == null) {
                queueSorterField = ChunkMap.class.getDeclaredField("queueSorter");
                queueSorterField.setAccessible(true);
            }
            return (ChunkTaskPriorityQueueSorter) queueSorterField.get(chunkMap);
        } catch (ReflectiveOperationException | ClassCastException e) {
            throw new IllegalStateException("検証shutdownのchunk queue判定を作れません", e);
        }
    }

    private static ThreadedLevelLightEngine lightEngine(ChunkMap chunkMap) {
        try {
            if (lightEngineField == null) {
                lightEngineField = ChunkMap.class.getDeclaredField("lightEngine");
                lightEngineField.setAccessible(true);
            }
            return (ThreadedLevelLightEngine) lightEngineField.get(chunkMap);
        } catch (ReflectiveOperationException | ClassCastException e) {
            throw new IllegalStateException("検証shutdownのlight engine判定を作れません", e);
        }
    }

    private record ShutdownReadiness(
            int holders,
            int totalClaims,
            int pendingGenerationTasks,
            int savePendingHolders,
            int queueSorterLevels,
            int lightWorkLevels,
            List<String> samples) {
        private boolean settled() {
            return totalClaims == 0
                    && pendingGenerationTasks == 0
                    && savePendingHolders == 0
                    && queueSorterLevels == 0
                    && lightWorkLevels == 0;
        }
    }

    private static final class PendingHalt {
        private final MinecraftServer server;
        private int ticks;
        private int quietTicks;

        private PendingHalt(MinecraftServer server) {
            this.server = server;
        }
    }
}
