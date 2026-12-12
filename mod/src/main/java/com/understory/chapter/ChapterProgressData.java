package com.understory.chapter;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** VS-26：章結末・救出・村変化の共有正本と、淀み指標の登録値を持つ最小レジストリ。 */
public class ChapterProgressData extends SavedData {
    public static final int CURRENT_SCHEMA_VERSION = 2;
    public static final String DATA_NAME = "understory_chapter_progress";

    public enum EndingChoice {
        NONE,
        FULL_MOON,
        NEW_MOON;

        public static EndingChoice byName(String name) {
            for (EndingChoice choice : values()) {
                if (choice.name().equalsIgnoreCase(name)) {
                    return choice;
                }
            }
            return NONE;
        }

        public String id() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** 章ごとの共有結果。個人の関与（綴じた/見届けた）は別の個別層へ書く。 */
    public static class ChapterRecord {
        public EndingChoice ending = EndingChoice.NONE;
        public String binderUuid = "";
        public String binderName = "";
        public long boundAt = -1L;
        public long blackoutEndsAt = -1L;
        public int blackoutTicksRemaining;
        public boolean worldEffectsApplied;
        public boolean elderRescued;
        public boolean farmBuilt;
        public int farmSchemaVersion;
        public boolean villageLightAdded;
        public boolean lettersMoved;
        public boolean reportIssued;
        public boolean harvestSpawned;
        public boolean starlightsPlaced;
        public boolean forestLightsPlaced;
        public final LinkedHashSet<String> witnessNames = new LinkedHashSet<>();

        public boolean isBound() {
            return ending != EndingChoice.NONE;
        }
    }

    private int schemaVersion = CURRENT_SCHEMA_VERSION;
    private final Map<String, ChapterRecord> chapters = new LinkedHashMap<>();
    private final Map<String, Integer> stagnationIndexes = new LinkedHashMap<>();

    public ChapterProgressData() {
        // 第2〜4章はスライス外。正典の動的選択規則を検証するための登録値だけ先に持つ。
        stagnationIndexes.put("chapter02_unread_harbor", 12);
        stagnationIndexes.put("chapter03_unchosen_mine", 11);
        stagnationIndexes.put("chapter04_unsung_tower", 10);
    }

    public static ChapterProgressData create() {
        return new ChapterProgressData();
    }

    public static ChapterProgressData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(factory(), DATA_NAME);
    }

