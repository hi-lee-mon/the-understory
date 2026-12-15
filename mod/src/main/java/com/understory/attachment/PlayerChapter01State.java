package com.understory.attachment;

import com.understory.TheUnderstory;
import com.understory.content.PlacementIdMigration;
import com.understory.save.NbtAttachmentSerializer;
import com.understory.save.SaveSchemaSupport;
import com.understory.save.UnknownTagFields;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** HG-0108b以前の第1章個人進行。旧world読込とPlayerChapterStatesへのmigrationだけに使うlegacy attachment。 */
public record PlayerChapter01State(
        int schemaVersion,
        boolean blankFinalPageReceived,
        boolean blankFinalPageOverflowDropped,
        boolean endingScreenAutoOpened,
        String chapter01EndingRole,
        String chapter01Ending,
        boolean chapter01RecordWritten,
        String chapterRegistryChapter01,
        Map<String, Integer> stagnationIndexes,
        String forecastTarget,
        boolean forecastHarborWritten,
        String forecastHarborLine,
        boolean farmRevealSeen,
        Map<String, ChestRecord> chests,
        UnknownTagFields unknownFields) {
    public static final int CURRENT_SCHEMA_VERSION = 2;
    public static final PlayerChapter01State EMPTY = new PlayerChapter01State(
            CURRENT_SCHEMA_VERSION, false, false, false, "", "", false, "",
            Map.of(), "", false, "", false, Map.of(), UnknownTagFields.empty());
    public static final NbtAttachmentSerializer<PlayerChapter01State> SERIALIZER = new NbtAttachmentSerializer<>(
            (tag, provider) -> fromTag(tag),
            (value, provider) -> value.toTag());

    private static final Set<String> FIXED_KEYS = Set.of(
            "schema_version",
            "blank_final_page_received", "blank_final_page_overflow_dropped", "ending_screen_auto_opened",
            "chapter01_ending_role", "chapter01_ending", "chapter01_record_written", "chapter_registry_chapter01",
            "forecast_target", "forecast_harbor_written", "forecast_harbor_line", "farm_reveal_seen");

    public record ChestRecord(boolean opened, String firstItem) {
        public ChestRecord {
            firstItem = firstItem == null ? "" : firstItem;
        }

        public ChestRecord openedWith(String first) {
            return new ChestRecord(true, first == null ? "" : first);
        }
    }

    public PlayerChapter01State {
        chapter01EndingRole = chapter01EndingRole == null ? "" : chapter01EndingRole;
        chapter01Ending = chapter01Ending == null ? "" : chapter01Ending;
        chapterRegistryChapter01 = chapterRegistryChapter01 == null ? "" : chapterRegistryChapter01;
        forecastTarget = forecastTarget == null ? "" : forecastTarget;
        forecastHarborLine = forecastHarborLine == null ? "" : forecastHarborLine;
        stagnationIndexes = immutableCopy(stagnationIndexes);
        chests = immutableCopy(chests);
        unknownFields = unknownFields == null ? UnknownTagFields.empty() : unknownFields;
    }

    public static PlayerChapter01State fromTag(CompoundTag tag) {
        SaveSchemaSupport.VersionRead version = SaveSchemaSupport.readVersion(tag, "player_chapter01", CURRENT_SCHEMA_VERSION);
        Set<String> claimed = new HashSet<>(FIXED_KEYS);
        Map<String, Integer> stagnation = new LinkedHashMap<>();
        Map<String, Boolean> chestOpened = new LinkedHashMap<>();
        Map<String, String> chestFirst = new LinkedHashMap<>();
        for (String key : tag.getAllKeys()) {
            if (key.startsWith("stagnation_") && tag.getTagType(key) == Tag.TAG_INT) {
                stagnation.put(key.substring("stagnation_".length()), tag.getInt(key));
                claimed.add(key);
                continue;
            }
            if (!key.startsWith("chest:")) {
                continue;
            }
            // byteの `chest:...:first` はpath=firstの宝箱本体の開封flagになりうるため、報酬keyはstringだけへ限定する。
            if (key.endsWith(":first") && tag.getTagType(key) == Tag.TAG_STRING) {
                String chestId = key.substring("chest:".length(), key.length() - ":first".length());
                chestFirst.put(chestId, tag.getString(key));
                claimed.add(key);
                continue;
            }
            if (tag.getTagType(key) == Tag.TAG_BYTE) {
                String chestId = key.substring("chest:".length());
                chestOpened.put(chestId, tag.getBoolean(key));
                claimed.add(key);
            }
        }
        Map<String, ChestRecord> chests = migrateChestRecords(chestOpened, chestFirst);
        int schemaVersion = Math.max(version.storedVersion(), CURRENT_SCHEMA_VERSION);
        return new PlayerChapter01State(
                schemaVersion,
                tag.getBoolean("blank_final_page_received"),
                tag.getBoolean("blank_final_page_overflow_dropped"),
                tag.getBoolean("ending_screen_auto_opened"),
                tag.getString("chapter01_ending_role"),
                tag.getString("chapter01_ending"),
                tag.getBoolean("chapter01_record_written"),
                tag.getString("chapter_registry_chapter01"),
                stagnation,
                tag.getString("forecast_target"),
                tag.getBoolean("forecast_harbor_written"),
                tag.getString("forecast_harbor_line"),
                tag.getBoolean("farm_reveal_seen"),
                chests,
                UnknownTagFields.capture(tag, claimed));
    }


    /** v2 migration：旧配置IDとcanonical rowが両方ある宝箱を1行へ畳む。開封はOR、初回報酬はcanonical側を優先する。 */
    private static Map<String, ChestRecord> migrateChestRecords(Map<String, Boolean> chestOpened, Map<String, String> chestFirst) {
        Map<String, ChestMigration> migrations = new LinkedHashMap<>();
        Set<String> rawIds = new LinkedHashSet<>();
        rawIds.addAll(chestOpened.keySet());
        rawIds.addAll(chestFirst.keySet());
        for (String rawId : rawIds) {
            String canonicalId = PlacementIdMigration.canonicalize(rawId);
            boolean canonicalSource = canonicalId.equals(rawId);
            ChestMigration migration = migrations.computeIfAbsent(canonicalId, unused -> new ChestMigration());
            migration.opened |= chestOpened.getOrDefault(rawId, false);
            String first = chestFirst.getOrDefault(rawId, "");
            if (first.isEmpty()) {
                continue;
            }
            if (!migration.firstItem.isEmpty() && !migration.firstItem.equals(first)) {
                TheUnderstory.LOGGER.warn("player_chapter01 chest migration merged different first items for {}: canonical row preferred", canonicalId);
            }
            if (migration.firstItem.isEmpty() || (canonicalSource && !migration.firstItemCanonical)) {
                migration.firstItem = first;
                migration.firstItemCanonical = canonicalSource;
            }
        }
        Map<String, ChestRecord> chests = new LinkedHashMap<>();
        for (Map.Entry<String, ChestMigration> entry : migrations.entrySet()) {
            chests.put(entry.getKey(), new ChestRecord(entry.getValue().opened, entry.getValue().firstItem));
        }
        return chests;
    }

    private static final class ChestMigration {
        private boolean opened;
        private String firstItem = "";
        private boolean firstItemCanonical;
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        SaveSchemaSupport.writeVersion(tag, schemaVersion);
        if (blankFinalPageReceived) {
            tag.putBoolean("blank_final_page_received", true);
        }
        if (blankFinalPageOverflowDropped) {
            tag.putBoolean("blank_final_page_overflow_dropped", true);
        }
        if (endingScreenAutoOpened) {
            tag.putBoolean("ending_screen_auto_opened", true);
        }
        if (!chapter01EndingRole.isEmpty()) {
            tag.putString("chapter01_ending_role", chapter01EndingRole);
        }
        if (!chapter01Ending.isEmpty()) {
            tag.putString("chapter01_ending", chapter01Ending);
        }
        if (chapter01RecordWritten) {
            tag.putBoolean("chapter01_record_written", true);
        }
        if (!chapterRegistryChapter01.isEmpty()) {
            tag.putString("chapter_registry_chapter01", chapterRegistryChapter01);
        }
        for (Map.Entry<String, Integer> entry : stagnationIndexes.entrySet()) {
            tag.putInt("stagnation_" + entry.getKey(), entry.getValue());
        }
        if (!forecastTarget.isEmpty()) {
            tag.putString("forecast_target", forecastTarget);
        }
        if (forecastHarborWritten) {
            tag.putBoolean("forecast_harbor_written", true);
        }
        if (!forecastHarborLine.isEmpty()) {
            tag.putString("forecast_harbor_line", forecastHarborLine);
        }
        if (farmRevealSeen) {
            tag.putBoolean("farm_reveal_seen", true);
        }
        for (Map.Entry<String, ChestRecord> entry : chests.entrySet()) {
            if (entry.getValue().opened()) {
                tag.putBoolean("chest:" + entry.getKey(), true);
            }
            if (!entry.getValue().firstItem().isEmpty()) {
                tag.putString("chest:" + entry.getKey() + ":first", entry.getValue().firstItem());
            }
        }
        unknownFields.mergeInto(tag);
        return tag;
    }

    public PlayerChapter01State withBlankFinalPage(boolean overflowDropped) {
        return copy(true, blankFinalPageOverflowDropped || overflowDropped,
                endingScreenAutoOpened, chapter01EndingRole, chapter01Ending, chapter01RecordWritten,
                chapterRegistryChapter01, stagnationIndexes, forecastTarget, forecastHarborWritten, forecastHarborLine,
                farmRevealSeen, chests);
    }

    public PlayerChapter01State withEndingScreenAutoOpened() {
        return copy(blankFinalPageReceived, blankFinalPageOverflowDropped, true,
                chapter01EndingRole, chapter01Ending, chapter01RecordWritten, chapterRegistryChapter01,
                stagnationIndexes, forecastTarget, forecastHarborWritten, forecastHarborLine, farmRevealSeen, chests);
    }

    public PlayerChapter01State withPersonalRecord(String role, String ending) {
        return copy(blankFinalPageReceived, blankFinalPageOverflowDropped, endingScreenAutoOpened,
                role, ending, true, chapterRegistryChapter01, stagnationIndexes,
                forecastTarget, forecastHarborWritten, forecastHarborLine, farmRevealSeen, chests);
    }

    public PlayerChapter01State withRegistry(String registryState, Map<String, Integer> stagnation, String target) {
        return copy(blankFinalPageReceived, blankFinalPageOverflowDropped, endingScreenAutoOpened,
                chapter01EndingRole, chapter01Ending, chapter01RecordWritten, registryState,
                stagnation, target, forecastHarborWritten, forecastHarborLine, farmRevealSeen, chests);
    }

    public PlayerChapter01State withForecastHarborWritten(String line) {
        return copy(blankFinalPageReceived, blankFinalPageOverflowDropped, endingScreenAutoOpened,
                chapter01EndingRole, chapter01Ending, chapter01RecordWritten, chapterRegistryChapter01,
                stagnationIndexes, forecastTarget, true, line, farmRevealSeen, chests);
    }

    public PlayerChapter01State withFarmRevealSeen() {
        return copy(blankFinalPageReceived, blankFinalPageOverflowDropped, endingScreenAutoOpened,
                chapter01EndingRole, chapter01Ending, chapter01RecordWritten, chapterRegistryChapter01,
                stagnationIndexes, forecastTarget, forecastHarborWritten, forecastHarborLine, true, chests);
    }

    public PlayerChapter01State withChestOpened(String chestId, String firstItem) {
        Map<String, ChestRecord> updated = new LinkedHashMap<>(chests);
        ChestRecord existing = updated.getOrDefault(chestId, new ChestRecord(false, ""));
        updated.put(chestId, existing.openedWith(firstItem));
        return copy(blankFinalPageReceived, blankFinalPageOverflowDropped, endingScreenAutoOpened,
                chapter01EndingRole, chapter01Ending, chapter01RecordWritten, chapterRegistryChapter01,
                stagnationIndexes, forecastTarget, forecastHarborWritten, forecastHarborLine, farmRevealSeen, updated);
    }

    public boolean chestOpened(String chestId) {
        ChestRecord record = chests.get(chestId);
        return record != null && record.opened();
    }

    private PlayerChapter01State copy(boolean finalPage, boolean overflow, boolean screenOpened,
                                      String role, String ending, boolean recordWritten, String registry,
                                      Map<String, Integer> stagnation, String target, boolean forecastWritten,
                                      String forecastLine, boolean farmSeen, Map<String, ChestRecord> chestMap) {
        return new PlayerChapter01State(schemaVersion, finalPage, overflow, screenOpened, role, ending,
                recordWritten, registry, stagnation, target, forecastWritten, forecastLine, farmSeen, chestMap, unknownFields);
    }

    private static <T> Map<String, T> immutableCopy(Map<String, T> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(source));
    }
}
