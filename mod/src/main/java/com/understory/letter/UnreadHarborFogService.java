package com.understory.letter;

import com.understory.chapter.ChapterGateService;
import com.understory.content.ContentDefinitions.ChapterFogRulesDefinition;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.UnderstoryContentManager;
import com.understory.network.FogCellSyncPayload;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** C2-04：第2章霧cellの共有状態・同期・開封連動。 */
public final class UnreadHarborFogService {
    public static final String CHAPTER_ID = "chapter02_unread_harbor";
    public static final String MODE_LOCKED = "locked";
    public static final String MODE_ACTIVE = "active";
    public static final String MODE_CLEARED = "cleared";
    private static final Map<MinecraftServer, Map<UUID, Long>> LAST_SYNCED_CELL = new HashMap<>();

    private UnreadHarborFogService() {
    }

    public static UnreadHarborFogData data(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(UnreadHarborFogData.factory(), UnreadHarborFogData.DATA_NAME);
    }

    public static ChapterFogRulesDefinition.FogChapter rule() {
        return UnderstoryContentManager.fogRule(CHAPTER_ID);
    }

    public static ChapterFogRulesDefinition.FogMob mobRule(MinecraftServer server) {
        ChapterFogRulesDefinition.FogChapter rule = rule();
        return rule == null ? null : rule.mob();
    }

