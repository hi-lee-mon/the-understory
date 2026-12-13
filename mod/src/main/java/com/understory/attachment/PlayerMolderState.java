package com.understory.attachment;

import com.understory.save.NbtAttachmentSerializer;
import com.understory.save.SaveSchemaSupport;
import com.understory.save.UnknownTagFields;
import net.minecraft.nbt.CompoundTag;

import java.util.Set;

/** S2-02：没腐度経済の時計と閾値表示状態。数値正本は PlayerDiscards。 */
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
        boolean chapter01Recovered,
        UnknownTagFields unknownFields) {
    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final PlayerMolderState EMPTY = new PlayerMolderState(
            CURRENT_SCHEMA_VERSION, false, 0L, 0, 0, 0, 0, 0, "", false, UnknownTagFields.empty());
    public static final NbtAttachmentSerializer<PlayerMolderState> SERIALIZER = new NbtAttachmentSerializer<>(
            (tag, provider) -> fromTag(tag),
            (value, provider) -> value.toTag());

    private static final Set<String> KNOWN_KEYS = Set.of(
            "schema_version", "has_visited_country", "last_visit_ms", "absence_added",
            "village_stay_ticks", "village_stay_recovered", "item_molder_progress",
            "item_molder_cycles", "last_stage", "chapter01_recovered");

    public PlayerMolderState {
        lastStage = lastStage == null ? "" : lastStage;
        unknownFields = unknownFields == null ? UnknownTagFields.empty() : unknownFields;
    }

    public static PlayerMolderState fromTag(CompoundTag tag) {
        SaveSchemaSupport.VersionRead version = SaveSchemaSupport.readVersion(tag, "player_molder", CURRENT_SCHEMA_VERSION);
        return new PlayerMolderState(
                version.storedVersion(),
                tag.getBoolean("has_visited_country"),
                tag.getLong("last_visit_ms"),
                tag.getInt("absence_added"),
                tag.getInt("village_stay_ticks"),
                tag.getInt("village_stay_recovered"),
                tag.getInt("item_molder_progress"),
                tag.getInt("item_molder_cycles"),
                tag.getString("last_stage"),
                tag.getBoolean("chapter01_recovered"),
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
        if (chapter01Recovered) {
            tag.putBoolean("chapter01_recovered", true);
        }
        unknownFields.mergeInto(tag);
        return tag;
    }

    public PlayerMolderState withLastStage(String value) {
        return copy(hasVisitedCountry, lastVisitMs, absenceAdded, villageStayTicks, villageStayRecovered,
                itemMolderProgress, itemMolderCycles, value, chapter01Recovered);
    }

    public PlayerMolderState withChapter01Recovered() {
        return copy(hasVisitedCountry, lastVisitMs, absenceAdded, villageStayTicks, villageStayRecovered,
                itemMolderProgress, itemMolderCycles, lastStage, true);
    }

    public PlayerMolderState withCountryVisit(long nowMs) {
        return copy(true, nowMs, 0, villageStayTicks, villageStayRecovered,
                itemMolderProgress, itemMolderCycles, lastStage, chapter01Recovered);
    }

    public PlayerMolderState withAbsenceAdded(int value) {
        return copy(hasVisitedCountry, lastVisitMs, value, villageStayTicks, villageStayRecovered,
                itemMolderProgress, itemMolderCycles, lastStage, chapter01Recovered);
    }

    public PlayerMolderState withAbsenceClock(boolean visited, long visitMs, int absence) {
        return copy(visited, visitMs, absence, villageStayTicks, villageStayRecovered,
                itemMolderProgress, itemMolderCycles, lastStage, chapter01Recovered);
    }

    public PlayerMolderState withVillageStay(int stayTicks, int recovered) {
        return copy(hasVisitedCountry, lastVisitMs, absenceAdded, stayTicks, recovered,
                itemMolderProgress, itemMolderCycles, lastStage, chapter01Recovered);
    }

    public PlayerMolderState withItemMolderProgress(int value) {
        return copy(hasVisitedCountry, lastVisitMs, absenceAdded, villageStayTicks, villageStayRecovered,
                value, itemMolderCycles, lastStage, chapter01Recovered);
    }

    public PlayerMolderState withItemMolderCycles(int value) {
        return copy(hasVisitedCountry, lastVisitMs, absenceAdded, villageStayTicks, villageStayRecovered,
                itemMolderProgress, value, lastStage, chapter01Recovered);
    }

    private PlayerMolderState copy(boolean visited, long visitMs, int absence, int stay, int recovered,
                                   int progress, int cycles, String stage, boolean chapterRecovered) {
        return new PlayerMolderState(schemaVersion, visited, visitMs, absence, stay, recovered,
                progress, cycles, stage, chapterRecovered, unknownFields);
    }
}
