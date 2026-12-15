package com.understory.chapter;

import com.understory.save.UnknownTagFields;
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

/** HG-0108b：章結末の共有正本。章固有effectの状態はeffect state mapへ寄せる。 */
public class ChapterProgressData extends SavedData {
    public static final int CURRENT_SCHEMA_VERSION = 3;
    public static final String DATA_NAME = "understory_chapter_progress";
    public static final String ENDING_FULL_MOON = "full_moon";
    public static final String ENDING_NEW_MOON = "new_moon";

    private static final String LEGACY_CHAPTER01 = "chapter01";
    public static final String CHAPTER01_CANONICAL = "chapter01_moon_forest";

    private static final Set<String> ROOT_KEYS = Set.of("schema_version", "chapters", "stagnation_indexes");
    private static final Set<String> RECORD_KEYS = Set.of(
            "ending", "binder_uuid", "binder_name", "bound_at", "blackout_ends_at",
            "blackout_ticks_remaining", "world_effects_applied", "witness_names", "effect_states",
            "malformed_effect_states", "elder_rescued", "farm_built", "farm_schema_version",
            "village_light_added", "letters_moved", "report_issued", "harvest_spawned",
            "starlights_placed", "forest_lights_placed", "screen_generation");

    /** 章ごとの共有結果。個人の関与（綴じた/見届けた）は別の個別層へ書く。 */
    public static class ChapterRecord {
        public String ending = "";
        public String binderUuid = "";
        public String binderName = "";
        public long boundAt = -1L;
        public long blackoutEndsAt = -1L;
        public int blackoutTicksRemaining;
        public boolean worldEffectsApplied;
        /** HG-0108c：綴じ確定のたびに進む画面世代。古い画面からの選択をserverが拒否するためのtoken。 */
        public long screenGeneration;
        public final LinkedHashSet<String> witnessNames = new LinkedHashSet<>();
        private final LinkedHashMap<String, CompoundTag> effectStates = new LinkedHashMap<>();
        private final CompoundTag malformedEffectStates = new CompoundTag();
        private UnknownTagFields unknownFields = UnknownTagFields.empty();

        public boolean isBound() {
            return !ending.isEmpty();
        }

        public CompoundTag effectState(String effectId) {
            CompoundTag state = effectStates.get(effectId);
            return state == null ? new CompoundTag() : state.copy();
        }

        /** effect stateを更新するときだけ使う。読み出し専用では新規entryを作らない。 */
        public CompoundTag effectStateForWrite(String effectId) {
            return effectStates.computeIfAbsent(effectId, unused -> new CompoundTag());
        }

        public boolean effectFlag(String effectId, String key) {
            CompoundTag state = effectStates.get(effectId);
            return state != null && state.getBoolean(key);
        }

        public void setEffectFlag(String effectId, String key, boolean value) {
            CompoundTag state = effectStateForWrite(effectId);
            if (value || state.contains(key)) {
                state.putBoolean(key, value);
            }
        }

        public int effectInt(String effectId, String key) {
            CompoundTag state = effectStates.get(effectId);
            return state == null ? 0 : state.getInt(key);
        }

        public void setEffectInt(String effectId, String key, int value) {
            effectStateForWrite(effectId).putInt(key, value);
        }

        /** 検証やmigration補正でeffect state全体を確定値へ戻すときの入口。 */
        public void setEffectState(String effectId, CompoundTag state) {
            effectStates.put(effectId, state == null ? new CompoundTag() : state.copy());
        }

        public Map<String, CompoundTag> effectStatesView() {
            LinkedHashMap<String, CompoundTag> copy = new LinkedHashMap<>();
            for (Map.Entry<String, CompoundTag> entry : effectStates.entrySet()) {
                copy.put(entry.getKey(), entry.getValue().copy());
            }
            return Collections.unmodifiableMap(copy);
        }

        /** 検証が同じrecordを再利用するときだけ使う。実装上のeffect清算はc/dでtyped lifecycleへ移す。 */
        public void clearEffectStatesForTest() {
            effectStates.clear();
            for (String key : java.util.Set.copyOf(malformedEffectStates.getAllKeys())) {
                malformedEffectStates.remove(key);
            }
        }