    public static ChapterProgressData load(CompoundTag tag, HolderLookup.Provider registries) {
        ChapterProgressData data = new ChapterProgressData();
        data.schemaVersion = tag.contains("schema_version") ? tag.getInt("schema_version") : 1;
        CompoundTag rows = tag.getCompound("chapters");
        for (String chapterId : rows.getAllKeys()) {
            ChapterRecord record = new ChapterRecord();
            CompoundTag row = rows.getCompound(chapterId);
            record.ending = EndingChoice.byName(row.getString("ending"));
            record.binderUuid = row.getString("binder_uuid");
            record.binderName = row.getString("binder_name");
            record.boundAt = row.contains("bound_at") ? row.getLong("bound_at") : -1L;
            record.blackoutEndsAt = row.contains("blackout_ends_at") ? row.getLong("blackout_ends_at") : -1L;
            record.blackoutTicksRemaining = row.getInt("blackout_ticks_remaining");
            record.worldEffectsApplied = row.getBoolean("world_effects_applied");
            record.elderRescued = row.getBoolean("elder_rescued");
            record.farmBuilt = row.getBoolean("farm_built");
            record.farmSchemaVersion = row.contains("farm_schema_version")
                    ? row.getInt("farm_schema_version")
                    : (record.farmBuilt ? 1 : 0);
            record.villageLightAdded = row.getBoolean("village_light_added");
            record.lettersMoved = row.getBoolean("letters_moved");
            record.reportIssued = row.getBoolean("report_issued");
            record.harvestSpawned = row.getBoolean("harvest_spawned");
            record.starlightsPlaced = row.getBoolean("starlights_placed");
            record.forestLightsPlaced = row.getBoolean("forest_lights_placed");
            ListTag witnesses = row.getList("witness_names", Tag.TAG_STRING);
            for (int i = 0; i < witnesses.size(); i++) {
                record.witnessNames.add(witnesses.getString(i));
            }
            data.chapters.put(chapterId, record);
        }
        CompoundTag stagnation = tag.getCompound("stagnation_indexes");
        for (String chapterId : stagnation.getAllKeys()) {
            data.stagnationIndexes.put(chapterId, stagnation.getInt(chapterId));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        schemaVersion = CURRENT_SCHEMA_VERSION;
        tag.putInt("schema_version", schemaVersion);
        CompoundTag rows = new CompoundTag();
        for (Map.Entry<String, ChapterRecord> entry : chapters.entrySet()) {
            ChapterRecord record = entry.getValue();
            CompoundTag row = new CompoundTag();
            row.putString("ending", record.ending.id());
            row.putString("binder_uuid", record.binderUuid);
            row.putString("binder_name", record.binderName);
            row.putLong("bound_at", record.boundAt);
            row.putLong("blackout_ends_at", record.blackoutEndsAt);
            row.putInt("blackout_ticks_remaining", record.blackoutTicksRemaining);
            row.putBoolean("world_effects_applied", record.worldEffectsApplied);
            row.putBoolean("elder_rescued", record.elderRescued);
            row.putBoolean("farm_built", record.farmBuilt);
            row.putInt("farm_schema_version", record.farmSchemaVersion);
            row.putBoolean("village_light_added", record.villageLightAdded);
            row.putBoolean("letters_moved", record.lettersMoved);
            row.putBoolean("report_issued", record.reportIssued);
            row.putBoolean("harvest_spawned", record.harvestSpawned);
            row.putBoolean("starlights_placed", record.starlightsPlaced);
            row.putBoolean("forest_lights_placed", record.forestLightsPlaced);
            ListTag witnesses = new ListTag();
            for (String witness : record.witnessNames) {
                witnesses.add(StringTag.valueOf(witness));
            }
            row.put("witness_names", witnesses);
            rows.put(entry.getKey(), row);
        }
        tag.put("chapters", rows);
        CompoundTag stagnation = new CompoundTag();
        for (Map.Entry<String, Integer> entry : stagnationIndexes.entrySet()) {
            stagnation.putInt(entry.getKey(), entry.getValue());
        }
        tag.put("stagnation_indexes", stagnation);
        return tag;
    }

    public ChapterRecord chapter(String chapterId) {
        boolean created = !chapters.containsKey(chapterId);
        ChapterRecord record = chapters.computeIfAbsent(chapterId, unused -> new ChapterRecord());
        if (created) {
            setDirty();
        }
        return record;
    }

    public void markDirty() {
        setDirty();
    }

    public Map<String, Integer> stagnationIndexes() {
        return Collections.unmodifiableMap(stagnationIndexes);
    }

    public int stagnationIndex(String chapterId) {
        return stagnationIndexes.getOrDefault(chapterId, 0);
    }

    public void stagnationIndex(String chapterId, int value) {
        if (stagnationIndexes.getOrDefault(chapterId, -1) != value) {
            stagnationIndexes.put(chapterId, value);
            setDirty();
        }
    }

    /** N-ECO-901：最大の淀み。同値は章番号昇順＝登録順で決める。 */
    public String mostStagnantChapter() {
        String best = "";
        int bestValue = 0;
        for (Map.Entry<String, Integer> entry : stagnationIndexes.entrySet()) {
            if (entry.getValue() > bestValue) {
                best = entry.getKey();
                bestValue = entry.getValue();
            }
        }
        return best;
    }

    public void restoreFrom(CompoundTag tag, HolderLookup.Provider registries) {
        ChapterProgressData snapshot = load(tag, registries);
        schemaVersion = snapshot.schemaVersion;
        chapters.clear();
        chapters.putAll(snapshot.chapters);
        stagnationIndexes.clear();
        stagnationIndexes.putAll(snapshot.stagnationIndexes);
        setDirty();
    }

    public static Factory<ChapterProgressData> factory() {
        return new Factory<>(ChapterProgressData::create, ChapterProgressData::load);
    }
}
