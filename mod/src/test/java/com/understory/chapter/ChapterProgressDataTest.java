package com.understory.chapter;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChapterProgressDataTest {
    @Test
    void legacyChapter01MigratesToCanonicalIdAndEffectStates() {
        CompoundTag root = new CompoundTag();
        root.putString("future_root_key", "keep-root");
        CompoundTag chapters = new CompoundTag();
        CompoundTag legacy = new CompoundTag();
        legacy.putString("ending", ChapterProgressData.ENDING_FULL_MOON);
        legacy.putString("binder_uuid", "binder");
        legacy.putBoolean("elder_rescued", true);
        legacy.putBoolean("farm_built", true);
        legacy.putInt("farm_schema_version", 1);
        legacy.putBoolean("village_light_added", true);
        legacy.putString("future_record_key", "keep-record");
        chapters.put("chapter01", legacy);
        root.put("chapters", chapters);
        root.put("stagnation_indexes", new CompoundTag());

        ChapterProgressData data = ChapterProgressData.load(root, null);

        assertEquals(ChapterProgressData.CURRENT_SCHEMA_VERSION, data.schemaVersion());
        assertTrue(data.isDirty());
        assertTrue(data.unknownFields().has("future_root_key"));
        ChapterProgressData.ChapterRecord record = data.existingChapter(ChapterProgressData.CHAPTER01_CANONICAL);
        assertNotNull(record);
        assertEquals(ChapterProgressData.ENDING_FULL_MOON, record.ending);
        assertEquals("binder", record.binderUuid);
        assertTrue(record.effectFlag("rescuer_move", "completed"));
        assertTrue(record.effectFlag("farm_full", "built"));
        assertTrue(record.effectFlag("farm_full", "village_light_added"));
        assertEquals(1, record.effectInt("farm_full", "farm_schema_version"));
        assertTrue(record.unknownFields().has("future_record_key"));

        CompoundTag saved = data.save(new CompoundTag(), null);
        assertEquals(ChapterProgressData.CURRENT_SCHEMA_VERSION, saved.getInt("schema_version"));
        assertFalse(saved.contains("stagnation_indexes"));
        assertEquals("keep-root", saved.getString("future_root_key"));
        CompoundTag savedRows = saved.getCompound("chapters");
        assertFalse(savedRows.contains("chapter01"));
        assertTrue(savedRows.contains(ChapterProgressData.CHAPTER01_CANONICAL));
        CompoundTag savedRow = savedRows.getCompound(ChapterProgressData.CHAPTER01_CANONICAL);
        assertEquals("keep-record", savedRow.getString("future_record_key"));
        assertTrue(savedRow.getCompound("effect_states").getCompound("rescuer_move").getBoolean("completed"));
    }

    @Test
    void canonicalAndLegacyRowsMergeWithoutRegressingProgress() {
        CompoundTag root = new CompoundTag();
        CompoundTag chapters = new CompoundTag();
        CompoundTag canonical = new CompoundTag();
        canonical.putString("ending", ChapterProgressData.ENDING_FULL_MOON);
        canonical.putLong("screen_generation", 5L);
        canonical.put("witness_names", stringList("canonical-witness"));
        CompoundTag legacy = new CompoundTag();
        legacy.putString("ending", ChapterProgressData.ENDING_NEW_MOON);
        legacy.putLong("screen_generation", 2L);
        legacy.putBoolean("world_effects_applied", true);
        legacy.putBoolean("elder_rescued", true);
        legacy.put("witness_names", stringList("legacy-witness"));
        chapters.put(ChapterProgressData.CHAPTER01_CANONICAL, canonical);
        chapters.put("chapter01", legacy);
        root.put("chapters", chapters);
        root.putInt("schema_version", ChapterProgressData.CURRENT_SCHEMA_VERSION);

        ChapterProgressData data = ChapterProgressData.load(root, null);
        ChapterProgressData.ChapterRecord record = data.existingChapter(ChapterProgressData.CHAPTER01_CANONICAL);

        assertNotNull(record);
        assertEquals(ChapterProgressData.ENDING_FULL_MOON, record.ending);
        assertEquals(5L, record.screenGeneration);
        assertTrue(record.worldEffectsApplied);
        assertTrue(record.effectFlag("rescuer_move", "completed"));
        assertTrue(record.witnessNames.contains("canonical-witness"));
        assertTrue(record.witnessNames.contains("legacy-witness"));
    }

    @Test
    void legacyNoneEndingIsNormalizedToUnbound() {
        CompoundTag root = new CompoundTag();
        CompoundTag chapters = new CompoundTag();
        CompoundTag row = new CompoundTag();
        row.putString("ending", "none");
        chapters.put(ChapterProgressData.CHAPTER01_CANONICAL, row);
        root.put("chapters", chapters);

        ChapterProgressData data = ChapterProgressData.load(root, null);
        ChapterProgressData.ChapterRecord record = data.existingChapter(ChapterProgressData.CHAPTER01_CANONICAL);

        assertNotNull(record);
        assertEquals("", record.ending);
        assertFalse(record.isBound());
    }

    @Test
    void malformedEffectStateIsPreservedInsteadOfBeingCanonicalizedAway() {
        CompoundTag root = new CompoundTag();
        CompoundTag chapters = new CompoundTag();
        CompoundTag row = new CompoundTag();
        CompoundTag effectStates = new CompoundTag();
        effectStates.put("broken_effect", IntTag.valueOf(7));
        row.put("effect_states", effectStates);
        chapters.put(ChapterProgressData.CHAPTER01_CANONICAL, row);
        root.put("chapters", chapters);
        root.putInt("schema_version", ChapterProgressData.CURRENT_SCHEMA_VERSION);

        ChapterProgressData data = ChapterProgressData.load(root, null);
        CompoundTag saved = data.save(new CompoundTag(), null);
        CompoundTag savedRow = saved.getCompound("chapters").getCompound(ChapterProgressData.CHAPTER01_CANONICAL);

        assertEquals(7, savedRow.getCompound("malformed_effect_states").getInt("broken_effect"));
        assertFalse(savedRow.getCompound("effect_states").contains("broken_effect"));
    }

    private static ListTag stringList(String value) {
        ListTag list = new ListTag();
        list.add(StringTag.valueOf(value));
        return list;
    }
}
