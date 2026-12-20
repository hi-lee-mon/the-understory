package com.understory.salvage;

import com.understory.TheUnderstory;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.PlacementIndex;
import com.understory.content.TestPlacementActivation;
import com.understory.content.UnderstoryContentManager;
import com.understory.chapter.ChapterGateService;
import com.understory.persistence.PersistentEntityLifecycleService;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.level.ChunkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * VS-16：静的配置定義をチャンク読込時に冪等へ実体化する最小サービス。
 * 配置の正本は JSON、動的状態は ContentPlacementData、実体は SalvageObjectEntity に分ける。
 */
public final class ContentPlacementService {
    public static final int PLACEMENT_SCHEMA_VERSION = 3;

    private ContentPlacementService() {
    }

    public static ContentPlacementData placementData(MinecraftServer server) {
        return server.overworld().getDataStorage()
                .computeIfAbsent(ContentPlacementData.factory(), ContentPlacementData.DATA_NAME);
    }

    /**
     * personal_instanceの取得済み判定。旧world_unique時代のtaken_byは、配置layerの切替後も
     * 取得者へ再表示しないための証拠なので、判定時にacquiredByへlazy migrationする。
     */
    public static boolean hasPersonalInstanceAcquired(MinecraftServer server, String placementId, UUID playerId) {
        ContentPlacementData state = placementData(server);
        state.migrateTakenToAcquired(placementId, PLACEMENT_SCHEMA_VERSION);
        return state.hasAcquired(placementId, playerId);
    }

    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.isClientSide) {
            return;
        }
        ChunkPos chunkPos = event.getChunk().getPos();
        String dimension = level.dimension().location().toString();
        for (PlacementIndex.IndexedPlacement indexed : UnderstoryContentManager.placementIndex().inChunk(dimension, chunkPos)) {
            PlacementDefinition placement = indexed.definition();
            if (!shouldHandle(level, placement)) {
                continue;
            }
            queueMaterialization(level, indexed.id().toString(), chunkPos);
        }
        PersistentEntityLifecycleService.wakeForChunk(level, chunkPos);
    }

    /**
     * チャンク読込イベント直後は、そのチャンクへ保存済み実体がまだ visible になっていない。
     * 1 tick 後へ実体化を遅らせ、永続化済み実体を二重生成しないようにする。
     */
    private static void queueMaterialization(ServerLevel level, String placementId, ChunkPos chunkPos) {
        PendingKey key = new PendingKey(level.getServer(), level.dimension().location().toString(), chunkPos.x, chunkPos.z);
        synchronized (PENDING) {
            PENDING.computeIfAbsent(key, unused -> new java.util.HashSet<>()).add(placementId);
        }
    }

    public static void onServerTick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) {
        processPending(event.getServer());
        if (event.getServer().getTickCount() % 20 == 0) {
            processGateWaiting(event.getServer());
        }
        PersistentEntityLifecycleService.processDeferred(event.getServer());
    }

    public static void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        synchronized (PENDING) {
            PENDING.clear();
        }
        GATE_WAITING.remove(event.getServer());
        PersistentEntityLifecycleService.clearServer(event.getServer());
        com.understory.village.VillageNpcService.clearRuntimeState(event.getServer());
    }

    public static void processPending(MinecraftServer server) {
        Map<PendingKey, Set<String>> batch;
        synchronized (PENDING) {
            if (PENDING.isEmpty()) {
                return;
            }
            batch = new java.util.HashMap<>();
            PENDING.entrySet().removeIf(entry -> {
                if (entry.getKey().server() == server) {
                    batch.put(entry.getKey(), new java.util.HashSet<>(entry.getValue()));
                    return true;
                }
                return false;
            });
        }
        if (batch.isEmpty()) {
            return;
        }
        for (Map.Entry<PendingKey, Set<String>> entry : batch.entrySet()) {
            PendingKey key = entry.getKey();
            ServerLevel level = server.getLevel(net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.DIMENSION,
                    ResourceLocation.parse(key.dimension())));
            if (level == null) {
                continue;
            }
            List<String> orderedIds = entry.getValue().stream()
                    .sorted(java.util.Comparator.comparingInt(ContentPlacementService::materializationPriority))
                    .toList();
            for (String placementId : orderedIds) {
                PlacementDefinition placement = UnderstoryContentManager.placements().get(ResourceLocation.parse(placementId));
                if (placement == null || !shouldHandle(level, placement)) {
                    continue;
                }
                Optional<Position> resolved = resolvePosition(placement);
                if (resolved.isEmpty()) {
                    continue;
                }
                Position pos = resolved.get();
                if (isGateSuppressed(level, placement, pos)) {
                    GATE_WAITING.computeIfAbsent(server, unused -> new java.util.HashSet<>()).add(placementId);
                    continue;
                }
                if (com.understory.village.EdgeResidentVisitService.isVisitorPlacement(placement)) {
                    // 訪問客だけはchunk読込の冪等化でも出現遮断（眼前pop-in回避）を通す。
                    com.understory.village.EdgeResidentVisitService.ensureVisitor(level);
                    continue;
                }
                materialize(level, placementId, placement, pos);
            }
        }
    }

    /** 構造物が後から拾得表示を埋めないよう、同一tick内では構造物を先へ置く。 */
    private static int materializationPriority(String placementId) {
        PlacementDefinition placement = UnderstoryContentManager.placements().get(ResourceLocation.parse(placementId));
        if (placement == null) {
            return 9;
        }
        return switch (placement.type()) {
            case "structure" -> 0;
            case "loot_chest", "npc" -> 1;
            case "moonlight_streak", "molder_root", "waiting_beast" -> 2;
            case "environment_text" -> 3;
            case "sealed_letter" -> 4;
            case "salvage_object" -> 4;
            default -> 9;
        };
    }

    /** deferred再試行が、verification_onlyや次元条件を含む現在の配置有効性を再評価するための入口。 */
    public static boolean isPlacementActive(ServerLevel level, PlacementDefinition placement) {
        return shouldHandle(level, placement);
    }

    private static boolean shouldHandle(ServerLevel level, PlacementDefinition placement) {
        if (!Set.of("salvage_object", "sealed_letter", "environment_text", "structure", "npc", "loot_chest",
                "moonlight_streak", "molder_root", "waiting_beast").contains(placement.type())) {
            return false;
        }
        if (!TestPlacementActivation.isActive(placement)) {
            return false;
        }
        // VS-52は地形・biome・骨格導線だけを測るbase-layer検証。構造込みの導線はVS-53が見るので、
        // ここで構造を外さないと門の梁や階段が地形surface判定を汚す。
        if ("structure".equals(placement.type()) && Boolean.parseBoolean(System.getProperty("understory.vs52verify", "false"))) {
            return false;
        }
        if (com.understory.village.EdgeResidentVisitService.isVisitorPlacement(placement)
                && !com.understory.village.EdgeResidentVisitService.isVisiting(level)) {
            return false;
        }
        return placement.dimension().equals(level.dimension().location().toString());
    }

    private record PendingKey(MinecraftServer server, String dimension, int x, int z) {
    }

    private static final Map<PendingKey, Set<String>> PENDING = new java.util.HashMap<>();
    private static final Map<MinecraftServer, Set<String>> GATE_WAITING = new java.util.HashMap<>();

    /** 検証・後続の動的生成からも使える実体化処理。戻り値は新規実体化・既存再利用・deferred受付のいずれかが起きたか。 */
    public static boolean materialize(ServerLevel level, String placementId, PlacementDefinition placement, Position pos) {
        if (!shouldHandle(level, placement) || isGateSuppressed(level, placement, pos)) {
            return false;
        }
        return materialize(level, placementId, placement, pos, salvageSearchArea(pos), pos);
    }

    private static boolean isGateSuppressed(ServerLevel level, PlacementDefinition placement, Position pos) {
        if ("structure".equals(placement.type())) {
            return false;
        }
        return ChapterGateService.isContentSuppressed(level.getServer(), placement.contentOwner(), pos);
    }

    /** locked中に読込済だった配置を、共有結末recordのunlock後に再入場なしでactivateする。 */
    /** VS-54がtick待ちなしで同じunlock経路を検証するための入口。 */
    public static void processGateWaitingForVerification(MinecraftServer server) {
        processGateWaiting(server);
    }

    private static void processGateWaiting(MinecraftServer server) {
        Set<String> waiting = GATE_WAITING.get(server);
        if (waiting == null || waiting.isEmpty()) {
            return;
        }
        for (String placementId : java.util.List.copyOf(waiting)) {
            PlacementDefinition placement = UnderstoryContentManager.placements().get(ResourceLocation.parse(placementId));
            if (placement == null) {
                waiting.remove(placementId);
                continue;
            }
            Optional<Position> resolved = resolvePosition(placement);
            if (resolved.isEmpty()) {
                waiting.remove(placementId);
                continue;
            }
            ServerLevel level = server.getLevel(net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.DIMENSION,
                    ResourceLocation.parse(placement.dimension())));
            if (level == null) {
                continue;
            }
            Position pos = resolved.get();
            if (!isGateSuppressed(level, placement, pos)) {
                // unlock時点で読めているchunkだけ即時activateする。いったんunloadされた配置は、
                // 次回chunk load時に通常経路が同じ判定を通すので、ここで強制生成しない。
                if (level.hasChunk(pos.x() >> 4, pos.z() >> 4)) {
                    queueMaterialization(level, placementId, new ChunkPos(pos.x() >> 4, pos.z() >> 4));
                }
                waiting.remove(placementId);
            }
        }
        if (waiting.isEmpty()) {
            GATE_WAITING.remove(server);
        }
    }

    private static boolean materialize(
            ServerLevel level,
            String placementId,
            PlacementDefinition placement,
            Position pos,
            PersistentEntityLifecycleService.SearchArea searchArea,
            Position legacyPos) {
        ContentPlacementData state = placementData(level.getServer());
        if ("environment_text".equals(placement.type())) {
            return materializeEnvironmentText(level, placementId, placement, pos, state);
        }
        if ("structure".equals(placement.type())) {
            return materializeStructure(level, placementId, placement, pos, state);
        }
        if ("npc".equals(placement.type())) {
            return materializeNpc(level, placementId, placement, pos, legacyPos, state);
        }
        if ("loot_chest".equals(placement.type())) {
            return materializeLootChest(level, placementId, pos, state);
        }
        if ("moonlight_streak".equals(placement.type())) {
            return com.understory.moonlight.MoonlightEnvironmentService.materializeStreak(level, placementId, pos, state);
        }
        if ("molder_root".equals(placement.type())) {
            return com.understory.moonlight.MoonlightEnvironmentService.materializeRoot(level, placementId, placement, pos, state);
        }
        if ("waiting_beast".equals(placement.type())) {
            return com.understory.moonlight.MoonlightEnvironmentService.materializeBeast(level, placementId, pos, state, legacyPos);
        }
        if ("sealed_letter".equals(placement.type())) {
            return materializeSealedLetter(level, placementId, pos, searchArea, legacyPos, state);
        }
        boolean sharedTerminal = (SalvageObjectData.WORLD_UNIQUE.equals(placement.layer()) || SalvageObjectData.SHARED_ORIGIN.equals(placement.layer()))
                && state.isTaken(placementId);
        boolean individualTerminal = false;
        if (SalvageObjectData.INDIVIDUAL.equals(placement.layer())) {
            if (placement.targetUuid().isEmpty()) {
                TheUnderstory.LOGGER.warn("[VS-16] individual 配置には target_uuid が必要です: {}", placementId);
                return false;
            }
            individualTerminal = state.hasAcquired(placementId, placement.targetUuid().orElseThrow());
        }

        String lifecycleKey = salvageLifecycleKey(placementId);
        if (sharedTerminal || individualTerminal) {
            // 拾得済みでもhiddenへ残った重複表示を放置すると、後からvisibleになったとき二重拾得へ戻る。
            // 読めているvisible/hidden sectionから一致実体を掃除し、未読sectionへは次回chunk load/materializeで再度掛ける。
            retireSalvageObjectCopiesInArea(level, searchArea, blockPos(pos), placementId, placement.targetUuid());
            return false;
        }

        PersistentEntityLifecycleService.Resolution<SalvageObjectEntity> resolution = PersistentEntityLifecycleService.reconcile(
                level,
                SalvageObjectEntity.class,
                searchArea,
                entity -> placementId.equals(entity.placementId()) && entity.targetUuid().equals(placement.targetUuid()),
                true,
                // 台帳なし初回は同tick生成を保ち、既存実体がありうる台帳済み配置だけ厳密にdeferredへする。
                state.isMaterialized(placementId),
                () -> new SalvageObjectEntity(com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), level),
                entity -> {
                    configureSalvageEntity(entity, placementId, placement);
                    BlockPos seated = seatSalvageObjectPosition(level, blockPos(pos));
                    entity.setPos(seated.getX() + 0.5D, seated.getY(), seated.getZ() + 0.5D);
                });
        if (resolution.action() == PersistentEntityLifecycleService.LifecycleAction.DEFERRED_UNLOADED) {
            PersistentEntityLifecycleService.defer(level, lifecycleKey, searchArea, blockPos(pos),
                    () -> materializeCurrentSalvageObject(level, placementId, legacyPos));
            return true;
        }
        if (resolution.presentOrDeferred()) {
            resolution.entity().ifPresent(entity -> {
                if (SalvageObjectData.PERSONAL_INSTANCE.equals(placement.layer())) {
                    // 旧world_uniqueで保存された表示実体やcomponentを、layer変更後も古い先着1人制へ戻さない。
                    configureSalvageEntity(entity, placementId, placement);
                }
            });
            state.markMaterialized(placementId, PLACEMENT_SCHEMA_VERSION);
            if (!resolution.scan().sectionsLoaded()) {
                // 初回生成や1件採用が済んでも、未読sectionには別の表示実体が残りうる。
                // 同期生成契約は保ったまま、読み切った後の重複畳み込みだけdeferredへ送る。
                PersistentEntityLifecycleService.defer(level, lifecycleKey, searchArea, blockPos(pos),
                        () -> materializeCurrentSalvageObject(level, placementId, legacyPos));
            } else {
                PersistentEntityLifecycleService.clearDeferred(level, lifecycleKey);
            }
            return true;
        }
        // addFreshEntityの一時失敗でも台帳なし終端へせず、次回scanで既存表示を採用する。
        PersistentEntityLifecycleService.defer(level, lifecycleKey, searchArea, blockPos(pos),
                () -> materializeCurrentSalvageObject(level, placementId, legacyPos));
        return true;
    }

    /** C2-04：authored探索手紙はpersonal_instanceのまま永続表示し、取得者だけclient trackingから外す。 */
    private static boolean materializeSealedLetter(
            ServerLevel level,
            String placementId,
            Position pos,
            PersistentEntityLifecycleService.SearchArea searchArea,
            Position legacyPos,
            ContentPlacementData state) {
        String lifecycleKey = sealedLetterLifecycleKey(placementId);
        PersistentEntityLifecycleService.Resolution<com.understory.letter.SealedLetterEntity> resolution = PersistentEntityLifecycleService.reconcile(
                level,
                com.understory.letter.SealedLetterEntity.class,
                searchArea,
                entity -> placementId.equals(entity.placementId()) && entity.isAuthoredPersonal(),
                true,
                state.isMaterialized(placementId),
                () -> new com.understory.letter.SealedLetterEntity(com.understory.foreign.UnderstoryEntities.SEALED_LETTER.get(), level),
                entity -> {
                    entity.configureAuthored(placementId);
                    BlockPos seated = seatSalvageObjectPosition(level, blockPos(pos));
                    entity.setPos(seated.getX() + 0.5D, seated.getY(), seated.getZ() + 0.5D);
                });
        if (resolution.action() == PersistentEntityLifecycleService.LifecycleAction.DEFERRED_UNLOADED) {
            PersistentEntityLifecycleService.defer(level, lifecycleKey, searchArea, blockPos(pos),
                    () -> materializeCurrentSealedLetter(level, placementId, legacyPos));
            return true;
        }
        if (resolution.presentOrDeferred()) {
            state.markMaterialized(placementId, PLACEMENT_SCHEMA_VERSION);
            if (!resolution.scan().sectionsLoaded()) {
                PersistentEntityLifecycleService.defer(level, lifecycleKey, searchArea, blockPos(pos),
                        () -> materializeCurrentSealedLetter(level, placementId, legacyPos));
            } else {
                PersistentEntityLifecycleService.clearDeferred(level, lifecycleKey);
            }
            return true;
        }
        PersistentEntityLifecycleService.defer(level, lifecycleKey, searchArea, blockPos(pos),
                () -> materializeCurrentSealedLetter(level, placementId, legacyPos));
        return true;
    }

    private static void materializeCurrentSealedLetter(ServerLevel level, String placementId, Position legacyPos) {
        ResourceLocation placementKey = ResourceLocation.tryParse(placementId);
        PlacementDefinition current = placementKey == null ? null : UnderstoryContentManager.placements().get(placementKey);
        boolean usable = current != null
                && "sealed_letter".equals(current.type())
                && shouldHandle(level, current);
        Optional<Position> currentPos = usable ? resolvePosition(current) : Optional.empty();
        if (!usable || currentPos.isEmpty()) {
            PersistentEntityLifecycleService.clearDeferred(level, sealedLetterLifecycleKey(placementId));
            return;
        }
        PersistentEntityLifecycleService.SearchArea auditArea = salvageSearchArea(currentPos.get());
        if (!currentPos.get().equals(legacyPos)) {
            auditArea = PersistentEntityLifecycleService.SearchArea.union(auditArea, salvageSearchArea(legacyPos));
        }
        materialize(level, placementId, current, currentPos.get(), auditArea, legacyPos);
    }

    private static String sealedLetterLifecycleKey(String placementId) {
        return "sealed_letter:" + placementId;
    }

    private static void configureSalvageEntity(SalvageObjectEntity entity, String placementId, PlacementDefinition placement) {
        var lorePage = placement.lorePageId()
                .map(ResourceLocation::parse)
                .map(UnderstoryContentManager::lorePage)
                .orElse(null);
        var stack = SalvageObjectFactory.createStack(placementId, placement, lorePage);
        entity.configure(placementId, placement.layer(), placement.lorePageId(), placement.targetUuid(), stack);
    }

    /**
     * deferred再試行では配置定義を捕捉済みオブジェクトへ固定せず、現在のデータ駆動定義へ解決し直す。
     * datapack再読込で削除・別type・別dimensionへ変わった配置は、古い定義から復活させずdeferredを閉じる。
     */
    private static void materializeCurrentSalvageObject(ServerLevel level, String placementId, Position legacyPos) {
        ResourceLocation placementKey = ResourceLocation.tryParse(placementId);
        PlacementDefinition current = placementKey == null ? null : UnderstoryContentManager.placements().get(placementKey);
        boolean usable = current != null
                && "salvage_object".equals(current.type())
                && shouldHandle(level, current);
        Optional<Position> currentPos = usable ? resolvePosition(current) : Optional.empty();
        if (!usable || currentPos.isEmpty()) {
            PersistentEntityLifecycleService.clearDeferred(level, salvageLifecycleKey(placementId));
            return;
        }
        PersistentEntityLifecycleService.SearchArea auditArea = salvageSearchArea(currentPos.get());
        if (!currentPos.get().equals(legacyPos)) {
            // datapack再読込で正典位置が動いても、旧位置へ保存済みの実体を見落として二重生成しない。
            // 位置移行の扱いは別課題にし、ここでは同一配置IDの実体を採用して一意性を守る。
            auditArea = PersistentEntityLifecycleService.SearchArea.union(auditArea, salvageSearchArea(legacyPos));
        }
        materialize(level, placementId, current, currentPos.get(), auditArea, legacyPos);
    }

    /** 座席直しは最大2ブロック横へ動くため、実際に横切りうるchunkだけを走査対象にする。 */
    private static PersistentEntityLifecycleService.SearchArea salvageSearchArea(Position pos) {
        return PersistentEntityLifecycleService.SearchArea.aroundBlock(blockPos(pos), 2);
    }

    private static String salvageLifecycleKey(String placementId) {
        return "salvage:" + placementId;
    }

    /** 拾得・世代交代の直後に、同じ配置ID/対象者の残余表示をvisible/hidden sectionから除去する。 */
    public static int retireSalvageObjectCopies(ServerLevel level, BlockPos center, String placementId, Optional<UUID> targetUuid) {
        return retireSalvageObjectCopiesInArea(
                level,
                PersistentEntityLifecycleService.SearchArea.aroundBlock(center, 2),
                center,
                placementId,
                targetUuid);
    }

    /** 位置変更またぎや座席ずれを含むときは、呼び出し側が合成したbounded areaを渡す。 */
    static int retireSalvageObjectCopiesInArea(
            ServerLevel level,
            PersistentEntityLifecycleService.SearchArea area,
            BlockPos center,
            String placementId,
            Optional<UUID> targetUuid) {
        PersistentEntityLifecycleService.RetireResult<SalvageObjectEntity> retired = PersistentEntityLifecycleService.retire(
                level,
                SalvageObjectEntity.class,
                area,
                entity -> placementId.equals(entity.placementId()) && entity.targetUuid().equals(targetUuid));
        PersistentEntityLifecycleService.ScanResult<SalvageObjectEntity> scan = retired.scan();
        int discarded = retired.discardedCount();
        String lifecycleKey = salvageLifecycleKey(placementId);
        if (scan.sectionsLoaded()) {
            PersistentEntityLifecycleService.clearDeferred(level, lifecycleKey);
        } else {
            // 未読sectionに残余がいるかはこの時点では分からない。終端状態でも確定するまで再開する。
            PersistentEntityLifecycleService.defer(level, lifecycleKey, area, center,
                    () -> retireSalvageObjectCopiesInArea(level, area, center, placementId, targetUuid));
        }
        return discarded;
    }

    /** 構造物が別チャンク側へ先に実体化した拾得表示を覆っても、最終的には見える位置へ直す。 */
    private static void reseatBuriedSalvageObjects(ServerLevel level, BlockPos center, int radius) {
        AABB box = new AABB(center).inflate(radius, 6.0D, radius);
        for (SalvageObjectEntity object : level.getEntitiesOfClass(SalvageObjectEntity.class, box,
                entity -> !entity.isRemoved())) {
            BlockPos current = object.blockPosition();
            if (isVisiblyExposedPosition(level, current)) {
                continue;
            }
            BlockPos seated = seatSalvageObjectPosition(level, current);
            if (!seated.equals(current)) {
                object.setPos(seated.getX() + 0.5D, seated.getY(), seated.getZ() + 0.5D);
            }
        }
    }

    /** 表示実体は地形改修や装飾で埋まったときだけ近傍へ座席直しする。正常な配置は動かさない。 */
    private static BlockPos seatSalvageObjectPosition(ServerLevel level, BlockPos intended) {
        if (isVisiblyExposedPosition(level, intended)) {
            return intended;
        }
        List<BlockPos> candidates = new ArrayList<>();
        for (int dy = 1; dy <= 4; dy++) {
            candidates.add(intended.above(dy));
            candidates.add(intended.below(dy));
        }
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                candidates.add(intended.offset(dx, 1, dz));
                candidates.add(intended.offset(dx, 0, dz));
                candidates.add(intended.offset(dx, -1, dz));
            }
        }
        return candidates.stream()
                .filter(pos -> isVisiblyExposedPosition(level, pos))
                .min(java.util.Comparator.comparingDouble(pos -> pos.distSqr(intended)))
                .orElse(intended);
    }

    private static boolean isVisiblyExposedPosition(ServerLevel level, BlockPos pos) {
        if (!level.isEmptyBlock(pos)) {
            return false;
        }
        return level.isEmptyBlock(pos.above())
                || level.isEmptyBlock(pos.north())
                || level.isEmptyBlock(pos.south())
                || level.isEmptyBlock(pos.east())
                || level.isEmptyBlock(pos.west());
    }

    /** VS-22：固定構造物は一度だけ骨格配置し、以後の再起動では重複生成しない。 */
    private static boolean materializeStructure(
            ServerLevel level,
            String placementId,
            PlacementDefinition placement,
            Position pos,
            ContentPlacementData state) {
        if (placement.subject().isEmpty()) {
            return false;
        }
        String kind = placement.subject().orElseThrow();
        if (state.isMaterialized(placementId)) {
            if (!kind.startsWith("moon_")
                    && state.materializedSchemaVersion(placementId) < PLACEMENT_SCHEMA_VERSION
                    && com.understory.village.TemplateStructureBuilder.supports(kind)) {
                com.understory.village.TemplateStructureBuilder.upgradeExisting(level, blockPos(pos), kind);
                state.markMaterializedAt(placementId, PLACEMENT_SCHEMA_VERSION, blockPos(pos).asLong());
            }
            return true;
        }
        long startNanos = System.nanoTime();
        BlockPos built;
        if (kind.startsWith("moon_")) {
            built = com.understory.village.MoonForestStructureBuilder.build(level, blockPos(pos), kind);
        } else if (com.understory.village.HarborStructureBuilder.supports(kind)) {
            built = com.understory.village.HarborStructureBuilder.build(level, blockPos(pos), kind);
        } else if (com.understory.village.TemplateStructureBuilder.supports(kind)) {
            built = com.understory.village.TemplateStructureBuilder.build(level, blockPos(pos), kind);
        } else {
            built = com.understory.village.VillageStructureBuilder.build(level, blockPos(pos), kind);
        }
        repairEnvironmentTextsNear(level, built, 10);
        reseatBuriedSalvageObjects(level, built, 10);
        com.understory.measurement.MeasurementGameplayService.recordGenerationWall(
                level.getServer(), "structure_materialize_wall", "structure_materialize", System.nanoTime() - startNanos);
        state.markMaterializedAt(placementId, PLACEMENT_SCHEMA_VERSION, built.asLong());
        return true;
    }


    /** 看板が構造物より先へ実体化されても、構造物の完成直後に同じ村の内装へ置き直す。 */
    private static void repairEnvironmentTextsNear(ServerLevel level, BlockPos center, int horizontalRadius) {
        ContentPlacementData state = placementData(level.getServer());
        String dimension = level.dimension().location().toString();
        for (PlacementIndex.IndexedPlacement indexed : UnderstoryContentManager.placementIndex()
                .nearHorizontally(dimension, center.getX(), center.getZ(), horizontalRadius)) {
            PlacementDefinition candidate = indexed.definition();
            Position pos = indexed.position();
            if (!"environment_text".equals(candidate.type()) || !shouldHandle(level, candidate)
                    || isGateSuppressed(level, candidate, pos)) {
                continue;
            }
            if (Math.abs(pos.x() - center.getX()) <= horizontalRadius
                    && Math.abs(pos.z() - center.getZ()) <= horizontalRadius
                    && Math.abs(pos.y() - center.getY()) <= horizontalRadius + 4) {
                materializeEnvironmentText(level, indexed.id().toString(), candidate, pos, state);
            }
        }
    }

    /** VS-23：個別層抽選へ接続する宝箱。中身はブロックへ置かず、開封者ごとに都度生成する。 */
    private static boolean materializeLootChest(ServerLevel level, String placementId, Position pos, ContentPlacementData state) {
        if (state.isMaterialized(placementId)) {
            Optional<Long> savedPosition = state.materializedPosition(placementId);
            if (savedPosition.isPresent() && level.getBlockState(BlockPos.of(savedPosition.get())).is(net.minecraft.world.level.block.Blocks.CHEST)) {
                return true;
            }
            // 構造物の後発実体化や手動破壊で chest block だけ欠けたときは、台帳済みでもcanonical配置へ修復する。
            // 中身はブロックへ置かず開封者ごとの個別層なので、修復で他人の取得済み戦利品が復活することはない。
        }
        BlockPos intended = state.materializedPosition(placementId)
                .map(BlockPos::of)
                .orElseGet(() -> new BlockPos(pos.x(), pos.y() + 1, pos.z()));
        BlockPos chestPos = seatLootChestPosition(level, intended);
        level.setBlock(chestPos, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState(), 3);
        state.markMaterializedAt(placementId, PLACEMENT_SCHEMA_VERSION, chestPos.asLong());
        return true;
    }

    /** 宝箱は設計アンカー高さより実地表を優先する。浅瀬や祠縁で空中へ浮くと、発見物でなく生成ミスに見えるため。 */
    private static BlockPos seatLootChestPosition(ServerLevel level, BlockPos intended) {
        if (canSeatLootChest(level, intended)) {
            return intended;
        }
        for (int distance = 1; distance <= 6; distance++) {
            BlockPos down = intended.below(distance);
            if (canSeatLootChest(level, down)) {
                return down;
            }
            BlockPos up = intended.above(distance);
            if (canSeatLootChest(level, up)) {
                return up;
            }
        }
        return intended;
    }

    private static boolean canSeatLootChest(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);
        if (!state.isAir() && !state.canBeReplaced() && !state.is(Blocks.WATER)) {
            return false;
        }
        var below = level.getBlockState(pos.below());
        return !below.isAir() && !below.canBeReplaced() && !below.is(Blocks.WATER) && !below.is(Blocks.LAVA);
    }

    /** VS-22：固定NPCは常に実体を探索し、欠損時だけ再構成・重複時は1体へ畳む。 */
    private static boolean materializeNpc(
            ServerLevel level,
            String placementId,
            PlacementDefinition placement,
            Position pos,
            Position legacyPos,
            ContentPlacementData state) {
        if (placement.subject().isEmpty()) {
            return false;
        }
        String role = placement.subject().orElseThrow();
        String lifecycleKey = com.understory.village.VillageNpcService.lifecycleKey(placementId, role);
        if ("moon_viewing_elder".equals(role)
                && com.understory.chapter.ChapterProgressData.get(level.getServer())
                        .chapter(com.understory.chapter.ChapterProgressData.CHAPTER01_CANONICAL).effectFlag("rescuer_move", "completed")) {
            // 救出後の翁は村側の共有状態が正本。林の配置アンカーへ二度目の身体を戻さず、
            // 救出前に残ったdeferred実体化も終端として閉じる。
            PersistentEntityLifecycleService.clearDeferred(level, lifecycleKey);
            return false;
        }
        BlockPos currentPos = blockPos(pos);
        PersistentEntityLifecycleService.SearchArea area = com.understory.village.VillageNpcService.searchAreaAcrossPositions(
                role, currentPos, blockPos(legacyPos));
        Optional<Long> materializedPos = state.materializedPosition(placementId);
        if (materializedPos.isPresent()) {
            BlockPos ledgerPos = BlockPos.of(materializedPos.orElseThrow());
            if (!ledgerPos.equals(currentPos) && !ledgerPos.equals(blockPos(legacyPos))) {
                area = PersistentEntityLifecycleService.SearchArea.union(area,
                        com.understory.village.VillageNpcService.searchAreaFor(role, ledgerPos));
            }
        }
        PersistentEntityLifecycleService.Resolution<net.minecraft.world.entity.npc.Villager> resolution =
                com.understory.village.VillageNpcService.materialize(
                        level,
                        placementId,
                        role,
                        displayNameForRole(role),
                        currentPos,
                        true,
                        area);
        if (resolution.action() == PersistentEntityLifecycleService.LifecycleAction.DEFERRED_UNLOADED) {
            PersistentEntityLifecycleService.defer(level, lifecycleKey, area, currentPos,
                    () -> materializeCurrentNpc(level, placementId, legacyPos, lifecycleKey));
            return true;
        }
        if (resolution.entity().isEmpty()) {
            // 生成要求がjoin競合などで失敗した場合も、台帳を立てずに終端へしない。
            // 次の再試行では既存身体を採用できることがあるため、同じbounded areaでbackoffへ乗せる。
            PersistentEntityLifecycleService.defer(level, lifecycleKey, area, currentPos,
                    () -> materializeCurrentNpc(level, placementId, legacyPos, lifecycleKey));
            return true;
        }
        // mobile NPCは配置アンカーではなく最後に確認した身体位置を台帳へ残す。
        // 配置変更や巡回外legacy bodyをまたいでも、次回scanが同じ身体を採用できるようにする。
        BlockPos ledgerPos = resolution.entity().map(net.minecraft.world.entity.npc.Villager::blockPosition).orElse(currentPos);
        state.markMaterializedAt(placementId, PLACEMENT_SCHEMA_VERSION, ledgerPos.asLong());
        if (!resolution.scan().sectionsLoaded()) {
            // 1体採用できても、未読sectionへ別の身体が残っている可能性は残る。
            // 獣と同じく、読み切れた後のreconcileで後出しの重複まで畳む。
            PersistentEntityLifecycleService.defer(level, lifecycleKey, area, currentPos,
                    () -> materializeCurrentNpc(level, placementId, legacyPos, lifecycleKey));
        } else {
            PersistentEntityLifecycleService.clearDeferred(level, lifecycleKey);
        }
        return true;
    }

    /** NPCのdeferred再試行も現在の配置定義へ解決し直し、削除・種別変更・次元変更を復活させない。 */
    private static void materializeCurrentNpc(ServerLevel level, String placementId, Position legacyPos, String fallbackLifecycleKey) {
        ResourceLocation placementKey = ResourceLocation.tryParse(placementId);
        PlacementDefinition current = placementKey == null ? null : UnderstoryContentManager.placements().get(placementKey);
        boolean usable = current != null
                && "npc".equals(current.type())
                && shouldHandle(level, current);
        Optional<Position> currentPos = usable ? resolvePosition(current) : Optional.empty();
        String currentLifecycleKey = usable && currentPos.isPresent() && current.subject().isPresent()
                ? com.understory.village.VillageNpcService.lifecycleKey(placementId, current.subject().orElseThrow())
                : "";
        // retryは古いkeyの仕事として呼ばれる。同じkeyで続くときはbackoff状態を残し、
        // 役割や配置が変わったときだけ古い仕事を閉じて新しいkeyでdeferし直す。
        if (!fallbackLifecycleKey.equals(currentLifecycleKey)) {
            PersistentEntityLifecycleService.clearDeferred(level, fallbackLifecycleKey);
        }
        if (!usable || currentPos.isEmpty()) {
            return;
        }
        if (com.understory.village.EdgeResidentVisitService.isVisitorPlacement(current)) {
            if (com.understory.village.EdgeResidentVisitService.hasKnownCurrentVisitor(level)) {
                // 既存身体があるretryは新規出現ではないので、そのままhidden重複監査まで進める。
                materialize(level, placementId, current, currentPos.get(), salvageSearchArea(currentPos.get()), legacyPos);
            } else {
                // 新規出現になりうるretryだけは、眼前pop-in遮断つきの入口へ戻す。
                com.understory.village.EdgeResidentVisitService.ensureVisitor(level);
            }
            return;
        }
        materialize(level, placementId, current, currentPos.get(), salvageSearchArea(currentPos.get()), legacyPos);
    }

    private static java.util.Optional<String> displayNameForRole(String role) {
        return switch (role) {
            case "village_elder" -> java.util.Optional.of("拾い人の翁");
            case "scrap_child" -> java.util.Optional.of("拾い子");
            case "moon_viewing_elder" -> java.util.Optional.of("月見翁");
            case com.understory.village.EdgeResidentVisitService.ROLE -> java.util.Optional.of("縁の民");
            case "nameless_resident" -> java.util.Optional.of("名を持たない住人");
            case "reef_resident_flee" -> java.util.Optional.of("逃げる住人");
            case "reef_resident_watch" -> java.util.Optional.of("眺める住人");
            case "reef_resident_pick" -> java.util.Optional.of("拾う住人");
            default -> java.util.Optional.empty();
        };
    }

    /** VS-20：前任落書きを看板の表面→裏面へ実文順で置く。 */
    private static boolean materializeEnvironmentText(
            ServerLevel level,
            String placementId,
            PlacementDefinition placement,
            Position pos,
            ContentPlacementData state) {
        if (placement.text().isEmpty() || placement.text().orElseThrow().isEmpty()) {
            return false;
        }
        if (isFloorInscription(placement)) {
            return materializeFloorInscription(level, placementId, placement, pos, state);
        }
        int rotation = signRotation(placement);
        BlockPos canonical = environmentTextPosition(level, pos, placement);
        if (state.isMaterialized(placementId)) {
            Optional<Long> materialized = state.materializedPosition(placementId);
            if (materialized.isPresent()) {
                BlockPos existing = BlockPos.of(materialized.orElseThrow());
                BlockState existingState = level.getBlockState(existing);
                BlockState canonicalState = level.getBlockState(canonical);
                boolean existingSign = existingState.is(Blocks.OAK_SIGN);
                boolean canonicalPlaceable = canPlaceEnvironmentSign(level, canonical, canonicalState, placement.text().orElseThrow());
                boolean sameColumn = existing.getX() == canonical.getX() && existing.getZ() == canonical.getZ();
                boolean supportedExistingSign = existingSign && level.getBlockState(existing.below()).isSolid();
                if (existingSign && (existing.equals(canonical) || (sameColumn && supportedExistingSign))) {
                    // 同じ柱で支持のある生成看板は、上側へ後から草や低い床が残っていても動かさない。
                    // 村の環境文字は「同じ柱内で支持のある地面へ下ろす」契約であり、毎回の再評価で上下へ揺れないことが正典側の安定性である。
                    if (existingState.getValue(StandingSignBlock.ROTATION) != rotation) {
                        level.setBlock(existing, existingState.setValue(StandingSignBlock.ROTATION, rotation), 3);
                    }
                    return true;
                }
                if (canonicalPlaceable) {
                    // 配置JSON側の位置が正典。欠損・支持喪失・旧位置へ残った生成看板は、
                    // 置ける正典位置へ冪等に修復/移行する。canonicalが塞がれているときは
                    // プレイヤー構築物を壊さず、台帳だけを先へ進めもしない。
                    if (!canonicalState.is(Blocks.OAK_SIGN)) {
                        level.setBlock(canonical, Blocks.OAK_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION, rotation), 3);
                    } else if (canonicalState.getValue(StandingSignBlock.ROTATION) != rotation) {
                        level.setBlock(canonical, canonicalState.setValue(StandingSignBlock.ROTATION, rotation), 3);
                    }
                    writeSignText(level, canonical, placement.text().orElseThrow(), "faded".equals(placement.textStyle()));
                    if (existingSign && !existing.equals(canonical)) {
                        level.setBlock(existing, Blocks.AIR.defaultBlockState(), 3);
                    }
                    state.markMaterializedAt(placementId, PLACEMENT_SCHEMA_VERSION, canonical.asLong());
                    return true;
                }
                // 既存の生成看板がまだ読めるなら、canonicalが一時的に塞がれていても除去しない。
                // 看板自体が欠損しているときだけ修復失敗として呼び出し側へ残す。
                return existingSign;
            }
        }
        BlockState canonicalState = level.getBlockState(canonical);
        if (!canPlaceEnvironmentSign(level, canonical, canonicalState, placement.text().orElseThrow())) {
            // 解決済みの正典位置へ置けない初回実体化は、別の柱へ逃がさず失敗にする。
            // 台帳を進めないので、障害物が取り除かれた後のchunk load/materializeで同じ位置へ再試行できる。
            return false;
        }
        if (!canonicalState.is(Blocks.OAK_SIGN)) {
            level.setBlock(canonical, Blocks.OAK_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION, rotation), 3);
        } else if (canonicalState.getValue(StandingSignBlock.ROTATION) != rotation) {
            level.setBlock(canonical, canonicalState.setValue(StandingSignBlock.ROTATION, rotation), 3);
        }
        writeSignText(level, canonical, placement.text().orElseThrow(), "faded".equals(placement.textStyle()));
        state.markMaterializedAt(placementId, PLACEMENT_SCHEMA_VERSION, canonical.asLong());
        return true;
    }

    private static boolean isFloorInscription(PlacementDefinition placement) {
        return "floor_inscription".equals(placement.subject().orElse(""));
    }

    /**
     * 床刻印は看板blockへ置かず、床面へ沿う永続TextDisplayとして実体化する。
     * 既存entityの永続化を正本にしつつ、配置台帳は再materializeと旧看板移行だけへ使う。
     */
    private static boolean materializeFloorInscription(
            ServerLevel level,
            String placementId,
            PlacementDefinition placement,
            Position pos,
            ContentPlacementData state) {
        BlockPos floorPos = new BlockPos(pos.x(), pos.y(), pos.z());
        String text = placement.text().orElseThrow();
        String lifecycleKey = "floor_inscription:" + placementId;
        PersistentEntityLifecycleService.SearchArea area = PersistentEntityLifecycleService.SearchArea.aroundBlock(floorPos, 2);
        PersistentEntityLifecycleService.Resolution<FloorInscriptionEntity> resolution = PersistentEntityLifecycleService.reconcile(
                level,
                FloorInscriptionEntity.class,
                area,
                entity -> placementId.equals(entity.placementId()),
                true,
                state.isMaterialized(placementId),
                () -> new FloorInscriptionEntity(com.understory.foreign.UnderstoryEntities.FLOOR_INSCRIPTION.get(), level),
                entity -> entity.configure(level, placementId, text, "faded".equals(placement.textStyle()), floorPos));
        if (resolution.action() == PersistentEntityLifecycleService.LifecycleAction.DEFERRED_UNLOADED) {
            PersistentEntityLifecycleService.defer(level, lifecycleKey, area, floorPos,
                    () -> materialize(level, placementId, placement, pos));
            return true;
        }
        if (!resolution.presentOrDeferred()) {
            return false;
        }
        resolution.entity().ifPresent(entity -> entity.configure(level, placementId, text, "faded".equals(placement.textStyle()), floorPos));
        removeLegacyEnvironmentSign(level, placementId, text, state);
        state.markMaterializedAt(placementId, PLACEMENT_SCHEMA_VERSION, floorPos.asLong());
        if (!resolution.scan().sectionsLoaded()) {
            PersistentEntityLifecycleService.defer(level, lifecycleKey, area, floorPos,
                    () -> materialize(level, placementId, placement, pos));
        } else {
            PersistentEntityLifecycleService.clearDeferred(level, lifecycleKey);
        }
        return true;
    }

    /** 旧版が生成して台帳へ残した看板だけを除去する。近くへ同文を書いたプレイヤー設置物までは触らない。 */
    private static void removeLegacyEnvironmentSign(ServerLevel level, String placementId, String fullText, ContentPlacementData state) {
        state.materializedPosition(placementId)
                .map(BlockPos::of)
                .filter(pos -> level.getBlockState(pos).is(Blocks.OAK_SIGN)
                        && isEnvironmentSignWithText(level, pos, fullText))
                .ifPresent(pos -> level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3));
    }

    private static boolean canPlaceEnvironmentSign(ServerLevel level, BlockPos pos, BlockState state, String fullText) {
        if (state.isAir() || state.canBeReplaced()) {
            return true;
        }
        // 生成看板だけは自分の占有として再利用する。文章の合わない看板はプレイヤー設置物とみなし、
        // 上書きも除去もしない障害物として扱う。
        return state.is(Blocks.OAK_SIGN) && isEnvironmentSignWithText(level, pos, fullText);
    }

    private static boolean isEnvironmentSignWithText(ServerLevel level, BlockPos pos, String fullText) {
        if (!(level.getBlockEntity(pos) instanceof SignBlockEntity sign)) {
            return false;
        }
        List<String> lines = wrapSignText(fullText, 10);
        for (int i = 0; i < 4; i++) {
            String frontLine = i < lines.size() ? lines.get(i) : "";
            String backLine = i + 4 < lines.size() ? lines.get(i + 4) : "";
            if (!sign.getFrontText().getMessage(i, false).getString().equals(frontLine)
                    || !sign.getBackText().getMessage(i, false).getString().equals(backLine)) {
                return false;
            }
        }
        return true;
    }


    /** S2-11：看板の向きは文章や座標から推測せず、配置JSONの subject で明示する。 */
    private static int signRotation(PlacementDefinition placement) {
        return switch (placement.subject().orElse("sign_south")) {
            case "sign_southwest" -> 2;
            case "sign_west" -> 4;
            case "sign_northwest" -> 6;
            case "sign_north" -> 8;
            case "sign_northeast" -> 10;
            case "sign_east" -> 12;
            case "sign_southeast" -> 14;
            default -> 0;
        };
    }

    private static BlockPos environmentTextPosition(ServerLevel level, Position pos, PlacementDefinition placement) {
        BlockPos base = new BlockPos(pos.x(), pos.y() + 1, pos.z());
        boolean villageNotice = placement.anchor()
                .map(anchor -> anchor.name().startsWith("village_"))
                .orElse(false);
        if (villageNotice) {
            // 村の案内看板は屋外の地面へ立てる。床高をそのまま使うと入口外の斜面で浮き、
            // 立て看板は下がsolidでないため次の隣接更新で壊れる。同じ柱だけを限定して探す。
            for (int y = base.getY() + 2; y >= base.getY() - 6; y--) {
                BlockPos candidate = new BlockPos(base.getX(), y, base.getZ());
                BlockState current = level.getBlockState(candidate);
                if ((current.isAir() || current.canBeReplaced()
                        || (current.is(Blocks.OAK_SIGN) && isEnvironmentSignWithText(level, candidate, placement.text().orElse(""))))
                        && level.getBlockState(candidate.below()).isSolid()) {
                    return candidate;
                }
            }
        }
        // 通常の環境文字は配置アンカー高さを正本にする。Heightmap は使わないが、生成順で
        // 骨格の床や梁が正典位置を塞ぐことがある。初回実体化や欠損後の再解決では同じ柱の上側8m以内へ逃がし、
        // 既に置いた看板は障害物扱いしない。これで台帳喪失後の乗り上がりと、自分回避による
        // 無限の登り逃げを分ける。
        BlockPos candidate = base;
        if (level.getBlockState(candidate).is(Blocks.OAK_SIGN)
                && isEnvironmentSignWithText(level, candidate, placement.text().orElse(""))) {
            return candidate;
        }
        for (int i = 0; i < 8 && !level.isEmptyBlock(candidate) && !level.getBlockState(candidate).canBeReplaced(); i++) {
            if (level.getBlockState(candidate).is(Blocks.OAK_SIGN)
                    && !isEnvironmentSignWithText(level, candidate, placement.text().orElse(""))) {
                // 文章の違う看板はプレイヤー設置物として硬い障害物にする。骨格の床や梁だけを
                // 上へ避け、人の書き物を踏み越えて正典位置から逃げない。
                break;
            }
            candidate = candidate.above();
        }
        return candidate;
    }


    /** VS-27：前任の書き入れだけをかすれ文字へ分ける。検証からも同じ分岐を見る。 */
    public static Component environmentTextComponent(String text, boolean faded) {
        return faded ? com.understory.font.UnderstoryFonts.faded(text) : Component.literal(text);
    }

    private static void writeSignText(ServerLevel level, BlockPos pos, String fullText, boolean faded) {
        if (!(level.getBlockEntity(pos) instanceof SignBlockEntity sign)) {
            return;
        }
        List<String> lines = wrapSignText(fullText, 10);
        SignText front = sign.getFrontText();
        SignText back = sign.getBackText();
        for (int i = 0; i < 4; i++) {
            String frontLine = i < lines.size() ? lines.get(i) : "";
            String backLine = i + 4 < lines.size() ? lines.get(i + 4) : "";
            front = front.setMessage(i, environmentTextComponent(frontLine, faded));
            back = back.setMessage(i, environmentTextComponent(backLine, faded));
        }
        sign.setText(front, true);
        sign.setText(back, false);
        sign.setChanged();
    }

    private static List<String> wrapSignText(String text, int width) {
        List<String> lines = new ArrayList<>();
        for (int start = 0; start < text.length(); start += width) {
            lines.add(text.substring(start, Math.min(text.length(), start + width)));
            if (lines.size() == 8) {
                break;
            }
        }
        return lines;
    }

    public static Optional<Position> resolvePosition(PlacementDefinition placement) {
        return com.understory.content.PlacementPositions.resolve(placement, UnderstoryContentManager.reefLayouts());
    }

    public static BlockPos blockPos(Position pos) {
        return new BlockPos(pos.x(), pos.y(), pos.z());
    }
}
