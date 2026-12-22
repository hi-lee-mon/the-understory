package com.understory.discard;

import com.understory.TheUnderstory;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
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
import com.understory.worldgen.UnderstoryLevelStems;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/** VS-18：由来物スナップショットの未配達キューと章内への最小配達。 */
public final class OriginDeliveryService {
    public static final int MAX_SNAPSHOT_BYTES = 64 * 1024;
    public static final String DESTINATION_ORCHARD = "orchard";
    public static final String DESTINATION_PATH_CORNER = "path_corner";
    public static final String DESTINATION_STAGNATION = "stagnation";
    public static final String OUTCOME_QUEUED = "queued";
    public static final String OUTCOME_AGGREGATE_FALLBACK = "aggregate_fallback";

    static final ResourceLocation MOON_FOREST = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "moon_forest");
    static final ResourceLocation DRIFT_BEACH = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "drift_beach");
    static final Set<String> PENDING = new HashSet<>();
    static final List<SalvageObjectEntity> MATERIALIZED_FOR_TEST = new ArrayList<>();
    static final List<DeliveryProtectionProbe> PROTECTION_PROBES = new CopyOnWriteArrayList<>();
    private static boolean placementRowsReconciled;

    public record EnqueueResult(boolean queued, String deliveryId, String outcome, int serializedBytes, int individualCount, int overflowCount) {
    }

    record TargetColumn(int x, int z) {
    }

    private OriginDeliveryService() {
    }

    public static OriginDeliveryData deliveryData(MinecraftServer server) {
        return server.overworld().getDataStorage()
                .computeIfAbsent(OriginDeliveryData.factory(), OriginDeliveryData.DATA_NAME);
    }

    public static String deviceKey(ServerLevel level, BlockPos pos, String deviceType) {
        return level.dimension().location() + "|" + pos.asLong() + "|" + deviceType;
    }

    public static int memoryCapacity(String deviceType, boolean namedDevice) {
        int base = "l2".equals(deviceType) ? 256 : 64;
        return namedDevice ? base * 2 : base;
    }

    /** 遭遇・序章などの進行側が、degradeしてはいけないmemoryの判定を登録する。 */
    public static void registerProtectionProbe(DeliveryProtectionProbe probe) {
        if (probe != null && !PROTECTION_PROBES.contains(probe)) {
            PROTECTION_PROBES.add(probe);
        }
    }

    static boolean isDeliveryProtected(MinecraftServer server, OriginDeliveryData.DeliveryRecord record) {
        // owner/itemIdが分からない壊れた行をdegradeすると、集約へ返す場所も失う。進行保護と同じく安全側で残す。
        if (record.ownerUuid == null || record.itemId == null || record.itemId.isEmpty()) {
            return true;
        }
        for (DeliveryProtectionProbe probe : PROTECTION_PROBES) {
            try {
                if (probe.isProtected(server, record)) {
                    return true;
                }
            } catch (Exception e) {
                // 保護判定が壊れているときは進行を壊さない側へ倒す。
                TheUnderstory.LOGGER.warn("Delivery protection probe failed for {}; treating the memory as protected", record.id, e);
                return true;
            }
        }
        return false;
    }

    static int protectedActiveMemory(MinecraftServer server, OriginDeliveryData data, String deviceKey) {
        long count = 0;
        for (OriginDeliveryData.DeliveryRecord record : data.activeRecordsForDeviceOldest(deviceKey)) {
            if (isDeliveryProtected(server, record)) {
                count += Math.max(0, record.activeMemoryCount);
                if (count >= Integer.MAX_VALUE) {
                    return Integer.MAX_VALUE;
                }
            }
        }
        return (int) count;
    }

    /** 由来物を共有未配達キューへ入れる。上限・過大NBTでは個別記憶へ入れず集約漂着へ縮退する。 */
    public static EnqueueResult enqueue(
            ServerPlayer player,
            String deviceKey,
            String deviceType,
            boolean namedDevice,
            ItemStack input,
            boolean invitationBait,
            long gameTime) {
        ItemStack snapshot = input.copy();
        // 返却状態や旧配置IDは今回の配達へ持ち越さない。由来そのものだけを残す。
        snapshot.remove(UnderstoryDataComponents.ORIGIN_DELIVERY_STATE.get());
        snapshot.remove(UnderstoryDataComponents.SALVAGE_OBJECT.get());
        OriginData existing = snapshot.get(UnderstoryDataComponents.ORIGIN.get());
        UUID owner = existing != null && existing.ownerUuid().isPresent()
                ? existing.ownerUuid().orElseThrow()
                : player.getUUID();
        String ownerName = existing != null && !existing.ownerName().isEmpty()
                ? existing.ownerName()
                : player.getGameProfile().getName();
        String discardedLocation = existing != null && !existing.discardedLocation().isEmpty()
                ? existing.discardedLocation()
                : "現実";
        String originType = existing != null && !existing.originType().isEmpty()
                ? existing.originType()
                : "origin_object";
        String flavor = existing != null && !existing.flavor().isEmpty()
                ? existing.flavor()
                : "捨てられた由来物";
        snapshot.set(UnderstoryDataComponents.ORIGIN.get(), new OriginData(
                Optional.of(owner), ownerName, discardedLocation, originType, flavor));

        OriginDeliveryData data = deliveryData(player.getServer());
        String deliveryDestination = OriginDeliveryTargeting.destinationFor(snapshot, invitationBait);
        int destinationCapacity = Integer.MAX_VALUE;
        if (!invitationBait) {
            var affinityRule = ChapterAffinityService.ruleFor(snapshot);
            if (affinityRule.isPresent()) {
                String destinationId = affinityRule.orElseThrow().destination();
                var slot = ChapterAffinityService.selectSlot(destinationId, owner, data);
                if (slot.isEmpty()) {
                    TheUnderstory.LOGGER.warn("Chapter affinity delivery has no available slot: destination={} owner={}", destinationId, owner);
                    return new EnqueueResult(false, "", OUTCOME_AGGREGATE_FALLBACK, 0, 0, snapshot.getCount());
                }
                deliveryDestination = ChapterAffinityService.encodeDestination(destinationId, slot.orElseThrow().id());
                destinationCapacity = ChapterAffinityService.remainingCapacity(destinationId, slot.orElseThrow(), owner, data);
            }
        }
        int capacity = memoryCapacity(deviceType, namedDevice);
        int activeCount = data.countForDevice(deviceKey);
        int protectedCount = protectedActiveMemory(player.getServer(), data, deviceKey);
        // 新しい物は古い物より先に流れへ残す。保護中のmemoryだけは容量へ残したまま、
        // 残り容量へ入る個数を先に決めてから、不足分だけ古いactive memoryを個数単位でdegradeする。
        int individualCount = Math.min(snapshot.getCount(), Math.min(Math.max(0, capacity - protectedCount), destinationCapacity));
        if (individualCount <= 0) {
            return new EnqueueResult(false, "", OUTCOME_AGGREGATE_FALLBACK, 0, 0, snapshot.getCount());
        }
        int overflowCount = snapshot.getCount() - individualCount;
        ItemStack snapshotForSave = snapshot.copy();
        snapshotForSave.setCount(individualCount);
        int serializedBytes = OriginDeliveryReconcile.measureSerializedSize(player.serverLevel(), snapshotForSave);
        if (serializedBytes < 0 || serializedBytes > MAX_SNAPSHOT_BYTES) {
            return new EnqueueResult(false, "", OUTCOME_AGGREGATE_FALLBACK, Math.max(0, serializedBytes), 0, input.getCount());
        }
        var saved = snapshotForSave.save(player.serverLevel().registryAccess());
        if (!(saved instanceof net.minecraft.nbt.CompoundTag itemTag)) {
            return new EnqueueResult(false, "", OUTCOME_AGGREGATE_FALLBACK, serializedBytes, 0, input.getCount());
        }

        long requiredDegradationTotal = Math.max(0L, (long) activeCount + individualCount - capacity);
        int requiredDegradation = (int) Math.min(Integer.MAX_VALUE, requiredDegradationTotal);
        Map<UUID, Integer> degradedOwners = new HashMap<>();
        if (requiredDegradation > 0) {
            int degraded = degradeOldestActiveMemory(player.getServer(), data, deviceKey, requiredDegradation, degradedOwners);
            if (degraded < requiredDegradation) {
                // 保護判定を同じサーバーtick内で二度計算しているため通常は起きない。
                // 起きた場合も新規投入を優先しすぎず、収まる分だけへ落とす。
                TheUnderstory.LOGGER.warn("Origin delivery degradation fell short for {}: required={}, degraded={}",
                        deviceKey, requiredDegradation, degraded);
                individualCount = Math.max(0, individualCount - (requiredDegradation - degraded));
                overflowCount = snapshot.getCount() - individualCount;
                if (individualCount <= 0) {
                    return new EnqueueResult(false, "", OUTCOME_AGGREGATE_FALLBACK, serializedBytes, 0, input.getCount());
                }
                snapshotForSave.setCount(individualCount);
                itemTag.putInt("count", individualCount);
            }
        }

        OriginDeliveryData.DeliveryRecord record = data.createRecord(owner.toString());
        record.ownerUuid = owner;
        record.ownerName = ownerName;
        record.discardedLocation = discardedLocation;
        record.originType = originType;
        record.flavor = flavor;
        record.invitationBait = invitationBait;
        record.destination = deliveryDestination;
        record.deviceKey = deviceKey;
        record.deviceType = deviceType;
        record.namedDevice = namedDevice;
        record.gameTime = gameTime;
        record.serializedBytes = serializedBytes;
        record.memoryCount = individualCount;
        record.activeMemoryCount = individualCount;
        record.itemId = BuiltInRegistries.ITEM.getKey(snapshotForSave.getItem()).toString();
        var customName = snapshotForSave.get(DataComponents.CUSTOM_NAME);
        record.customName = customName == null ? "" : customName.getString();
        record.itemTag = itemTag;
        data.put(record);
        OriginDeliveryReconcile.syncDegradedHeaps(player.getServer(), data, degradedOwners);
        queue(record.id);
        return new EnqueueResult(true, record.id,
                overflowCount > 0 ? OUTCOME_AGGREGATE_FALLBACK : OUTCOME_QUEUED,
                serializedBytes,
                individualCount,
                overflowCount);
    }

    /** 同じ装置の古いactive memoryから必要個数だけ縮退し、物品量をowner×item集計へ残す。 */
    static int degradeOldestActiveMemory(
            MinecraftServer server,
            OriginDeliveryData data,
            String deviceKey,
            int amount,
            Map<UUID, Integer> degradedOwners) {
        int remaining = amount;
        int degradedTotal = 0;
        for (OriginDeliveryData.DeliveryRecord candidate : data.activeRecordsForDeviceOldest(deviceKey)) {
            if (remaining <= 0) {
                break;
            }
            if (isDeliveryProtected(server, candidate)) {
                continue;
            }
            int degraded = data.degradeMemory(candidate.id, remaining);
            if (degraded <= 0) {
                continue;
            }
            degradedTotal += degraded;
            remaining -= degraded;
            if (candidate.ownerUuid != null) {
                degradedOwners.merge(candidate.ownerUuid, degraded, Integer::sum);
            }
            removeTerminalPlacementIfClosed(server, data, candidate.id);
            OriginDeliveryReconcile.applyDegradationToMaterialized(server, data, candidate.id);
        }
        return degradedTotal;
    }

    static void markInvalidAndResync(MinecraftServer server, String deliveryId) {
        OriginDeliveryData data = deliveryData(server);
        Optional<UUID> owner = data.recordMetadata(deliveryId).map(record -> record.ownerUuid);
        data.markInvalid(deliveryId);
        removeTerminalPlacementIfClosed(server, data, deliveryId);
        OriginDeliveryReconcile.applyDegradationToMaterialized(server, data, deliveryId);
        owner.ifPresent(uuid -> OriginDeliveryReconcile.syncOwnerHeap(server, data, uuid));
    }

    static void removeTerminalPlacementIfClosed(MinecraftServer server, OriginDeliveryData data, String deliveryId) {
        data.recordMetadata(deliveryId)
                .filter(record -> OriginDeliveryData.isClosed(record.status))
                .ifPresent(record -> ContentPlacementService.placementData(server).removeTerminalPlacement(record.placementId()));
    }

    /** hidden chunkから戻った実体が join した時点で、配達台帳のterminal/active量へ合わせる。 */

    /**
     * 実体表示を配達台帳へ合わせる。terminalなら除去し、activeならhidden残留でずれたstack countを正本へ戻す。
     * 戻り値は実体を除去または補正したか。
     */



    /** 見えている実体はdegrade量へ合わせ、0件なら残さない。hidden chunkの旧実体は拾得時に台帳正本で補正する。 */

    /** degradeは投棄イベントではないため、影響を受けたownerのheapを配達台帳側から冪等に再同期する。 */




    /** S1の実配置分類。正典の後続章アフィニティ記録とは別に、第1章へ届く物だけを果樹園へ寄せる。 */

    public static void queue(String deliveryId) {
        synchronized (PENDING) {
            PENDING.add(deliveryId);
        }
    }

    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.isClientSide
                || !level.dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return;
        }
        ChunkPos chunkPos = event.getChunk().getPos();
        OriginDeliveryData data = deliveryData(level.getServer());
        ContentPlacementData placements = ContentPlacementService.placementData(level.getServer());
        synchronized (PENDING) {
            for (OriginDeliveryData.DeliveryRecord record : data.activeRecords()) {
                if (placements.isTaken(record.placementId())) {
                    continue;
                }
                if (!OriginDeliveryTargeting.isKnownDestination(record.destination)) {
                    continue;
                }
                TargetColumn column = OriginDeliveryTargeting.targetColumn(record);
                if ((column.x() >> 4) == chunkPos.x && (column.z() >> 4) == chunkPos.z) {
                    PENDING.add(record.id);
                }
            }
        }
    }

    public static void onServerTick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) {
        if (!placementRowsReconciled) {
            placementRowsReconciled = true;
            OriginDeliveryReconcile.reconcileTerminalPlacementRows(event.getServer());
        }
        processPending(event.getServer());
        if (event.getServer().getTickCount() % 20 == 0) {
            OriginDeliveryData data = deliveryData(event.getServer());
            ContentPlacementData placements = ContentPlacementService.placementData(event.getServer());
            synchronized (PENDING) {
                for (OriginDeliveryData.DeliveryRecord record : data.activeRecords()) {
                    if (OriginDeliveryData.STATUS_UNDELIVERED.equals(record.status)
                            && !placements.isTaken(record.placementId())) {
                        PENDING.add(record.id);
                    }
                }
            }
        }
    }

    public static void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        synchronized (PENDING) {
            PENDING.clear();
        }
        MATERIALIZED_FOR_TEST.clear();
        placementRowsReconciled = false;
    }

    /** 検証用に即時同期する。戻り値は今回実体化または既存実体へ結び直した件数。 */
    public static int syncNow(MinecraftServer server) {
        OriginDeliveryData data = deliveryData(server);
        synchronized (PENDING) {
            for (OriginDeliveryData.DeliveryRecord record : data.activeRecords()) {
                PENDING.add(record.id);
            }
        }
        return processPending(server);
    }

    static int processPending(MinecraftServer server) {
        List<String> batch;
        synchronized (PENDING) {
            if (PENDING.isEmpty()) {
                return 0;
            }
            batch = List.copyOf(PENDING);
            PENDING.clear();
        }
        int materialized = 0;
        for (String id : batch) {
            try {
                if (materialize(server, id)) {
                    materialized++;
                }
            } catch (Exception e) {
                markInvalidAndResync(server, id);
                TheUnderstory.LOGGER.warn("[VS-18] 由来物配達1件を無効化しサーバー継続: {}", id, e);
            }
        }
        return materialized;
    }

    static boolean materialize(MinecraftServer server, String deliveryId) {
        OriginDeliveryData data = deliveryData(server);
        // 状態確認はmetadata projectionで行い、重いsnapshotは実際に復元する直前だけ読む。
        Optional<OriginDeliveryData.DeliveryRecord> maybeRecord = data.recordMetadata(deliveryId);
        if (maybeRecord.isEmpty()) {
            return false;
        }
        OriginDeliveryData.DeliveryRecord record = maybeRecord.get();
        if ((!OriginDeliveryData.STATUS_UNDELIVERED.equals(record.status)
                && !OriginDeliveryData.STATUS_MATERIALIZED.equals(record.status))) {
            return false;
        }
        ContentPlacementData placements = ContentPlacementService.placementData(server);
        if (placements.isTaken(record.placementId())) {
            return false;
        }
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return false;
        }
        var affinityDestination = ChapterAffinityService.decode(record.destination);
        if (affinityDestination.isPresent() && OriginDeliveryTargeting.isDeliverySuppressed(server, record, affinityDestination.orElseThrow())) {
            return false;
        }
        boolean malformed = record.ownerUuid == null || !OriginDeliveryTargeting.isKnownDestination(record.destination);
        Optional<ItemStack> parsed = malformed
                ? Optional.empty()
                : data.record(record.id).flatMap(snapshotRecord ->
                        ItemStack.parse(level.registryAccess(), snapshotRecord.itemTag));
        if (parsed.isEmpty() || parsed.get().isEmpty()) {
            markInvalidAndResync(server, record.id);
            TheUnderstory.LOGGER.warn("[VS-18] 由来物スナップショットを復元できないため無効化: {}", record.id);
            return false;
        }

        if (affinityDestination.isPresent() && affinityDestination.orElseThrow().destination().deferUntilChunkLoad()) {
            TargetColumn column = OriginDeliveryTargeting.targetColumn(record);
            if (!level.hasChunk(column.x() >> 4, column.z() >> 4)) {
                return false;
            }
        }
        BlockPos target;
        try {
            target = OriginDeliveryTargeting.targetPosition(level, record);
        } catch (Exception exception) {
            if (affinityDestination.isPresent()
                    && OriginDeliveryData.STATUS_UNDELIVERED.equals(record.status)
                    && !record.hasPosition) {
                String fallback = affinityDestination.orElseThrow().destination().fallback();
                data.rerouteUndeliveredDestination(record.id, fallback);
                queue(record.id);
                TheUnderstory.LOGGER.warn("[VS-54] 章アフィニティ配達slotを置けずfallbackへ付け替え: {} -> {}", record.id, fallback, exception);
                return false;
            }
            throw exception;
        }
        if (affinityDestination.isEmpty()) {
            level.getChunkSource().getChunk(target.getX() >> 4, target.getZ() >> 4, true);
        }
        AABB box = new AABB(target).inflate(2.0D, 2.0D, 2.0D);
        SalvageObjectEntity entity = null;
        for (SalvageObjectEntity candidate : level.getEntitiesOfClass(SalvageObjectEntity.class, box)) {
            if (!candidate.isRemoved() && record.placementId().equals(candidate.placementId())) {
                entity = candidate;
                break;
            }
        }
        ItemStack display = parsed.get().copy();
        display.set(UnderstoryDataComponents.SALVAGE_OBJECT.get(), new SalvageObjectData(
                record.placementId(), SalvageObjectData.SHARED_ORIGIN, Optional.empty(), Optional.empty()));
        if (entity == null) {
            entity = new SalvageObjectEntity(UnderstoryEntities.SALVAGE_OBJECT.get(), level);
            entity.setPos(target.getX() + 0.5D, target.getY() + 0.18D, target.getZ() + 0.5D);
            entity.configure(record.placementId(), SalvageObjectData.SHARED_ORIGIN, Optional.empty(), Optional.empty(), display);
            if (!level.addFreshEntity(entity)) {
                queue(record.id);
                return false;
            }
        } else {
            entity.configure(record.placementId(), SalvageObjectData.SHARED_ORIGIN, Optional.empty(), Optional.empty(), display);
        }
        placements.markMaterializedAt(record.placementId(), ContentPlacementService.PLACEMENT_SCHEMA_VERSION, target.asLong());
        data.markMaterialized(record.id, target.asLong());
        captureMaterializedForTest(entity);
        return true;
    }




    /** 旧saveや検証操作で残った章アフィニティ配達実体が、lockedへ戻した章内で拾えないようにする。 */
    public static boolean isChapterGateSuppressed(MinecraftServer server, String placementId) {
        return ContentPlacementIds.originDeliveryId(placementId)
                .flatMap(id -> deliveryData(server).recordMetadata(id))
                .flatMap(record -> {
                    Optional<ChapterAffinityService.DecodedDestination> decoded = ChapterAffinityService.decode(record.destination);
                    return decoded.map(value -> OriginDeliveryTargeting.isDeliverySuppressed(server, record, value));
                })
                .orElse(false);
    }



    /**
     * slot anchorを正本にし、既存実体やブロックと重なる時だけ近傍へずらす。
     * 探索順は座標だけで決まり、ワールド乱数や時刻へ依存しない。
     */




    /** 配達placement IDに対応するcompact archiveが物品custody/closedへ確定済みかを返す。 */

    /**
     * 起動後に一度、旧terminal placement行をcompact archiveへ照合して消す。
     * archiveが無い壊れた行だけは重複取得防止を失わないよう残し、警告対象とする。
     */

    /** 拾得時に配達台帳側の返却状態を更新する。archiveへ書けたときだけtrue。 */

    static void captureMaterializedForTest(SalvageObjectEntity entity) {
        if ((Boolean.parseBoolean(System.getProperty("understory.vs18verify", "false"))
                || Boolean.parseBoolean(System.getProperty("understory.vs54verify", "false")))
                && !MATERIALIZED_FOR_TEST.contains(entity)) {
            MATERIALIZED_FOR_TEST.add(entity);
        }
    }

    /** 検証用——誰もいない環礁では実体検索が不可視チャンクを返さないため、生成参照を保持する。 */
    public static List<SalvageObjectEntity> materializedForTest(UUID owner) {
        String prefix = ContentPlacementIds.originDeliveryOwnerPrefix(owner);
        return MATERIALIZED_FOR_TEST.stream()
                .filter(entity -> entity.placementId().startsWith(prefix))
                .filter(entity -> !entity.isRemoved())
                .toList();
    }

    // ===== 公開APIのfacade——責務分割後も呼び出し側はこのクラスへ向けたままにする =====
    public static String destinationFor(ItemStack stack, boolean invitationBait) {
        return OriginDeliveryTargeting.destinationFor(stack, invitationBait);
    }

    public static boolean isMoonForestAffinity(ItemStack stack) {
        return OriginDeliveryTargeting.isMoonForestAffinity(stack);
    }

    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        OriginDeliveryReconcile.onEntityJoinLevel(event);
    }

    public static boolean reconcileOriginDeliveryEntity(ServerLevel level, SalvageObjectEntity entity) {
        return OriginDeliveryReconcile.reconcileOriginDeliveryEntity(level, entity);
    }

    public static boolean isTerminalPlacement(MinecraftServer server, String placementId) {
        return OriginDeliveryReconcile.isTerminalPlacement(server, placementId);
    }

    public static int reconcileTerminalPlacementRows(MinecraftServer server) {
        return OriginDeliveryReconcile.reconcileTerminalPlacementRows(server);
    }

    public static boolean onPicked(MinecraftServer server, String placementId, ServerPlayer picker, Optional<UUID> ownerUuid) {
        return OriginDeliveryReconcile.onPicked(server, placementId, picker, ownerUuid);
    }
}
