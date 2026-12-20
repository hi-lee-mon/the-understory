package com.understory.foreign;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class ForeignDeterminismTest {
    @Test
    void hashKeepsExistingPlacementValuesStable() {
        assertEquals(8105663239701202304L, ForeignDeterminism.hash("edge", 3147572265840194426L));
        assertEquals(-3059768276858379144L, ForeignDeterminism.hash("foreign_worldgen_plan", 3147572265840194426L));
        assertEquals(8387884789470807252L, ForeignDeterminism.hash("abc", 0L));
    }

    @Test
    void hashChangesWithSaltAndRepeatsDeterministically() {
        assertNotEquals(
                ForeignDeterminism.hash("abc", 0L),
                ForeignDeterminism.hash("abc", 1L));
        assertEquals(
                ForeignDeterminism.hash("foreign_personal_00000000-0000-0000-0000-000000000000", 42L),
                ForeignDeterminism.hash("foreign_personal_00000000-0000-0000-0000-000000000000", 42L));
    }
}
