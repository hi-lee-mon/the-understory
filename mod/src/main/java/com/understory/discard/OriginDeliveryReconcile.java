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



/** 配達entityの実体化reconcileと終端配置。OriginDeliveryServiceからの責務分割（Issue #621）。 */
final class OriginDeliveryReconcile {
    private OriginDeliveryReconcile() {
    }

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

    static void applyDegradationToMaterialized(MinecraftServer server, OriginDeliveryData data, String deliveryId) {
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

    static void syncDegradedHeaps(MinecraftServer server, OriginDeliveryData data, Map<UUID, Integer> degradedOwners) {
        for (UUID owner : degradedOwners.keySet()) {
            syncOwnerHeap(server, data, owner);
        }
    }

    static void syncOwnerHeap(MinecraftServer server, OriginDeliveryData data, UUID owner) {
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

    static int measureSerializedSize(ServerLevel level, ItemStack stack) {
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

    static Optional<OriginDeliveryData.DeliveryRecord> originDeliveryRecord(ServerLevel level, SalvageObjectEntity entity) {
        return ContentPlacementIds.originDeliveryId(entity.placementId())
                .flatMap(id -> OriginDeliveryService.deliveryData(level.getServer()).recordMetadata(id));
    }

    static boolean isTerminal(OriginDeliveryData.DeliveryRecord record) {
        return OriginDeliveryData.isItemCustody(record.status) || OriginDeliveryData.isClosed(record.status);
    }

    public static boolean isTerminalPlacement(MinecraftServer server, String placementId) {
        Optional<String> parsedId = ContentPlacementIds.originDeliveryId(placementId);
        if (parsedId.isEmpty()) {
            return false;
        }
        return OriginDeliveryService.deliveryData(server).recordMetadata(parsedId.orElseThrow())
                .map(record -> OriginDeliveryData.isItemCustody(record.status) || OriginDeliveryData.isClosed(record.status))
                .orElse(false);
    }

    public static int reconcileTerminalPlacementRows(MinecraftServer server) {
        OriginDeliveryData data = OriginDeliveryService.deliveryData(server);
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

    public static boolean onPicked(MinecraftServer server, String placementId, ServerPlayer picker, Optional<UUID> ownerUuid) {
        Optional<String> parsedId = ContentPlacementIds.originDeliveryId(placementId);
        if (parsedId.isEmpty()) {
            return false;
        }
        String id = parsedId.orElseThrow();
        boolean ownerPicked = ownerUuid.map(owner -> owner.equals(picker.getUUID())).orElse(false);
        OriginDeliveryData data = OriginDeliveryService.deliveryData(server);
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

}
