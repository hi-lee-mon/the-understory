package com.understory.content;

import com.understory.content.ContentDefinitions.PlacementAnchor;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlacementPositionsTest {
    @Test
    void directPositionWinsAsTheOnlyCoordinateSource() {
        Position position = new Position(12, 64, -30);

        Optional<Position> resolved = PlacementPositions.resolve(placement(Optional.of(position), Optional.empty()), Map.of());

        assertEquals(Optional.of(position), resolved);
    }

    @Test
    void anchorPositionIsResolvedWithOffset() {
        PlacementDefinition placement = placement(
                Optional.empty(),
                Optional.of(new PlacementAnchor("understory:test_reef", "dock", new Position(3, 2, -4))));

        Optional<Position> resolved = PlacementPositions.resolve(placement, reefs());

        assertEquals(Optional.of(new Position(103, 66, 196)), resolved);
    }

    @Test
    void bothOrNeitherCoordinateSourceIsRejected() {
        Position position = new Position(1, 2, 3);
        Optional<PlacementAnchor> anchor = Optional.of(new PlacementAnchor("understory:test_reef", "dock", new Position(0, 0, 0)));

        assertTrue(PlacementPositions.resolve(placement(Optional.of(position), anchor), reefs()).isEmpty());
        assertTrue(PlacementPositions.resolve(placement(Optional.empty(), Optional.empty()), reefs()).isEmpty());
    }

    @Test
    void unknownReefOrAnchorIsEmpty() {
        PlacementDefinition unknownReef = placement(
                Optional.empty(),
                Optional.of(new PlacementAnchor("understory:missing", "dock", new Position(0, 0, 0))));
        PlacementDefinition unknownAnchor = placement(
                Optional.empty(),
                Optional.of(new PlacementAnchor("understory:test_reef", "missing", new Position(0, 0, 0))));

        assertTrue(PlacementPositions.resolve(unknownReef, reefs()).isEmpty());
        assertTrue(PlacementPositions.resolve(unknownAnchor, reefs()).isEmpty());
    }

    static PlacementDefinition placement(Optional<Position> position, Optional<PlacementAnchor> anchor) {
        return new PlacementDefinition(
                "salvage_object",
                "understory:the_understory",
                position,
                anchor,
                "minecraft:paper",
                "world_unique",
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                "",
                "",
                "",
                "",
                Optional.empty(),
                Optional.empty(),
                "normal",
                Optional.empty(),
                false,
                "chapter01",
                Optional.empty(),
                false);
    }

    static Map<ResourceLocation, ReefLayoutDefinition> reefs() {
        LayoutAnchor dock = new LayoutAnchor("dock", "structure", 1, new Position(100, 64, 200), "small");
        ReefLayoutDefinition reef = new ReefLayoutDefinition(
                "chapter01",
                "test",
                "generated",
                new Position(0, 64, 0),
                "small",
                List.of(dock),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null);
        return Map.of(ResourceLocation.parse("understory:test_reef"), reef);
    }
}
