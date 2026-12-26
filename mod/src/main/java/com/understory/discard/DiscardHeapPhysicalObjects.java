package com.understory.discard;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ReefLayoutDefinitions.AllocationRegion;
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
import com.understory.world.SharedWorldStateData;
import com.understory.worldgen.IslandSkeleton;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;



/** heapへ実体化する物理オブジェクト。DiscardHeapServiceからの責務分割（Issue #629）。 */
final class DiscardHeapPhysicalObjects {
    private DiscardHeapPhysicalObjects() {
    }

    static int materializePhysicalObjects(ServerLevel level, BlockPos center, BlockPos communalCenter, UUID owner, String ownerName, Map<String, Integer> heapStatistics) {
        Map<String, DiscardHeapService.PhysicalType> types = new TreeMap<>();
        for (Map.Entry<String, Integer> entry : heapStatistics.entrySet()) {
            if (!entry.getKey().startsWith(PlayerDiscards.PREFIX_HEAP_PHYSICAL)) {
                continue;
            }
            String key = entry.getKey().substring(PlayerDiscards.PREFIX_HEAP_PHYSICAL.length());
            String[] parts = key.split("\\|", 2);
            if (parts.length != 2 || parts[0].isEmpty() || parts[1].isEmpty() || entry.getValue() <= 0) {
                continue;
            }
            types.put(key, new DiscardHeapService.PhysicalType(parts[1], parts[0], entry.getValue()));
        }
        ContentPlacementData placementData = ContentPlacementService.placementData(level.getServer());
        int represented = 0;
        int index = 0;
        for (DiscardHeapService.PhysicalType type : types.values()) {
            ResourceLocation itemId = ResourceLocation.tryParse(type.itemId());
            if (itemId == null) {
                continue;
            }
            Item item = BuiltInRegistries.ITEM.get(itemId);
            if (item == null || item == net.minecraft.world.item.Items.AIR) {
                continue;
            }
            String placementBaseId = ContentPlacementIds.discardObjectBase(owner, type.originType(), type.itemId());
            String placementId = placementBaseId + ":" + type.count();
            Optional<Integer> takenGeneration = placementData.latestTakenGeneration(placementBaseId + ":");
            int maxSuperseded = placementData.discardObjectMaxSupersededGeneration(placementBaseId).orElse(0);
            boolean impossibleTaken = takenGeneration.map(taken -> taken > type.count()).orElse(false);
            boolean impossibleSuperseded = maxSuperseded >= type.count();
            if (impossibleTaken || impossibleSuperseded) {
                // countは累積値なので、現在countを超えるceilingは保存破損だけが作れる。
                // 無警告で全世代を拾得済み扱いせず、将来のcount増加へ届く範囲へ修復する。
                TheUnderstory.LOGGER.warn("Discard object generation ceiling exceeds current count for {} (count={}, taken={}, superseded={}); clamped",
                        placementBaseId, type.count(), takenGeneration.orElse(0), maxSuperseded);
                placementData.clampDiscardObjectGenerationCeilings(placementBaseId, type.count());
                takenGeneration = placementData.latestTakenGeneration(placementBaseId + ":");
            }
            if (placementData.isTaken(placementId)) {
                continue;
            }
            Optional<SalvageObjectEntity> existing = findPhysicalEntity(level, center, placementBaseId + ":");
            if (existing.isEmpty() && !communalCenter.equals(center)) {
                existing = findPhysicalEntity(level, communalCenter, placementBaseId + ":");
                if (existing.isPresent()) {
                    // 実体は所有者データから再構成できる。チャンクをまたぐ teleport より、
                    // 仮区画側を回収して捨て場側へ出し直す方が保存・検索の両面で安定する。
                    existing.get().discard();
                    existing = Optional.empty();
                }
            }
            if (takenGeneration.isPresent() && takenGeneration.orElseThrow() >= type.count()) {
                continue;
            }
            Optional<Integer> materializedGeneration = placementData.latestMaterializedGeneration(placementBaseId + ":");
            boolean materializedAtCenter = materializedGeneration
                    .filter(generation -> generation == type.count())
                    .flatMap(generation -> placementData.materializedPosition(placementBaseId + ":" + generation))
                    .map(position -> {
                        BlockPos materializedPos = BlockPos.of(position);
                        return BlockPos.asLong(materializedPos.getX(), 0, materializedPos.getZ())
                                == BlockPos.asLong(center.getX(), 0, center.getZ());
                    })
                    .orElse(false);
            if (existing.isEmpty() && materializedAtCenter) {
                continue;
            }
            int unreturnedCount = takenGeneration.map(taken -> type.count() - taken).orElse(type.count());
            int count = Math.max(1, Math.min(unreturnedCount, new ItemStack(item).getMaxStackSize()));
            ItemStack stack = new ItemStack(item, count);
            stack.set(UnderstoryDataComponents.ORIGIN.get(), OriginData.of(
                    owner,
                    ownerName == null || ownerName.isEmpty() ? owner.toString().substring(0, 8) : ownerName,
                    "現実",
                    type.originType(),
                    "自分の区画に届いた物"));
            if (existing.isPresent()) {
                existing.get().configure(placementId, SalvageObjectData.WORLD_UNIQUE, Optional.empty(), Optional.empty(), stack);
                placementData.supersedeMaterializedPrefixExcept(placementBaseId + ":", placementId, ContentPlacementService.PLACEMENT_SCHEMA_VERSION);
                placementData.markMaterializedAt(placementId, ContentPlacementService.PLACEMENT_SCHEMA_VERSION, center.asLong());
                captureMaterializedForTest(existing.get());
                represented++;
                index++;
                continue;
            }
            placementData.supersedeMaterializedPrefixExcept(placementBaseId + ":", placementId, ContentPlacementService.PLACEMENT_SCHEMA_VERSION);
            double[] objectPos = objectPosition(center, index);
            DiscardHeapService.PENDING_PHYSICAL_SPAWNS.put(placementBaseId, new DiscardHeapService.PendingPhysicalSpawn(
                    level.dimension().location().toString(),
                    placementId,
                    stack.copy(),
                    objectPos[0],
                    objectPos[1],
                    objectPos[2]));
            represented++;
            index++;
        }
        return represented;
    }

