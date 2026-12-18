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

    private static final ResourceLocation MOON_FOREST = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "moon_forest");
    private static final ResourceLocation DRIFT_BEACH = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "drift_beach");
    private static final Set<String> PENDING = new HashSet<>();
    private static final List<SalvageObjectEntity> MATERIALIZED_FOR_TEST = new ArrayList<>();
    private static final List<DeliveryProtectionProbe> PROTECTION_PROBES = new CopyOnWriteArrayList<>();
    private static boolean placementRowsReconciled;

    public record EnqueueResult(boolean queued, String deliveryId, String outcome, int serializedBytes, int individualCount, int overflowCount) {
    }

    private record TargetColumn(int x, int z) {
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

    private static boolean isDeliveryProtected(MinecraftServer server, OriginDeliveryData.DeliveryRecord record) {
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

    private static int protectedActiveMemory(MinecraftServer server, OriginDeliveryData data, String deviceKey) {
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
        String deliveryDestination = destinationFor(snapshot, invitationBait);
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
        int serializedBytes = measureSerializedSize(player.serverLevel(), snapshotForSave);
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
        syncDegradedHeaps(player.getServer(), data, degradedOwners);
        queue(record.id);
        return new EnqueueResult(true, record.id,
                overflowCount > 0 ? OUTCOME_AGGREGATE_FALLBACK : OUTCOME_QUEUED,
                serializedBytes,
                individualCount,
                overflowCount);
    }

    /** 同じ装置の古いactive memoryから必要個数だけ縮退し、物品量をowner×item集計へ残す。 */
    private static int degradeOldestActiveMemory(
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
            applyDegradationToMaterialized(server, data, candidate.id);
        }
        return degradedTotal;
    }

    private static void markInvalidAndResync(MinecraftServer server, String deliveryId) {
        OriginDeliveryData data = deliveryData(server);
        Optional<UUID> owner = data.recordMetadata(deliveryId).map(record -> record.ownerUuid);
        data.markInvalid(deliveryId);
        removeTerminalPlacementIfClosed(server, data, deliveryId);
        applyDegradationToMaterialized(server, data, deliveryId);
        owner.ifPresent(uuid -> syncOwnerHeap(server, data, uuid));
    }

    private static void removeTerminalPlacementIfClosed(MinecraftServer server, OriginDeliveryData data, String deliveryId) {
        data.recordMetadata(deliveryId)
                .filter(record -> OriginDeliveryData.isClosed(record.status))
                .ifPresent(record -> ContentPlacementService.placementData(server).removeTerminalPlacement(record.placementId()));
    }

    /** hidden chunkから戻った実体が join した時点で、配達台帳のterminal/active量へ合わせる。 */
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof SalvageObjectEntity entity)
                || event.getLevel().isClientSide()
                || !(event.getLevel() instanceof ServerLevel level)
                || !level.dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return;
        }
        Optional<OriginDeliveryData.DeliveryRecord> record = originDeliveryRecord(level, entity);
        if (record.isPresent() && isTerminal(record.orElseThrow())) {
            // terminal化前のhidden実体を一度でも表示しない。join済みの個体はreconcile側がdiscardする。
            event.setCanceled(true);
            return;
        }
        reconcileOriginDeliveryEntity(level, entity);
    }

    /**
     * 実体表示を配達台帳へ合わせる。terminalなら除去し、activeならhidden残留でずれたstack countを正本へ戻す。
     * 戻り値は実体を除去または補正したか。
     */
    public static boolean reconcileOriginDeliveryEntity(ServerLevel level, SalvageObjectEntity entity) {
        Optional<OriginDeliveryData.DeliveryRecord> maybeRecord = originDeliveryRecord(level, entity);
        if (maybeRecord.isEmpty()) {
            return false;
        }
        OriginDeliveryData.DeliveryRecord record = maybeRecord.orElseThrow();
        if (isTerminal(record)) {
            entity.discard();
            return true;
        }
        if (!OriginDeliveryData.isActiveInFlow(record.status) || record.activeMemoryCount <= 0) {
            return false;
        }
        ItemStack stack = entity.carriedItem();
        if (stack.isEmpty() || stack.getCount() == record.activeMemoryCount) {
            return false;
        }
        stack.setCount(record.activeMemoryCount);
        entity.configure(entity.placementId(), entity.layer(), entity.lorePageId(), entity.targetUuid(), stack);
        return true;
    }

    private static boolean isTerminal(OriginDeliveryData.DeliveryRecord record) {
        return OriginDeliveryData.isItemCustody(record.status) || OriginDeliveryData.isClosed(record.status);
    }

    private static Optional<OriginDeliveryData.DeliveryRecord> originDeliveryRecord(ServerLevel level, SalvageObjectEntity entity) {
        return ContentPlacementIds.originDeliveryId(entity.placementId())
                .flatMap(id -> deliveryData(level.getServer()).recordMetadata(id));
    }

    /** 見えている実体はdegrade量へ合わせ、0件なら残さない。hidden chunkの旧実体は拾得時に台帳正本で補正する。 */
    private static void applyDegradationToMaterialized(MinecraftServer server, OriginDeliveryData data, String deliveryId) {
        Optional<OriginDeliveryData.DeliveryRecord> maybeRecord = data.recordMetadata(deliveryId);
        if (maybeRecord.isEmpty()) {
            return;
        }
        OriginDeliveryData.DeliveryRecord record = maybeRecord.orElseThrow();
        if (!OriginDeliveryData.STATUS_MATERIALIZED.equals(record.status)
                && !OriginDeliveryData.STATUS_DEGRADED.equals(record.status)
                && !OriginDeliveryData.STATUS_INVALID.equals(record.status)) {
            return;
        }
        if (!record.hasPosition) {
            return;
        }
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        BlockPos center = BlockPos.of(record.position);
        if (!level.isLoaded(center)) {
            return;
        }
        AABB box = new AABB(center).inflate(2.0D, 2.0D, 2.0D);
        for (SalvageObjectEntity entity : level.getEntitiesOfClass(SalvageObjectEntity.class, box)) {
            if (!record.placementId().equals(entity.placementId()) || entity.isRemoved()) {
                continue;
            }
            if (record.activeMemoryCount <= 0) {
                entity.discard();
                continue;
            }
            Optional<ItemStack> parsed = data.record(record.id).flatMap(snapshot ->
                    ItemStack.parse(level.registryAccess(), snapshot.itemTag));
            if (parsed.isEmpty() || parsed.get().isEmpty()) {
                continue;
            }
            ItemStack display = parsed.get().copy();
            display.set(UnderstoryDataComponents.SALVAGE_OBJECT.get(), new SalvageObjectData(
                    record.placementId(), SalvageObjectData.SHARED_ORIGIN, Optional.empty(), Optional.empty()));
            entity.configure(record.placementId(), SalvageObjectData.SHARED_ORIGIN, Optional.empty(), Optional.empty(), display);
        }
    }

    /** degradeは投棄イベントではないため、影響を受けたownerのheapを配達台帳側から冪等に再同期する。 */
    private static void syncDegradedHeaps(MinecraftServer server, OriginDeliveryData data, Map<UUID, Integer> degradedOwners) {
        for (UUID owner : degradedOwners.keySet()) {
            syncOwnerHeap(server, data, owner);
        }
    }

    private static void syncOwnerHeap(MinecraftServer server, OriginDeliveryData data, UUID owner) {
        if (owner == null) {
            return;
        }
        try {
            ServerPlayer online = server.getPlayerList().getPlayer(owner);
            String ownerName = online != null ? online.getGameProfile().getName() : data.ownerName(owner).orElse(owner.toString());
            DiscardHeapService.syncOwner(server, owner, ownerName, DiscardSiteService.readPlayerDiscards(server, owner));
        } catch (Exception e) {
            TheUnderstory.LOGGER.warn("Failed to resync discard heap for origin memory owner {}", owner, e);
        }
    }

    private static int measureSerializedSize(ServerLevel level, ItemStack stack) {
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
        try {
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, stack);
            return buf.readableBytes();
        } catch (Exception e) {
            return -1;
        } finally {
            buf.release();
        }
    }

    public static String destinationFor(ItemStack stack, boolean invitationBait) {
        if (invitationBait) {
            return DESTINATION_STAGNATION;
        }
        return isMoonForestAffinity(stack) ? DESTINATION_ORCHARD : DESTINATION_PATH_CORNER;
    }

    /** S1の実配置分類。正典の後続章アフィニティ記録とは別に、第1章へ届く物だけを果樹園へ寄せる。 */
    public static boolean isMoonForestAffinity(ItemStack stack) {
        String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().toLowerCase(java.util.Locale.ROOT);
        return stack.is(ItemTags.SAPLINGS)
                || stack.is(ItemTags.FLOWERS)
                || stack.is(ItemTags.LEAVES)
                || stack.getItem() instanceof HoeItem
                || stack.is(Items.WHEAT_SEEDS)
                || stack.is(Items.BEETROOT_SEEDS)
                || stack.is(Items.MELON_SEEDS)
                || stack.is(Items.PUMPKIN_SEEDS)
                || stack.is(Items.TORCHFLOWER_SEEDS)
                || stack.is(Items.PITCHER_POD)
                || id.contains("moon")
                || id.contains("seed")
                || id.contains("sapling")
                || id.contains("flower")
                || id.contains("leaves")
                || id.contains("crop")
                || id.contains("plant")
                || id.contains("vine")
                || id.contains("kelp")
                || id.contains("cactus")
                || id.contains("sugar_cane");
    }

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
                if (!isKnownDestination(record.destination)) {
                    continue;
                }
                TargetColumn column = targetColumn(record);
                if ((column.x() >> 4) == chunkPos.x && (column.z() >> 4) == chunkPos.z) {
                    PENDING.add(record.id);
                }
            }
        }
    }

    public static void onServerTick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) {
        if (!placementRowsReconciled) {
            placementRowsReconciled = true;
            reconcileTerminalPlacementRows(event.getServer());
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

    private static int processPending(MinecraftServer server) {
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

    private static boolean materialize(MinecraftServer server, String deliveryId) {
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
        if (affinityDestination.isPresent() && isDeliverySuppressed(server, record, affinityDestination.orElseThrow())) {
            return false;
        }
        boolean malformed = record.ownerUuid == null || !isKnownDestination(record.destination);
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
            TargetColumn column = targetColumn(record);
            if (!level.hasChunk(column.x() >> 4, column.z() >> 4)) {
                return false;
            }
        }
        BlockPos target;
        try {
            target = targetPosition(level, record);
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

    private static boolean isKnownDestination(String destination) {
        return DESTINATION_ORCHARD.equals(destination)
                || DESTINATION_PATH_CORNER.equals(destination)
                || DESTINATION_STAGNATION.equals(destination)
                || ChapterAffinityService.isAffinityDestination(destination);
    }

    private static TargetColumn targetColumn(OriginDeliveryData.DeliveryRecord record) {
        if (record.hasPosition) {
            BlockPos pos = BlockPos.of(record.position);
            return new TargetColumn(pos.getX(), pos.getZ());
        }
        Optional<ChapterAffinityService.DecodedDestination> affinity = ChapterAffinityService.decode(record.destination);
        Position base = affinity.map(value -> affinityAnchorPosition(value)).orElseGet(() -> anchorPosition(record.destination));
        if (affinity.isPresent()) {
            return new TargetColumn(base.x(), base.z());
        }
        int index = Math.max(0, record.sequence - 1);
        if (DESTINATION_ORCHARD.equals(record.destination)) {
            double angle = index * 2.399963D;
            double radius = 2.0D + (index % 5);
            return new TargetColumn(
                    base.x() + (int) Math.round(Math.cos(angle) * radius),
                    base.z() + (int) Math.round(Math.sin(angle) * radius));
        }
        if (DESTINATION_STAGNATION.equals(record.destination)) {
            double angle = index * 2.399963D;
            double radius = 1.0D + (index % 3);
            return new TargetColumn(
                    base.x() + (int) Math.round(Math.cos(angle) * radius),
                    base.z() + (int) Math.round(Math.sin(angle) * radius));
        }
        int side = index % 4;
        int distance = 2 + (index % 5);
        return switch (side) {
            case 0 -> new TargetColumn(base.x() + distance, base.z() + 1);
            case 1 -> new TargetColumn(base.x() - 1, base.z() + distance);
            case 2 -> new TargetColumn(base.x() + 1, base.z() - distance);
            default -> new TargetColumn(base.x() - distance, base.z() - 1);
        };
    }

    private static BlockPos targetPosition(ServerLevel level, OriginDeliveryData.DeliveryRecord record) {
        Optional<ChapterAffinityService.DecodedDestination> affinity = ChapterAffinityService.decode(record.destination);
        if (affinity.isPresent()) {
            if (record.hasPosition) {
                return BlockPos.of(record.position);
            }
            return affinityTargetPosition(level, affinity.orElseThrow(), record);
        }
        TargetColumn column = targetColumn(record);
        level.getChunkSource().getChunk(column.x() >> 4, column.z() >> 4, true);
        int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.x(), column.z());
        // 果樹園の幹・囲い・骨格床の上を地表と誤認しない。由来物は章の地面へ落ちるのが正しく、
        // 構造物の上へ乗ると探索時に届かない宝物に見える。
        while (surfaceY > level.getMinBuildHeight() + 1) {
            BlockPos supportPos = new BlockPos(column.x(), surfaceY - 1, column.z());
            var support = level.getBlockState(supportPos);
            if (!isArtificialSupport(support)) {
                break;
            }
            surfaceY--;
        }
        return new BlockPos(column.x(), Math.max(level.getMinBuildHeight() + 1, surfaceY), column.z());
    }

    /** 旧saveや検証操作で残った章アフィニティ配達実体が、lockedへ戻した章内で拾えないようにする。 */
    public static boolean isChapterGateSuppressed(MinecraftServer server, String placementId) {
        return ContentPlacementIds.originDeliveryId(placementId)
                .flatMap(id -> deliveryData(server).recordMetadata(id))
                .flatMap(record -> {
                    Optional<ChapterAffinityService.DecodedDestination> decoded = ChapterAffinityService.decode(record.destination);
                    return decoded.map(value -> isDeliverySuppressed(server, record, value));
                })
                .orElse(false);
    }

    private static boolean isDeliverySuppressed(
            MinecraftServer server,
            OriginDeliveryData.DeliveryRecord record,
            ChapterAffinityService.DecodedDestination decoded) {
        Position probe;
        if (record.hasPosition) {
            BlockPos pos = BlockPos.of(record.position);
            probe = new Position(pos.getX(), pos.getY(), pos.getZ());
        } else {
            probe = affinityAnchorPosition(decoded);
        }
        return com.understory.chapter.ChapterGateService.isContentSuppressed(server, decoded.destinationId(), probe);
    }

    private static Position affinityAnchorPosition(ChapterAffinityService.DecodedDestination decoded) {
        ResourceLocation reefId = ResourceLocation.tryParse(decoded.destination().reef());
        ReefLayoutDefinition reef = reefId == null ? null : UnderstoryContentManager.reefLayout(reefId);
        if (reef == null) {
            throw new IllegalStateException("章アフィニティ配達先の環礁配置表がありません: " + decoded.destination().reef());
        }
        LayoutAnchor anchor = reef.anchor(decoded.slot().anchor());
        if (anchor == null) {
            throw new IllegalStateException("章アフィニティ配達先のアンカーがありません: " + decoded.slot().anchor());
        }
        return anchor.position();
    }

    /**
     * slot anchorを正本にし、既存実体やブロックと重なる時だけ近傍へずらす。
     * 探索順は座標だけで決まり、ワールド乱数や時刻へ依存しない。
     */
    private static BlockPos affinityTargetPosition(
            ServerLevel level,
            ChapterAffinityService.DecodedDestination decoded,
            OriginDeliveryData.DeliveryRecord record) {
        Position anchor = affinityAnchorPosition(decoded);
        int radius = 7;
        for (int range = 0; range <= radius; range++) {
            for (int dx = -range; dx <= range; dx++) {
                for (int dz = -range; dz <= range; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != range) {
                        continue;
                    }
                    for (int dy = 0; dy <= 2; dy++) {
                        BlockPos candidate = new BlockPos(anchor.x() + dx, anchor.y() + dy, anchor.z() + dz);
                        if (isAffinityPositionFree(level, candidate)) {
                            return candidate;
                        }
                    }
                    for (int dy = 1; dy <= 2; dy++) {
                        BlockPos candidate = new BlockPos(anchor.x() + dx, anchor.y() - dy, anchor.z() + dz);
                        if (isAffinityPositionFree(level, candidate)) {
                            return candidate;
                        }
                    }
                }
            }
        }
        throw new IllegalStateException("章アフィニティ配達slotに空きがありません: " + decoded.destinationId() + "/" + decoded.slot().id());
    }

    private static boolean isAffinityPositionFree(ServerLevel level, BlockPos pos) {
        if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) {
            return false;
        }
        if (!level.isEmptyBlock(pos) && !level.getBlockState(pos).canBeReplaced()) {
            return false;
        }
        return level.getEntitiesOfClass(SalvageObjectEntity.class, new AABB(pos).inflate(0.35D, 0.35D, 0.35D)).isEmpty();
    }

    private static boolean isArtificialSupport(net.minecraft.world.level.block.state.BlockState state) {
        return state.is(net.minecraft.world.level.block.Blocks.OAK_LOG)
                || state.is(net.minecraft.world.level.block.Blocks.SPRUCE_LOG)
                || state.is(net.minecraft.world.level.block.Blocks.OAK_PLANKS)
                || state.is(net.minecraft.world.level.block.Blocks.SPRUCE_PLANKS)
                || state.is(net.minecraft.world.level.block.Blocks.OAK_FENCE)
                || state.is(net.minecraft.world.level.block.Blocks.SPRUCE_FENCE)
                || state.is(net.minecraft.world.level.block.Blocks.STONE_BRICK_WALL)
                || state.is(net.minecraft.world.level.block.Blocks.STONE_BRICK_SLAB)
                || state.is(net.minecraft.world.level.block.Blocks.SPRUCE_SLAB)
                || state.is(net.minecraft.world.level.block.Blocks.STONE_BRICKS)
                || state.is(net.minecraft.world.level.block.Blocks.CHISELED_STONE_BRICKS)
                || state.is(net.minecraft.world.level.block.Blocks.CHEST)
                || state.is(net.minecraft.world.level.block.Blocks.BARREL);
    }

    private static Position anchorPosition(String destination) {
        ResourceLocation reefId = DESTINATION_STAGNATION.equals(destination) ? DRIFT_BEACH : MOON_FOREST;
        String anchorName = DESTINATION_ORCHARD.equals(destination)
                ? "unwritten_orchard"
                : DESTINATION_STAGNATION.equals(destination)
                        ? "stagnant_hollow"
                        : "approach_path";
        ReefLayoutDefinition reef = UnderstoryContentManager.reefLayout(reefId);
        if (reef == null) {
            throw new IllegalStateException("由来物配達先の環礁配置表がありません: " + reefId);
        }
        LayoutAnchor anchor = reef.anchor(anchorName);
        if (anchor == null) {
            throw new IllegalStateException("由来物配達先のアンカーがありません: " + anchorName);
        }
        return anchor.position();
    }

    /** 配達placement IDに対応するcompact archiveが物品custody/closedへ確定済みかを返す。 */
    public static boolean isTerminalPlacement(MinecraftServer server, String placementId) {
        Optional<String> parsedId = ContentPlacementIds.originDeliveryId(placementId);
        if (parsedId.isEmpty()) {
            return false;
        }
        return deliveryData(server).recordMetadata(parsedId.orElseThrow())
                .map(record -> OriginDeliveryData.isItemCustody(record.status) || OriginDeliveryData.isClosed(record.status))
                .orElse(false);
    }

    /**
     * 起動後に一度、旧terminal placement行をcompact archiveへ照合して消す。
     * archiveが無い壊れた行だけは重複取得防止を失わないよう残し、警告対象とする。
     */
    public static int reconcileTerminalPlacementRows(MinecraftServer server) {
        OriginDeliveryData data = deliveryData(server);
        ContentPlacementData placements = ContentPlacementService.placementData(server);
        int removed = 0;
        int repaired = 0;
        int missingArchive = 0;
        for (String placementId : placements.placementIdsWithPrefix(ContentPlacementIds.ORIGIN_DELIVERY_PREFIX)) {
            Optional<String> parsedId = ContentPlacementIds.originDeliveryId(placementId);
            if (parsedId.isEmpty()) {
                continue;
            }
            String deliveryId = parsedId.orElseThrow();
            Optional<OriginDeliveryData.DeliveryRecord> maybeRecord = data.recordMetadata(deliveryId);
            boolean rowTaken = placements.isTaken(placementId);
            if (maybeRecord.isEmpty()) {
                if (rowTaken) {
                    missingArchive++;
                }
                continue;
            }
            OriginDeliveryData.DeliveryRecord record = maybeRecord.orElseThrow();
            boolean archiveTerminal = OriginDeliveryData.isItemCustody(record.status) || OriginDeliveryData.isClosed(record.status);
            if (archiveTerminal) {
                if (placements.removeTerminalPlacement(placementId)) {
                    removed++;
                }
                continue;
            }
            if (rowTaken) {
                UUID picker = placements.takenBy(placementId).orElse(record.ownerUuid);
                boolean ownerPicked = record.ownerUuid != null && record.ownerUuid.equals(picker);
                if (data.markPicked(deliveryId, picker, ownerPicked)
                        && placements.removeTerminalPlacement(placementId)) {
                    repaired++;
                }
            }
        }
        if (removed > 0 || repaired > 0) {
            TheUnderstory.LOGGER.info("Origin delivery placement reconciliation removed {} terminal row(s) and repaired {} legacy taken row(s)", removed, repaired);
        }
        if (missingArchive > 0) {
            TheUnderstory.LOGGER.warn("Origin delivery placement reconciliation kept {} taken row(s) because their compact archive rows are missing", missingArchive);
        }
        return removed + repaired;
    }

    /** 拾得時に配達台帳側の返却状態を更新する。archiveへ書けたときだけtrue。 */
    public static boolean onPicked(MinecraftServer server, String placementId, ServerPlayer picker, Optional<UUID> ownerUuid) {
        Optional<String> parsedId = ContentPlacementIds.originDeliveryId(placementId);
        if (parsedId.isEmpty()) {
            return false;
        }
        String id = parsedId.orElseThrow();
        boolean ownerPicked = ownerUuid.map(owner -> owner.equals(picker.getUUID())).orElse(false);
        OriginDeliveryData data = deliveryData(server);
        Optional<UUID> deliveryOwner = data.recordMetadata(id).map(record -> record.ownerUuid);
        boolean archived = data.markPicked(id, picker.getUUID(), ownerPicked);
        if (!archived) {
            TheUnderstory.LOGGER.warn("Origin delivery archive row is missing for picked placement {}; keeping placement row as duplicate-protection fallback", placementId);
        } else {
            // active memoryが全てcustodyへ移った所有者では、不在札の表示条件を直ちに再評価する。
            deliveryOwner.ifPresent(owner -> syncOwnerHeap(server, data, owner));
        }
        return archived;
    }

    private static void captureMaterializedForTest(SalvageObjectEntity entity) {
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
}
