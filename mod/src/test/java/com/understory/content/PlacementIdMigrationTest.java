package com.understory.content;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlacementIdMigrationTest {
    @Test
    void legacyProductionIdCanonicalizesAndCanonicalIdRoundTripsToLegacyGameplayKey() {
        String legacy = "understory:vs23_page1";
        String canonical = "understory:chapter01/moon_forest/page1";

        assertEquals(canonical, PlacementIdMigration.canonicalize(legacy));
        assertEquals(legacy, PlacementIdMigration.deterministicGameplayKey(canonical));
        assertTrue(PlacementIdMigration.isLegacyProductionId(legacy));
    }

    @Test
    void unrelatedAndCanonicalIdsAreNotRewrittenByCanonicalize() {
        assertEquals("understory:chapter01/village/archive_note", PlacementIdMigration.canonicalize("understory:chapter01/village/archive_note"));
        assertEquals("understory:test/vs16_fixture", PlacementIdMigration.canonicalize("understory:test/vs16_fixture"));
        assertFalse(PlacementIdMigration.isLegacyProductionId("understory:test/vs16_fixture"));
    }

    @Test
    void nullAndEmptyIdsHaveStableEmptyRepresentation() {
        assertEquals("", PlacementIdMigration.canonicalize(null));
        assertEquals("", PlacementIdMigration.canonicalize(""));
        assertEquals("", PlacementIdMigration.deterministicGameplayKey(null));
        assertEquals("", PlacementIdMigration.deterministicGameplayKey(""));
    }

    @Test
    void fixedMigrationTableHasOneToOneMappings() {
        Map<String, String> mappings = PlacementIdMigration.legacyToCanonicalMap();

        assertEquals(137, mappings.size());
        assertEquals(mappings.size(), new HashSet<>(mappings.values()).size());
        for (Map.Entry<String, String> entry : mappings.entrySet()) {
            assertEquals(entry.getValue(), PlacementIdMigration.canonicalize(entry.getKey()));
            assertEquals(entry.getKey(), PlacementIdMigration.deterministicGameplayKey(entry.getValue()));
        }
    }
}