    public static List<SalvageObjectEntity> materializedPhysicalObjectsForTest(UUID owner) {
        String ownerPrefix = ContentPlacementIds.discardObjectOwnerPrefix(owner);
        return DiscardHeapService.MATERIALIZED_FOR_TEST.stream()
                .filter(entity -> entity.placementId().startsWith(ownerPrefix))
                .filter(entity -> !entity.isRemoved())
                .toList();
    }

    static void captureMaterializedForTest(SalvageObjectEntity entity) {
        if (Boolean.parseBoolean(System.getProperty("understory.vs17verify", "false"))
                && !DiscardHeapService.MATERIALIZED_FOR_TEST.contains(entity)) {
            DiscardHeapService.MATERIALIZED_FOR_TEST.add(entity);
        }
    }

    static void processPendingPhysicalSpawns(MinecraftServer server) {
        if (DiscardHeapService.PENDING_PHYSICAL_SPAWNS.isEmpty()) {
            return;
        }
        List<Map.Entry<String, DiscardHeapService.PendingPhysicalSpawn>> batch = List.copyOf(DiscardHeapService.PENDING_PHYSICAL_SPAWNS.entrySet());
        for (Map.Entry<String, DiscardHeapService.PendingPhysicalSpawn> entry : batch) {
            String placementBaseId = entry.getKey();
            DiscardHeapService.PendingPhysicalSpawn pending = entry.getValue();
            ServerLevel level = server.getLevel(net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.DIMENSION,
                    ResourceLocation.parse(pending.dimension())));
            if (level == null) {
                continue;
            }
            level.getChunkSource().getChunk((int) Math.floor(pending.x()) >> 4, (int) Math.floor(pending.z()) >> 4, true);
            ContentPlacementData placementData = ContentPlacementService.placementData(server);
            BlockPos pos = BlockPos.containing(pending.x(), pending.y(), pending.z());
            Optional<SalvageObjectEntity> existing = findPhysicalEntity(level, pos, placementBaseId + ":");
            SalvageObjectEntity entity = existing.orElse(null);
            if (entity == null) {
                entity = new SalvageObjectEntity(UnderstoryEntities.SALVAGE_OBJECT.get(), level);
                entity.setPos(pending.x(), pending.y(), pending.z());
                entity.configure(pending.placementId(), SalvageObjectData.WORLD_UNIQUE, Optional.empty(), Optional.empty(), pending.stack());
                if (!level.addFreshEntity(entity)) {
                    continue;
                }
            } else {
                entity.configure(pending.placementId(), SalvageObjectData.WORLD_UNIQUE, Optional.empty(), Optional.empty(), pending.stack());
            }
            placementData.markMaterializedAt(pending.placementId(), ContentPlacementService.PLACEMENT_SCHEMA_VERSION, pos.asLong());
            captureMaterializedForTest(entity);
            DiscardHeapService.PENDING_PHYSICAL_SPAWNS.remove(placementBaseId, pending);
        }
    }

    static double[] objectPosition(BlockPos center, int index) {
        int[] offset = DiscardHeapService.OBJECT_OFFSETS[index % DiscardHeapService.OBJECT_OFFSETS.length];
        return new double[]{
                center.getX() + offset[0] * 0.42D + 0.5D,
                center.getY() + 0.28D + (index / DiscardHeapService.OBJECT_OFFSETS.length) * 0.18D,
                center.getZ() + offset[1] * 0.42D + 0.5D
        };
    }

    static Optional<SalvageObjectEntity> findPhysicalEntity(ServerLevel level, BlockPos center, String placementIdPrefix) {
        AABB box = new AABB(center).inflate(8.0D, 5.0D, 8.0D);
        for (SalvageObjectEntity entity : level.getEntitiesOfClass(SalvageObjectEntity.class, box)) {
            if (!entity.isRemoved() && entity.placementId().startsWith(placementIdPrefix)) {
                return Optional.of(entity);
            }
        }
        return Optional.empty();
    }

}
