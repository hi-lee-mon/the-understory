package com.understory.content;

import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.Position;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlacementIndexTest {
    @Test
    void indexesByIdTypeAndSubject() {
        PlacementIndex index = PlacementIndex.build(placements(), Map.of());

        assertEquals(3, index.size());
        assertEquals("minecraft:paper", index.byId(ResourceLocation.parse("understory:paper")).orElseThrow().definition().itemId());
        assertEquals(List.of("understory:paper", "understory:shared"), ids(index.ofType("understory:the_understory", "salvage_object")));
        assertEquals(List.of("understory:paper"), ids(index.ofTypeAndSubject("understory:the_understory", "salvage_object", "paper-subject")));
        assertEquals(List.of("understory:shared"), ids(index.ofTypeAndNoSubject("understory:the_understory", "salvage_object")));
        assertEquals(List.of("understory:chest"), ids(index.ofType("understory:the_understory", "loot_chest")));
    }

    @Test
    void chunkLookupUsesFloorDivisionForNegativeCoordinates() {
        PlacementIndex index = PlacementIndex.build(placements(), Map.of());

        assertEquals(List.of("understory:paper"), ids(index.inChunk("understory:the_understory", -1, 0)));
        assertEquals(List.of("understory:chest"), ids(index.inChunk("understory:the_understory", -2, -2)));
        assertEquals(List.of(), ids(index.inChunk("understory:the_understory", 0, 0)));
    }

    @Test
    void horizontalAreaIncludesEveryChunkCrossedByTheBounds() {
        PlacementIndex index = PlacementIndex.build(placements(), Map.of());

        assertEquals(List.of("understory:chest", "understory:paper"),
                ids(index.inAreaHorizontally("understory:the_understory", -20, -20, 15, 15)));
        assertEquals(List.of("understory:chest"), ids(index.nearHorizontally("understory:the_understory", -17, -17, 0)));
    }

    @Test
    void dimensionKeysDoNotLeakAcrossDimensions() {
        Map<ResourceLocation, PlacementDefinition> input = placements();
        input.put(ResourceLocation.parse("understory:overworld_paper"), placementAt(
                "minecraft:overworld", -1, 64, 3, "salvage_object", "minecraft:paper", Optional.of("paper-subject")));
        PlacementIndex index = PlacementIndex.build(input, Map.of());

        assertEquals(List.of("understory:overworld_paper"), ids(index.inChunk("minecraft:overworld", -1, 0)));
        assertEquals(List.of("understory:paper"), ids(index.inChunk("understory:the_understory", -1, 0)));
        assertEquals(List.of("understory:overworld_paper"), ids(index.ofTypeAndSubject("minecraft:overworld", "salvage_object", "paper-subject")));
    }

    @Test
    void invalidHorizontalInputFailsBeforeScanning() {
        PlacementIndex index = PlacementIndex.build(placements(), Map.of());

        assertThrows(IllegalArgumentException.class, () -> index.inAreaHorizontally("understory:the_understory", 2, 0, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> index.nearHorizontally("understory:the_understory", 0, 0, -1));
    }

    @Test
    void lookupListsAreImmutableAndIndependentOfInputMutation() {
        Map<ResourceLocation, PlacementDefinition> mutable = placements();
        PlacementIndex index = PlacementIndex.build(mutable, Map.of());
        mutable.clear();

        List<PlacementIndex.IndexedPlacement> paperChunk = index.inChunk("understory:the_understory", -1, 0);
        assertEquals(List.of("understory:paper"), ids(paperChunk));
        assertThrows(UnsupportedOperationException.class, () -> paperChunk.add(paperChunk.getFirst()));
    }

    @Test
    void unresolvedPlacementFailsFast() {
        Map<ResourceLocation, PlacementDefinition> input = new HashMap<>();
        input.put(ResourceLocation.parse("understory:broken"), PlacementPositionsTest.placement(Optional.empty(), Optional.empty()));

        assertThrows(IllegalStateException.class, () -> PlacementIndex.build(input, Map.of()));
    }

    private static Map<ResourceLocation, PlacementDefinition> placements() {
        Map<ResourceLocation, PlacementDefinition> result = new HashMap<>();
        result.put(ResourceLocation.parse("understory:paper"), placementAt("understory:the_understory", -1, 64, 3, "salvage_object", "minecraft:paper", Optional.of("paper-subject")));
        result.put(ResourceLocation.parse("understory:shared"), placementAt("understory:the_understory", 31, 64, 3, "salvage_object", "minecraft:book", Optional.empty()));
        result.put(ResourceLocation.parse("understory:chest"), placementAt("understory:the_understory", -17, 64, -17, "loot_chest", "minecraft:chest", Optional.empty()));
        return result;
    }

    private static PlacementDefinition placementAt(String dimension, int x, int y, int z, String type, String itemId, Optional<String> subject) {
        return new PlacementDefinition(
                type,
                dimension,
                Optional.of(new Position(x, y, z)),
                Optional.empty(),
                itemId,
                "world_unique",
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                "",
                "",
                "",
                "",
                Optional.empty(),
                subject,
                "normal",
                Optional.empty(),
                false,
                "chapter01",
                Optional.empty(),
                false);
    }

    private static List<String> ids(List<PlacementIndex.IndexedPlacement> placements) {
        return placements.stream().map(value -> value.id().toString()).sorted().toList();
    }
}