        public UnknownTagFields unknownFields() {
            return unknownFields;
        }
    }

    private int schemaVersion = CURRENT_SCHEMA_VERSION;
    private final Map<String, ChapterRecord> chapters = new LinkedHashMap<>();
    private UnknownTagFields unknownFields = UnknownTagFields.empty();

    public ChapterProgressData() {
    }

    public static ChapterProgressData create() {
        return new ChapterProgressData();
    }

    public static ChapterProgressData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(factory(), DATA_NAME);
    }

    public static String canonicalChapterId(String chapterId) {
        return LEGACY_CHAPTER01.equals(chapterId) ? CHAPTER01_CANONICAL : chapterId;
    }

    public static ChapterProgressData load(CompoundTag tag, HolderLookup.Provider registries) {
        ChapterProgressData data = new ChapterProgressData();
        int loadedVersion = tag.contains("schema_version") ? tag.getInt("schema_version") : 1;
        data.schemaVersion = Math.max(loadedVersion, CURRENT_SCHEMA_VERSION);
        data.unknownFields = UnknownTagFields.capture(tag, ROOT_KEYS);
        boolean migrationNeeded = loadedVersion < CURRENT_SCHEMA_VERSION || tag.contains("stagnation_indexes");

        Map<String, ChapterRecord> rawRecords = new LinkedHashMap<>();
        CompoundTag rows = tag.getCompound("chapters");
        for (String chapterId : rows.getAllKeys()) {
            if (rows.get(chapterId) instanceof CompoundTag row) {
                migrationNeeded |= LEGACY_CHAPTER01.equals(chapterId) || usesLegacyRecordFields(row);
                rawRecords.put(chapterId, loadRecord(row));
            }
        }
        ChapterRecord canonicalChapter01 = rawRecords.remove(CHAPTER01_CANONICAL);
        ChapterRecord legacyChapter01 = rawRecords.remove(LEGACY_CHAPTER01);
        if (canonicalChapter01 != null) {
            if (legacyChapter01 != null) {
                mergeRecord(canonicalChapter01, legacyChapter01);
            }
            data.chapters.put(CHAPTER01_CANONICAL, canonicalChapter01);
        } else if (legacyChapter01 != null) {
            data.chapters.put(CHAPTER01_CANONICAL, legacyChapter01);
        }
        for (Map.Entry<String, ChapterRecord> entry : rawRecords.entrySet()) {
            data.chapters.put(canonicalChapterId(entry.getKey()), entry.getValue());
        }
        // stagnation_indexes はschema v3で正本から外す。旧値はmigrationで読み捨て、計算結果だけを使う。
        if (migrationNeeded) {
            data.setDirty();
        }
        return data;
    }

    private static boolean usesLegacyRecordFields(CompoundTag row) {
        if ("none".equals(row.getString("ending"))) {
            return true;
        }
        for (String key : new String[]{"elder_rescued", "farm_built", "farm_schema_version", "village_light_added",
                "letters_moved", "report_issued", "harvest_spawned", "starlights_placed", "forest_lights_placed"}) {
            if (row.contains(key)) {
                return true;
            }
        }
        return false;
    }

    private static ChapterRecord loadRecord(CompoundTag row) {
        ChapterRecord record = new ChapterRecord();
        record.ending = row.getString("ending");
        if ("none".equals(record.ending)) {
            record.ending = "";
        }
        record.binderUuid = row.getString("binder_uuid");
        record.binderName = row.getString("binder_name");
        record.boundAt = row.contains("bound_at") ? row.getLong("bound_at") : -1L;
        record.blackoutEndsAt = row.contains("blackout_ends_at") ? row.getLong("blackout_ends_at") : -1L;
        record.blackoutTicksRemaining = row.getInt("blackout_ticks_remaining");
        record.worldEffectsApplied = row.getBoolean("world_effects_applied");
        record.screenGeneration = row.getLong("screen_generation");
        ListTag witnesses = row.getList("witness_names", Tag.TAG_STRING);
        for (int i = 0; i < witnesses.size(); i++) {
            record.witnessNames.add(witnesses.getString(i));
        }

        CompoundTag effectStates = row.getCompound("effect_states");
        for (String effectId : effectStates.getAllKeys()) {
            if (effectStates.get(effectId) instanceof CompoundTag state) {
                record.effectStates.put(effectId, state.copy());
            } else if (effectStates.get(effectId) != null) {
                record.malformedEffectStates.put(effectId, effectStates.get(effectId).copy());
            }
        }
        CompoundTag malformed = row.getCompound("malformed_effect_states");
        for (String effectId : malformed.getAllKeys()) {
            if (malformed.get(effectId) != null) {
                record.malformedEffectStates.put(effectId, malformed.get(effectId).copy());
            }
        }
        migrateLegacyEffectFields(record, row);
        record.unknownFields = UnknownTagFields.capture(row, RECORD_KEYS);
        return record;
    }

    private static void migrateLegacyEffectFields(ChapterRecord record, CompoundTag row) {
        mergeBooleanEffect(record, row, "elder_rescued", "rescuer_move", "completed");
        mergeBooleanEffect(record, row, "letters_moved", "letters_move", "completed");
        mergeBooleanEffect(record, row, "report_issued", "village_report_first", "issued");
        mergeBooleanEffect(record, row, "harvest_spawned", "world_difference_full", "harvest_spawned");
        mergeBooleanEffect(record, row, "starlights_placed", "world_difference_new", "starlights_placed");
        mergeBooleanEffect(record, row, "forest_lights_placed", "world_difference_new", "forest_lights_placed");

        boolean farmBuilt = row.getBoolean("farm_built");
        int farmSchemaVersion = row.contains("farm_schema_version") ? row.getInt("farm_schema_version") : farmBuilt ? 1 : 0;
        boolean villageLightAdded = row.getBoolean("village_light_added");
        if (farmBuilt || farmSchemaVersion > 0 || villageLightAdded) {
            String farmEffect = ENDING_NEW_MOON.equals(record.ending) ? "farm_new" : "farm_full";
            CompoundTag state = record.effectStateForWrite(farmEffect);
            if (farmBuilt && !state.getBoolean("built")) {
                state.putBoolean("built", true);
            }
            if (farmSchemaVersion > state.getInt("farm_schema_version")) {
                state.putInt("farm_schema_version", farmSchemaVersion);
            }
            if (villageLightAdded && !state.getBoolean("village_light_added")) {
                state.putBoolean("village_light_added", true);
            }
        }
    }

    private static void mergeBooleanEffect(ChapterRecord record, CompoundTag row, String legacyKey, String effectId, String key) {
        if (row.getBoolean(legacyKey) && !record.effectFlag(effectId, key)) {
            record.setEffectFlag(effectId, key, true);
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        schemaVersion = Math.max(schemaVersion, CURRENT_SCHEMA_VERSION);
        tag.putInt("schema_version", schemaVersion);
        CompoundTag rows = new CompoundTag();
        for (Map.Entry<String, ChapterRecord> entry : chapters.entrySet()) {
            ChapterRecord record = entry.getValue();
            CompoundTag row = new CompoundTag();
            row.putString("ending", record.ending);
            row.putString("binder_uuid", record.binderUuid);
            row.putString("binder_name", record.binderName);
            row.putLong("bound_at", record.boundAt);
            row.putLong("blackout_ends_at", record.blackoutEndsAt);
            row.putInt("blackout_ticks_remaining", record.blackoutTicksRemaining);
            row.putBoolean("world_effects_applied", record.worldEffectsApplied);
            if (record.screenGeneration > 0L) {
                row.putLong("screen_generation", record.screenGeneration);
            }
            ListTag witnesses = new ListTag();
            for (String witness : record.witnessNames) {
                witnesses.add(StringTag.valueOf(witness));
            }
            row.put("witness_names", witnesses);
            CompoundTag effectStates = new CompoundTag();
            for (Map.Entry<String, CompoundTag> effect : record.effectStates.entrySet()) {
                effectStates.put(effect.getKey(), effect.getValue().copy());
            }
            row.put("effect_states", effectStates);
            if (!record.malformedEffectStates.isEmpty()) {
                row.put("malformed_effect_states", record.malformedEffectStates.copy());
            }
            record.unknownFields.mergeInto(row);
            rows.put(entry.getKey(), row);
        }
        tag.put("chapters", rows);
        unknownFields.mergeInto(tag);
        return tag;
    }

    /** canonicalとlegacyが両方あるとき、scalarはcanonical優先、booleanとwitness/effect集合は後退させない。 */
    private static void mergeRecord(ChapterRecord canonical, ChapterRecord legacy) {
        if (canonical.ending.isEmpty()) {
            canonical.ending = legacy.ending;
        }
        if (canonical.binderUuid.isEmpty()) {
            canonical.binderUuid = legacy.binderUuid;
        }
        if (canonical.binderName.isEmpty()) {
            canonical.binderName = legacy.binderName;
        }
        if (canonical.boundAt < 0L) {
            canonical.boundAt = legacy.boundAt;
        }
        if (canonical.blackoutEndsAt < 0L) {
            canonical.blackoutEndsAt = legacy.blackoutEndsAt;
        }
        if (canonical.blackoutTicksRemaining <= 0) {
            canonical.blackoutTicksRemaining = legacy.blackoutTicksRemaining;
        }
        canonical.screenGeneration = Math.max(canonical.screenGeneration, legacy.screenGeneration);
        canonical.worldEffectsApplied |= legacy.worldEffectsApplied;
        canonical.witnessNames.addAll(legacy.witnessNames);
        for (Map.Entry<String, CompoundTag> legacyEffect : legacy.effectStates.entrySet()) {
            CompoundTag target = canonical.effectStateForWrite(legacyEffect.getKey());
            mergeEffectTag(target, legacyEffect.getValue());
        }
        for (String key : legacy.malformedEffectStates.getAllKeys()) {
            if (!canonical.malformedEffectStates.contains(key) && legacy.malformedEffectStates.get(key) != null) {
                canonical.malformedEffectStates.put(key, legacy.malformedEffectStates.get(key).copy());
            }
        }
        canonical.unknownFields = legacy.unknownFields.mergedWithPriority(canonical.unknownFields);
    }

    private static void mergeEffectTag(CompoundTag canonical, CompoundTag legacy) {
        for (String key : legacy.getAllKeys()) {
            Tag legacyValue = legacy.get(key);
            if (legacyValue == null) {
                continue;
            }
            Tag canonicalValue = canonical.get(key);
            if (canonicalValue == null) {
                canonical.put(key, legacyValue.copy());
            } else if (canonicalValue instanceof CompoundTag canonicalCompound
                    && legacyValue instanceof CompoundTag legacyCompound) {
                mergeEffectTag(canonicalCompound, legacyCompound);
            } else if (canonicalValue.getId() == Tag.TAG_BYTE && legacyValue.getId() == Tag.TAG_BYTE) {
                canonical.putBoolean(key, canonical.getBoolean(key) || legacy.getBoolean(key));
            }
            // bool以外の衝突scalarはcanonical優先。数値も進行後退を起こさないよう上書きしない。
        }
    }

    public ChapterRecord chapter(String chapterId) {
        String canonicalId = canonicalChapterId(chapterId);
        boolean created = !chapters.containsKey(canonicalId);
        ChapterRecord record = chapters.computeIfAbsent(canonicalId, unused -> new ChapterRecord());
        if (created) {
            setDirty();
        }
        return record;
    }

    public ChapterRecord existingChapter(String chapterId) {
        return chapters.get(canonicalChapterId(chapterId));
    }

    public Map<String, ChapterRecord> chaptersView() {
        return Collections.unmodifiableMap(chapters);
    }

    public int schemaVersion() {
        return schemaVersion;
    }

    public UnknownTagFields unknownFields() {
        return unknownFields;
    }

    public void markDirty() {
        setDirty();
    }

    public void restoreFrom(CompoundTag tag, HolderLookup.Provider registries) {
        ChapterProgressData snapshot = load(tag, registries);
        schemaVersion = snapshot.schemaVersion;
        unknownFields = snapshot.unknownFields;
        chapters.clear();
        chapters.putAll(snapshot.chapters);
        setDirty();
    }

    public static Factory<ChapterProgressData> factory() {
        return new Factory<>(ChapterProgressData::create, ChapterProgressData::load);
    }
}
