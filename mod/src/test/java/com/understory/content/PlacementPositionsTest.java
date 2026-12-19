package com.understory.content;

import com.understory.content.ContentDefinitions.PlacementAnchor;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.Position;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlacementPositionsTest {
    @Test
    void directPositionWinsAsTheOnlyCoordinateSource() {
        Position position = new Position(12, 64, -30);

        Optional<Position> resolved = PlacementPositions.resolve(PlacementTestFixtures.placement(Optional.of(position), Optional.empty()), Map.of());

        assertEquals(Optional.of(position), resolved);
    }

    @Test
    void anchorPositionIsResolvedWithOffset() {
        PlacementDefinition placement = PlacementTestFixtures.placement(
                Optional.empty(),
                Optional.of(new PlacementAnchor("understory:test_reef", "dock", new Position(3, 2, -4))));

        Optional<Position> resolved = PlacementPositions.resolve(placement, PlacementTestFixtures.reefs());

        assertEquals(Optional.of(new Position(103, 66, 196)), resolved);
    }

    @Test
    void bothOrNeitherCoordinateSourceIsRejected() {
        Position position = new Position(1, 2, 3);
        Optional<PlacementAnchor> anchor = Optional.of(new PlacementAnchor("understory:test_reef", "dock", new Position(0, 0, 0)));

        assertTrue(PlacementPositions.resolve(PlacementTestFixtures.placement(Optional.of(position), anchor), PlacementTestFixtures.reefs()).isEmpty());
        assertTrue(PlacementPositions.resolve(PlacementTestFixtures.placement(Optional.empty(), Optional.empty()), PlacementTestFixtures.reefs()).isEmpty());
    }

    @Test
    void unknownReefOrAnchorIsEmpty() {
        PlacementDefinition unknownReef = PlacementTestFixtures.placement(
                Optional.empty(),
                Optional.of(new PlacementAnchor("understory:missing", "dock", new Position(0, 0, 0))));
        PlacementDefinition unknownAnchor = PlacementTestFixtures.placement(
                Optional.empty(),
                Optional.of(new PlacementAnchor("understory:test_reef", "missing", new Position(0, 0, 0))));

        assertTrue(PlacementPositions.resolve(unknownReef, PlacementTestFixtures.reefs()).isEmpty());
        assertTrue(PlacementPositions.resolve(unknownAnchor, PlacementTestFixtures.reefs()).isEmpty());
    }

}
