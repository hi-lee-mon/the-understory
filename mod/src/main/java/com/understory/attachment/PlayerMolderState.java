package com.understory.attachment;

import com.understory.chapter.ChapterProgressData;
import com.understory.save.NbtAttachmentSerializer;
import com.understory.save.SaveSchemaSupport;
import com.understory.save.UnknownTagFields;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/** S2-02/HG-0108b：没腐度経済の時計と閾値表示状態。章回復済みは章ID集合で持つ。 */
public record PlayerMolderState(
        int schemaVersion,
        boolean hasVisitedCountry,
        long lastVisitMs,
        int absenceAdded,
        int villageStayTicks,
        int villageStayRecovered,
        int itemMolderProgress,
        int itemMolderCycles,
        String lastStage,
        Set<String> recoveredChapterIds,
        UnknownTagFields unknownFields) {
    public static final int CURRENT_SCHEMA_VERSION = 2;
    public static final PlayerMolderState EMPTY = new PlayerMolderState(
            CURRENT_SCHEMA_VERSION, false, 0L, 0, 0, 0, 0, 0, "", Set.of(), UnknownTagFields.empty());
    public static final NbtAttachmentSerializer<PlayerMolderState> SERIALIZER = new NbtAttachmentSerializer<>(
            (tag, provider) -> fromTag(tag),
            (value, provider) -> value.toTag());

    private static final Set<String> KNOWN_KEYS = Set.of(
            "schema_version", "has_visited_country", "last_visit_ms", "absence_added",
            "village_stay_ticks", "village_stay_recovered", "item_molder_progress",
            "item_molder_cycles", "last_stage", "chapter01_recovered", "recovered_chapter_ids");

    public PlayerMolderState {
        lastStage = lastStage == null ? "" : lastStage;
        recoveredChapterIds = recoveredChapterIds == null || recoveredChapterIds.isEmpty()
                ? Set.of() : Collections.unmodifiableSet(new LinkedHashSet<>(recoveredChapterIds));
        unknownFields = unknownFields == null ? UnknownTagFields.empty() : unknownFields;
    }

    public static PlayerMolderState fromTag(CompoundTag tag) {
        SaveSchemaSupport.VersionRead version = SaveSchemaSupport.readVersion(tag, "player_molder", CURRENT_SCHEMA_VERSION);
        LinkedHashSet<String> recovered = new LinkedHashSet<>();
        ListTag recoveredRows = tag.getList("recovered_chapter_ids", Tag.TAG_STRING);
        for (int index = 0; index < recoveredRows.size(); index++) {
            recovered.add(ChapterProgressData.canonicalChapterId(recoveredRows.getString(index)));
        }
        if (tag.getBoolean("chapter01_recovered")) {
            recovered.add(ChapterProgressData.CHAPTER01_CANONICAL);
        }
        return new PlayerMolderState(
                Math.max(version.storedVersion(), CURRENT_SCHEMA_VERSION),
                tag.getBoolean("has_visited_country"),
                tag.getLong("last_visit_ms"),
                tag.getInt("absence_added"),
                tag.getInt("village_stay_ticks"),
                tag.getInt("village_stay_recovered"),
                tag.getInt("item_molder_progress"),
                tag.getInt("item_molder_cycles"),
                tag.getString("last_stage"),
                recovered,
                UnknownTagFields.capture(tag, KNOWN_KEYS));
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        SaveSchemaSupport.writeVersion(tag, schemaVersion);
        if (hasVisitedCountry) {
            tag.putBoolean("has_visited_country", true);
        }
        if (lastVisitMs != 0L) {
            tag.putLong("last_visit_ms", lastVisitMs);
        }
        if (absenceAdded != 0) {
            tag.putInt("absence_added", absenceAdded);
        }
        if (villageStayTicks != 0) {
            tag.putInt("village_stay_ticks", villageStayTicks);
        }
        if (villageStayRecovered != 0) {
            tag.putInt("village_stay_recovered", villageStayRecovered);
        }
        if (itemMolderProgress != 0) {
            tag.putInt("item_molder_progress", itemMolderProgress);
        }
        if (itemMolderCycles != 0) {
            tag.putInt("item_molder_cycles", itemMolderCycles);
        }
        if (!lastStage.isEmpty()) {
            tag.putString("last_stage", lastStage);
        }
        ListTag recoveredRows = new ListTag();
        for (String chapterId : recoveredChapterIds) {
            recoveredRows.add(StringTag.valueOf(chapterId));
        }
        tag.put("recovered_chapter_ids", recoveredRows);
        unknownFields.mergeInto(tag);
        return tag;
    }

    public boolean chapterRecovered(String chapterId) {
        return recoveredChapterIds.contains(ChapterProgressData.canonicalChapterId(chapterId));
    }

    public PlayerMolderState withChapterRecovered(String chapterId) {
        LinkedHashSet<String> updated = new LinkedHashSet<>(recoveredChapterIds);
        updated.add(ChapterProgressData.canonicalChapterId(chapterId));
        return copy(hasVisitedCountry, lastVisitMs, absenceAdded, villageStayTicks, villageStayRecovered,
                itemMolderProgress, itemMolderCycles, lastStage, updated);
    }

    public PlayerMolderState withLastStage(String value) {
        return copy(hasVisitedCountry, lastVisitMs, absenceAdded, villageStayTicks, villageStayRecovered,
                itemMolderProgress, itemMolderCycles, value, recoveredChapterIds);
    }

    public PlayerMolderState withCountryVisit(long nowMs) {
        return copy(true, nowMs, 0, villageStayTicks, villageStayRecovered,
                itemMolderProgress, itemMolderCycles, lastStage, recoveredChapterIds);
    }

    public PlayerMolderState withAbsenceAdded(int value) {
        return copy(hasVisitedCountry, lastVisitMs, value, villageStayTicks, villageStayRecovered,
                itemMolderProgress, itemMolderCycles, lastStage, recoveredChapterIds);
    }

    public PlayerMolderState withAbsenceClock(boolean visited, long visitMs, int absence) {
        return copy(visited, visitMs, absence, villageStayTicks, villageStayRecovered,
                itemMolderProgress, itemMolderCycles, lastStage, recoveredChapterIds);
    }

    public PlayerMolderState withVillageStay(int stayTicks, int recovered) {
        return copy(hasVisitedCountry, lastVisitMs, absenceAdded, stayTicks, recovered,
                itemMolderProgress, itemMolderCycles, lastStage, recoveredChapterIds);
    }

    public PlayerMolderState withItemMolderProgress(int value) {
        return copy(hasVisitedCountry, lastVisitMs, absenceAdded, villageStayTicks, villageStayRecovered,
                value, itemMolderCycles, lastStage, recoveredChapterIds);
    }

    public PlayerMolderState withItemMolderCycles(int value) {
        return copy(hasVisitedCountry, lastVisitMs, absenceAdded, villageStayTicks, villageStayRecovered,
                itemMolderProgress, value, lastStage, recoveredChapterIds);
    }

    private PlayerMolderState copy(boolean visited, long visitMs, int absence, int stay, int recovered,
                                   int progress, int cycles, String stage, Set<String> recoveredChapters) {
        return new PlayerMolderState(schemaVersion, visited, visitMs, absence, stay, recovered,
                progress, cycles, stage, recoveredChapters, unknownFields);
    }
}
