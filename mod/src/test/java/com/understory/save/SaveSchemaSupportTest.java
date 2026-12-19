package com.understory.save;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.StringTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SaveSchemaSupportTest {
    @Test
    void missingVersionIsReadAsUnversionedV1() {
        SaveSchemaSupport.VersionRead read = SaveSchemaSupport.readVersion(new CompoundTag(), "test", 3);

        assertEquals(1, read.readVersion());
        assertEquals(1, read.storedVersion());
        assertFalse(read.malformed());
    }

    @Test
    void futureVersionIsReadWithCurrentFieldsButStoredVersionIsPreserved() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("schema_version", 99);

        SaveSchemaSupport.VersionRead read = SaveSchemaSupport.readVersion(tag, "test-future", 3);

        assertEquals(3, read.readVersion());
        assertEquals(99, read.storedVersion());
        assertFalse(read.malformed());
    }

    @Test
    void malformedVersionFallsBackToV1AndIsMarkedForRepair() {
        CompoundTag tag = new CompoundTag();
        tag.put("schema_version", StringTag.valueOf("not-a-number"));

        SaveSchemaSupport.VersionRead read = SaveSchemaSupport.readVersion(tag, "test-malformed", 3);

        assertEquals(1, read.readVersion());
        assertEquals(1, read.storedVersion());
        assertTrue(read.malformed());
    }

    @Test
    void nonPositiveVersionIsMalformedRatherThanSkippingMigration() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("schema_version", 0);

        SaveSchemaSupport.VersionRead read = SaveSchemaSupport.readVersion(tag, "test-non-positive", 3);

        assertEquals(1, read.readVersion());
        assertEquals(1, read.storedVersion());
        assertTrue(read.malformed());
    }

    @Test
    void writeVersionStoresSchemaVersion() {
        CompoundTag tag = new CompoundTag();

        SaveSchemaSupport.writeVersion(tag, 3);

        assertEquals(3, tag.getInt("schema_version"));
    }
}
