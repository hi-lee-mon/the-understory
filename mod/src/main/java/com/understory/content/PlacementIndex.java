package com.understory.content;

import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** datapack reload時にだけ構築する静的配置索引。tick中の再構築やworld依存座標は持たない。 */
public final class PlacementIndex {
    public static final PlacementIndex EMPTY = new PlacementIndex(Map.of(), Map.of(), Map.of(), Map.of());

    private final Map<ResourceLocation, IndexedPlacement> byId;
    private final Map<DimensionChunkKey, List<IndexedPlacement>> byChunk;
    private final Map<DimensionTypeKey, List<IndexedPlacement>> byType;
    private final Map<DimensionTypeSubjectKey, List<IndexedPlacement>> byTypeSubject;

    private PlacementIndex(
            Map<ResourceLocation, IndexedPlacement> byId,
            Map<DimensionChunkKey, List<IndexedPlacement>> byChunk,
            Map<DimensionTypeKey, List<IndexedPlacement>> byType,
            Map<DimensionTypeSubjectKey, List<IndexedPlacement>> byTypeSubject) {
        this.byId = byId;
        this.byChunk = byChunk;
        this.byType = byType;
        this.byTypeSubject = byTypeSubject;
    }

    public record IndexedPlacement(ResourceLocation id, PlacementDefinition definition, Position position) {
    }

    public static PlacementIndex build(
            Map<ResourceLocation, PlacementDefinition> placements,
            Map<ResourceLocation, ReefLayoutDefinition> reefLayouts) {
        Map<ResourceLocation, IndexedPlacement> byId = new HashMap<>();
        Map<DimensionChunkKey, List<IndexedPlacement>> byChunk = new HashMap<>();
        Map<DimensionTypeKey, List<IndexedPlacement>> byType = new HashMap<>();
        Map<DimensionTypeSubjectKey, List<IndexedPlacement>> byTypeSubject = new HashMap<>();
        List<ResourceLocation> ids = new ArrayList<>(placements.keySet());
        ids.sort(Comparator.comparing(ResourceLocation::toString));
        for (ResourceLocation id : ids) {
            PlacementDefinition definition = placements.get(id);
            Optional<Position> resolved = PlacementPositions.resolve(definition, reefLayouts);
            if (resolved.isEmpty()) {
                throw new IllegalStateException("配置座標を解決できません: " + id);
            }
            IndexedPlacement indexed = new IndexedPlacement(id, definition, resolved.orElseThrow());
            byId.put(id, indexed);
            Position pos = indexed.position();
            byChunk.computeIfAbsent(
                    new DimensionChunkKey(definition.dimension(), chunkOf(pos.x()), chunkOf(pos.z())),
                    unused -> new ArrayList<>()).add(indexed);
            byType.computeIfAbsent(
                    new DimensionTypeKey(definition.dimension(), definition.type()),
                    unused -> new ArrayList<>()).add(indexed);
            byTypeSubject.computeIfAbsent(
                    new DimensionTypeSubjectKey(definition.dimension(), definition.type(), definition.subject()),
                    unused -> new ArrayList<>()).add(indexed);
        }
        return new PlacementIndex(
                Collections.unmodifiableMap(byId),
                immutableNested(byChunk),
                immutableNested(byType),
                immutableNested(byTypeSubject));
    }

    public int size() {
        return byId.size();
    }

    public Optional<IndexedPlacement> byId(ResourceLocation id) {
        return Optional.ofNullable(byId.get(id));
    }

    public List<IndexedPlacement> inChunk(String dimension, int chunkX, int chunkZ) {
        return byChunk.getOrDefault(new DimensionChunkKey(dimension, chunkX, chunkZ), List.of());
    }

    public List<IndexedPlacement> inChunk(String dimension, net.minecraft.world.level.ChunkPos chunkPos) {
        return inChunk(dimension, chunkPos.x, chunkPos.z);
    }

    /** 水平AABBが跨ぐchunkへ入る配置を返す。chunkは縦列なのでyは索引へ入れない。 */
    public List<IndexedPlacement> inAreaHorizontally(String dimension, int minX, int minZ, int maxX, int maxZ) {
        if (minX > maxX || minZ > maxZ) {
            throw new IllegalArgumentException("min must be <= max");
        }
        List<IndexedPlacement> result = new ArrayList<>();
        for (int chunkX = chunkOf(minX); chunkX <= chunkOf(maxX); chunkX++) {
            for (int chunkZ = chunkOf(minZ); chunkZ <= chunkOf(maxZ); chunkZ++) {
                result.addAll(inChunk(dimension, chunkX, chunkZ));
            }
        }
        return List.copyOf(result);
    }

    /** 水平の正方形AABBが跨ぐchunkへ入る配置を返す。円半径の近似として少し広めだが、全件走査には戻らない。 */
    public List<IndexedPlacement> nearHorizontally(String dimension, int centerX, int centerZ, int horizontalRadius) {
        if (horizontalRadius < 0) {
            throw new IllegalArgumentException("horizontalRadius must be >= 0");
        }
        return inAreaHorizontally(
                dimension,
                centerX - horizontalRadius,
                centerZ - horizontalRadius,
                centerX + horizontalRadius,
                centerZ + horizontalRadius);
    }

    public List<IndexedPlacement> ofType(String dimension, String type) {
        return byType.getOrDefault(new DimensionTypeKey(dimension, type), List.of());
    }

    public List<IndexedPlacement> ofTypeAndSubject(String dimension, String type, String subject) {
        return byTypeSubject.getOrDefault(new DimensionTypeSubjectKey(dimension, type, Optional.of(subject)), List.of());
    }

    public List<IndexedPlacement> ofTypeAndNoSubject(String dimension, String type) {
        return byTypeSubject.getOrDefault(new DimensionTypeSubjectKey(dimension, type, Optional.empty()), List.of());
    }

    private static int chunkOf(int blockCoordinate) {
        return Math.floorDiv(blockCoordinate, 16);
    }

    private static <K> Map<K, List<IndexedPlacement>> immutableNested(Map<K, List<IndexedPlacement>> source) {
        Map<K, List<IndexedPlacement>> copy = new HashMap<>();
        for (Map.Entry<K, List<IndexedPlacement>> entry : source.entrySet()) {
            copy.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        return Collections.unmodifiableMap(copy);
    }

    private record DimensionChunkKey(String dimension, int chunkX, int chunkZ) {
    }

    private record DimensionTypeKey(String dimension, String type) {
    }

    private record DimensionTypeSubjectKey(String dimension, String type, Optional<String> subject) {
    }
}