    public static String mode(MinecraftServer server) {
        UnreadHarborFogData data = data(server);
        if (data.allCleared()) {
            return MODE_CLEARED;
        }
        return ChapterGateService.isUnlocked(server, CHAPTER_ID) ? MODE_ACTIVE : MODE_LOCKED;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 20 != 0) {
            return;
        }
        MinecraftServer server = event.getServer();
        ChapterFogRulesDefinition.FogChapter rule = rule();
        if (rule == null) {
            return;
        }
        UnreadHarborFogData data = data(server);
        if (!data.initialized() && ChapterGateService.isUnlocked(server, CHAPTER_ID)) {
            initializeInitialClearCells(server, rule);
            syncAll(server, rule);
        }
        syncCellCrossings(server, rule);
        if (event.getServer().getTickCount() % 40 == 0) {
            syncAll(server, rule);
        }
    }

    public static void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        LAST_SYNCED_CELL.remove(event.getServer());
    }

    /** cell境界を跨いだ瞬間の見え切替を最大20tick遅延へ抑える。定期同期はそのfallback。 */
    private static void syncCellCrossings(MinecraftServer server, ChapterFogRulesDefinition.FogChapter rule) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        Map<UUID, Long> lastCells = LAST_SYNCED_CELL.computeIfAbsent(server, unused -> new HashMap<>());
        for (ServerPlayer player : level.players()) {
            long cellKey = UnreadHarborFogData.key(
                    UnreadHarborFogMath.cellCoord(player.blockPosition().getX(), rule.cellSize()),
                    UnreadHarborFogMath.cellCoord(player.blockPosition().getZ(), rule.cellSize()));
            Long previous = lastCells.get(player.getUUID());
            if (previous != null && previous != cellKey) {
                sendSync(player, rule);
            }
        }
    }

    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Map<UUID, Long> lastCells = LAST_SYNCED_CELL.get(player.server);
            if (lastCells != null) {
                lastCells.remove(player.getUUID());
            }
            sendSync(player);
        }
    }

    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sendSync(player);
        }
    }

    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Map<UUID, Long> lastCells = LAST_SYNCED_CELL.get(player.server);
            if (lastCells != null) {
                lastCells.remove(player.getUUID());
            }
        }
    }

    /** unlock時の初期視界。gate北側だけを恒久的な初期clearへ焼き込む。 */
    public static int initializeInitialClearCells(MinecraftServer server, ChapterFogRulesDefinition.FogChapter rule) {
        UnreadHarborFogData data = data(server);
        int marked = 0;
        for (ChapterFogRulesDefinition.FogRect region : rule.initialClearRegions()) {
            int[] range = UnreadHarborFogMath.cellRangeForRect(region, rule.cellSize());
            for (int cellX = range[0]; cellX <= range[2]; cellX++) {
                for (int cellZ = range[1]; cellZ <= range[3]; cellZ++) {
                    if (UnreadHarborFogMath.initialClearCell(rule, cellX, cellZ) && data.markCleared(cellX, cellZ)) {
                        marked++;
                    }
                }
            }
        }
        data.setInitialized(true);
        return marked;
    }

    /** 開封1回で中心cellと周囲8cellを共有clearへ進める。戻り値は新たにclearになったcell数。 */
    public static int clearAround(ServerPlayer player, BlockPos pos) {
        MinecraftServer server = player.server;
        ChapterFogRulesDefinition.FogChapter rule = rule();
        if (rule == null || !MODE_ACTIVE.equals(mode(server))) {
            return 0;
        }
        if (ChapterGateService.isContentSuppressed(server, CHAPTER_ID, new Position(pos.getX(), pos.getY(), pos.getZ()))) {
            return 0;
        }
        UnreadHarborFogData data = data(server);
        if (!data.initialized()) {
            initializeInitialClearCells(server, rule);
        }
        int centerX = UnreadHarborFogMath.cellCoord(pos.getX(), rule.cellSize());
        int centerZ = UnreadHarborFogMath.cellCoord(pos.getZ(), rule.cellSize());
        int cleared = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int cellX = centerX + dx;
                int cellZ = centerZ + dz;
                if (UnreadHarborFogMath.activeCell(rule, cellX, cellZ) && !visualCleared(data, rule, cellX, cellZ)) {
                    if (data.markCleared(cellX, cellZ)) {
                        cleared++;
                    }
                }
            }
        }
        if (cleared > 0) {
            syncAll(server, rule);
            com.understory.measurement.MeasurementGameplayService.fireMomentsForHook(player, "chapter02_fog_cell_cleared");
        }
        return cleared;
    }

    /** C2-06救助hook用の将来API。C2-04では呼ばないが正本の終端遷移だけ先に固定する。 */
    public static void clearAll(MinecraftServer server) {
        UnreadHarborFogData data = data(server);
        data.setInitialized(true);
        data.setAllCleared(true);
        ChapterFogRulesDefinition.FogChapter rule = rule();
        if (rule != null) {
            syncAll(server, rule);
        }
    }

    public static boolean visualCleared(UnreadHarborFogData data, ChapterFogRulesDefinition.FogChapter rule, int cellX, int cellZ) {
        return data.isCleared(cellX, cellZ) || UnreadHarborFogMath.initialClearCell(rule, cellX, cellZ);
    }

    public static boolean isPositionFogCleared(MinecraftServer server, BlockPos pos) {
        ChapterFogRulesDefinition.FogChapter rule = rule();
        if (rule == null) {
            return true;
        }
        int cellX = UnreadHarborFogMath.cellCoord(pos.getX(), rule.cellSize());
        int cellZ = UnreadHarborFogMath.cellCoord(pos.getZ(), rule.cellSize());
        return visualCleared(data(server), rule, cellX, cellZ);
    }

    /** zone代表cellのどれかがunclearなら、そのzoneはmob sourceとして残っている。 */
    public static boolean zoneHasUnclearedCells(MinecraftServer server, ChapterFogRulesDefinition.FogSpawnZone zone) {
        ChapterFogRulesDefinition.FogChapter rule = rule();
        if (rule == null) {
            return false;
        }
        UnreadHarborFogData data = data(server);
        int minX = UnreadHarborFogMath.cellCoord(zone.x(), rule.cellSize());
        int minZ = UnreadHarborFogMath.cellCoord(zone.z(), rule.cellSize());
        int maxX = UnreadHarborFogMath.cellCoord(zone.x() + zone.width() - 1, rule.cellSize());
        int maxZ = UnreadHarborFogMath.cellCoord(zone.z() + zone.length() - 1, rule.cellSize());
        for (int cellX = minX; cellX <= maxX; cellX++) {
            for (int cellZ = minZ; cellZ <= maxZ; cellZ++) {
                if (UnreadHarborFogMath.activeCell(rule, cellX, cellZ) && !visualCleared(data, rule, cellX, cellZ)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** N-ECO-901素材見込み用。clear済みの港ではmob由来の再生可能sourceを残さない。 */
    public static boolean renewableMaterialAvailable(MinecraftServer server, String itemId) {
        ChapterFogRulesDefinition.FogChapter rule = rule();
        if (rule == null || !rule.renewableMaterials().contains(itemId) || !MODE_ACTIVE.equals(mode(server))) {
            return false;
        }
        for (ChapterFogRulesDefinition.FogSpawnZone zone : rule.spawnZones()) {
            if (zoneHasUnclearedCells(server, zone)) {
                return true;
            }
        }
        return false;
    }

    public static void syncAll(MinecraftServer server, ChapterFogRulesDefinition.FogChapter rule) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        for (ServerPlayer player : level.players()) {
            sendSync(player, rule);
        }
    }

    public static void sendSync(ServerPlayer player) {
        ChapterFogRulesDefinition.FogChapter rule = rule();
        if (rule != null) {
            sendSync(player, rule);
        }
    }

    private static void sendSync(ServerPlayer player, ChapterFogRulesDefinition.FogChapter rule) {
        int radius = Math.max(0, rule.syncRadiusCells());
        int centerX = UnreadHarborFogMath.cellCoord(player.blockPosition().getX(), rule.cellSize());
        int centerZ = UnreadHarborFogMath.cellCoord(player.blockPosition().getZ(), rule.cellSize());
        List<FogCellSyncPayload.Entry> cells = new ArrayList<>();
        UnreadHarborFogData data = data(player.server);
        for (int cellX = centerX - radius; cellX <= centerX + radius; cellX++) {
            for (int cellZ = centerZ - radius; cellZ <= centerZ + radius; cellZ++) {
                int density = UnreadHarborFogMath.densityAtCell(rule, cellX, cellZ);
                boolean cleared = density <= 0 || visualCleared(data, rule, cellX, cellZ);
                cells.add(new FogCellSyncPayload.Entry(cellX, cellZ, density, cleared));
            }
        }
        PacketDistributor.sendToPlayer(player, new FogCellSyncPayload(
                CHAPTER_ID,
                mode(player.server),
                rule.cellSize(),
                cells));
        LAST_SYNCED_CELL.computeIfAbsent(player.server, unused -> new HashMap<>())
                .put(player.getUUID(), UnreadHarborFogData.key(centerX, centerZ));
    }

    /** VS-55からtick待ちなしで初期化経路を測る入口。 */
    public static void initializeAndSyncForVerification(MinecraftServer server) {
        ChapterFogRulesDefinition.FogChapter rule = rule();
        if (rule != null && ChapterGateService.isUnlocked(server, CHAPTER_ID)) {
            initializeInitialClearCells(server, rule);
            syncAll(server, rule);
        }
    }
}
