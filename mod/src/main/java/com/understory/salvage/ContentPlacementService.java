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
    static void queueMaterialization(ServerLevel level, String placementId, ChunkPos chunkPos) {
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
    static int materializationPriority(String placementId) {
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

    static boolean shouldHandle(ServerLevel level, PlacementDefinition placement) {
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

    static final Map<PendingKey, Set<String>> PENDING = new java.util.HashMap<>();
    static final Map<MinecraftServer, Set<String>> GATE_WAITING = new java.util.HashMap<>();

    /** 検証・後続の動的生成からも使える実体化処理。戻り値は新規実体化・既存再利用・deferred受付のいずれかが起きたか。 */
    public static boolean materialize(ServerLevel level, String placementId, PlacementDefinition placement, Position pos) {
        if (!shouldHandle(level, placement) || isGateSuppressed(level, placement, pos)) {
            return false;
        }
        return materialize(level, placementId, placement, pos, SalvageObjectPlacement.salvageSearchArea(pos), pos);
    }

    static boolean isGateSuppressed(ServerLevel level, PlacementDefinition placement, Position pos) {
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

    static void processGateWaiting(MinecraftServer server) {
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

    static boolean materialize(
            ServerLevel level,
            String placementId,
            PlacementDefinition placement,
            Position pos,
            PersistentEntityLifecycleService.SearchArea searchArea,
            Position legacyPos) {
        ContentPlacementData state = placementData(level.getServer());
        if ("environment_text".equals(placement.type())) {
            return EnvironmentTextPlacement.materializeEnvironmentText(level, placementId, placement, pos, state);
        }
        if ("structure".equals(placement.type())) {
            return StructurePlacement.materializeStructure(level, placementId, placement, pos, state);
        }
        if ("npc".equals(placement.type())) {
            return NpcPlacement.materializeNpc(level, placementId, placement, pos, legacyPos, state);
        }
        if ("loot_chest".equals(placement.type())) {
            return StructurePlacement.materializeLootChest(level, placementId, pos, state);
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
            return SealedLetterPlacement.materializeSealedLetter(level, placementId, pos, searchArea, legacyPos, state);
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

        String lifecycleKey = SalvageObjectPlacement.salvageLifecycleKey(placementId);
        if (sharedTerminal || individualTerminal) {
            // 拾得済みでもhiddenへ残った重複表示を放置すると、後からvisibleになったとき二重拾得へ戻る。
            // 読めているvisible/hidden sectionから一致実体を掃除し、未読sectionへは次回chunk load/materializeで再度掛ける。
            SalvageObjectPlacement.retireSalvageObjectCopiesInArea(level, searchArea, blockPos(pos), placementId, placement.targetUuid());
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
                    SalvageObjectPlacement.configureSalvageEntity(entity, placementId, placement);
                    BlockPos seated = SalvageObjectPlacement.seatSalvageObjectPosition(level, blockPos(pos));
                    entity.setPos(seated.getX() + 0.5D, seated.getY(), seated.getZ() + 0.5D);
                });
        if (resolution.action() == PersistentEntityLifecycleService.LifecycleAction.DEFERRED_UNLOADED) {
            PersistentEntityLifecycleService.defer(level, lifecycleKey, searchArea, blockPos(pos),
                    () -> SalvageObjectPlacement.materializeCurrentSalvageObject(level, placementId, legacyPos));
            return true;
        }
        if (resolution.presentOrDeferred()) {
            resolution.entity().ifPresent(entity -> {
                if (SalvageObjectData.PERSONAL_INSTANCE.equals(placement.layer())) {
                    // 旧world_uniqueで保存された表示実体やcomponentを、layer変更後も古い先着1人制へ戻さない。
                    SalvageObjectPlacement.configureSalvageEntity(entity, placementId, placement);
                }
            });
            state.markMaterialized(placementId, PLACEMENT_SCHEMA_VERSION);
            if (!resolution.scan().sectionsLoaded()) {
                // 初回生成や1件採用が済んでも、未読sectionには別の表示実体が残りうる。
                // 同期生成契約は保ったまま、読み切った後の重複畳み込みだけdeferredへ送る。
                PersistentEntityLifecycleService.defer(level, lifecycleKey, searchArea, blockPos(pos),
                        () -> SalvageObjectPlacement.materializeCurrentSalvageObject(level, placementId, legacyPos));
            } else {
                PersistentEntityLifecycleService.clearDeferred(level, lifecycleKey);
            }
            return true;
        }
        // addFreshEntityの一時失敗でも台帳なし終端へせず、次回scanで既存表示を採用する。
        PersistentEntityLifecycleService.defer(level, lifecycleKey, searchArea, blockPos(pos),
                () -> SalvageObjectPlacement.materializeCurrentSalvageObject(level, placementId, legacyPos));
        return true;
    }

    /** C2-04：authored探索手紙はpersonal_instanceのまま永続表示し、取得者だけclient trackingから外す。 */




    /**
     * deferred再試行では配置定義を捕捉済みオブジェクトへ固定せず、現在のデータ駆動定義へ解決し直す。
     * datapack再読込で削除・別type・別dimensionへ変わった配置は、古い定義から復活させずdeferredを閉じる。
     */

    /** 座席直しは最大2ブロック横へ動くため、実際に横切りうるchunkだけを走査対象にする。 */


    /** 拾得・世代交代の直後に、同じ配置ID/対象者の残余表示をvisible/hidden sectionから除去する。 */

    /** 位置変更またぎや座席ずれを含むときは、呼び出し側が合成したbounded areaを渡す。 */

    /** 構造物が別チャンク側へ先に実体化した拾得表示を覆っても、最終的には見える位置へ直す。 */

    /** 表示実体は地形改修や装飾で埋まったときだけ近傍へ座席直しする。正常な配置は動かさない。 */


    /** VS-22：固定構造物は一度だけ骨格配置し、以後の再起動では重複生成しない。 */


    /** 看板が構造物より先へ実体化されても、構造物の完成直後に同じ村の内装へ置き直す。 */

    /** VS-23：個別層抽選へ接続する宝箱。中身はブロックへ置かず、開封者ごとに都度生成する。 */

    /** 宝箱は設計アンカー高さより実地表を優先する。浅瀬や祠縁で空中へ浮くと、発見物でなく生成ミスに見えるため。 */


    /** VS-22：固定NPCは常に実体を探索し、欠損時だけ再構成・重複時は1体へ畳む。 */

    /** NPCのdeferred再試行も現在の配置定義へ解決し直し、削除・種別変更・次元変更を復活させない。 */


    /** VS-20：前任落書きを看板の表面→裏面へ実文順で置く。 */


    /**
     * 床刻印は看板blockへ置かず、床面へ沿う永続TextDisplayとして実体化する。
     * 既存entityの永続化を正本にしつつ、配置台帳は再materializeと旧看板移行だけへ使う。
     */

    /** 旧版が生成して台帳へ残した看板だけを除去する。近くへ同文を書いたプレイヤー設置物までは触らない。 */




    /** S2-11：看板の向きは文章や座標から推測せず、配置JSONの subject で明示する。 */



    /** VS-27：前任の書き入れだけをかすれ文字へ分ける。検証からも同じ分岐を見る。 */



    public static Optional<Position> resolvePosition(PlacementDefinition placement) {
        return com.understory.content.PlacementPositions.resolve(placement, UnderstoryContentManager.reefLayouts());
    }

    public static BlockPos blockPos(Position pos) {
        return new BlockPos(pos.x(), pos.y(), pos.z());
    }

    // ===== 公開APIのfacade——責務分割後も呼び出し側はこのクラスへ向けたままにする =====
    public static int retireSalvageObjectCopies(ServerLevel level, BlockPos center, String placementId, Optional<UUID> targetUuid) {
        return SalvageObjectPlacement.retireSalvageObjectCopies(level, center, placementId, targetUuid);
    }

    public static Component environmentTextComponent(String text, boolean faded) {
        return EnvironmentTextPlacement.environmentTextComponent(text, faded);
    }
    static int retireSalvageObjectCopiesInArea(
            ServerLevel level,
            PersistentEntityLifecycleService.SearchArea area,
            BlockPos center,
            String placementId,
            Optional<UUID> targetUuid) {
        return SalvageObjectPlacement.retireSalvageObjectCopiesInArea(level, area, center, placementId, targetUuid);
    }
}
