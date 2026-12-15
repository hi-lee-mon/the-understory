package com.understory.village;

import com.understory.chapter.ChapterProgressData;
import com.understory.save.UnknownTagFields;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** VS-22/HG-0108b：章完了の共有台帳。章IDはcanonical IDで保持する。 */
public class VillageProgressData extends SavedData {
    public static final int CURRENT_SCHEMA_VERSION = 2;
    private static final int UNVERSIONED_SCHEMA_VERSION = 1;

    public static final String DATA_NAME = "understory_village_progress";

    private static final Set<String> ROOT_KEYS = Set.of("schema_version", "completed_chapters");
    private static final Set<String> ENTRY_KEYS = Set.of("chapter_id", "completed_by", "completed_by_name", "game_time");

    private final Map<String, ChapterCompletion> completedChapters = new LinkedHashMap<>();
    private int schemaVersion = CURRENT_SCHEMA_VERSION;
    private UnknownTagFields unknownFields = UnknownTagFields.empty();

    public record ChapterCompletion(
            String chapterId,
            UUID completedBy,
            String completedByName,
            long gameTime,
            UnknownTagFields unknownFields) {
    }

    public static VillageProgressData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(factory(), DATA_NAME);
    }

    public static SavedData.Factory<VillageProgressData> factory() {
        return new SavedData.Factory<>(VillageProgressData::new, VillageProgressData::load, null);
    }

    public static VillageProgressData load(CompoundTag tag, HolderLookup.Provider registries) {
        VillageProgressData data = new VillageProgressData();
        int loadedVersion = tag.contains("schema_version") ? tag.getInt("schema_version") : UNVERSIONED_SCHEMA_VERSION;
        data.schemaVersion = Math.max(loadedVersion, CURRENT_SCHEMA_VERSION);
        data.unknownFields = UnknownTagFields.capture(tag, ROOT_KEYS);
        boolean migrationNeeded = loadedVersion < CURRENT_SCHEMA_VERSION;
        ListTag rows = tag.getList("completed_chapters", Tag.TAG_COMPOUND);
        for (int i = 0; i < rows.size(); i++) {
            CompoundTag row = rows.getCompound(i);
            if (!row.hasUUID("completed_by")) {
                continue;
            }
            String originalChapterId = row.getString("chapter_id");
            String canonicalChapterId = ChapterProgressData.canonicalChapterId(originalChapterId);
            ChapterCompletion completion = new ChapterCompletion(
                    canonicalChapterId,
                    row.getUUID("completed_by"),
                    row.getString("completed_by_name"),
                    row.getLong("game_time"),
                    UnknownTagFields.capture(row, ENTRY_KEYS));
            migrationNeeded |= !canonicalChapterId.equals(originalChapterId);
            ChapterCompletion existing = data.completedChapters.get(canonicalChapterId);
            migrationNeeded |= existing != null;
            if (existing == null) {
                data.completedChapters.put(canonicalChapterId, completion);
            } else if (canonicalChapterId.equals(originalChapterId)) {
                data.completedChapters.put(canonicalChapterId, mergeCompletionUnknownFields(completion, existing));
            } else {
                data.completedChapters.put(canonicalChapterId, mergeCompletionUnknownFields(existing, completion));
            }
        }
        if (migrationNeeded) {
            data.setDirty();
        }
        return data;
    }

    private static ChapterCompletion mergeCompletionUnknownFields(ChapterCompletion priority, ChapterCompletion secondary) {
        return new ChapterCompletion(priority.chapterId(), priority.completedBy(), priority.completedByName(),
                priority.gameTime(), secondary.unknownFields().mergedWithPriority(priority.unknownFields()));
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        schemaVersion = Math.max(schemaVersion, CURRENT_SCHEMA_VERSION);
        tag.putInt("schema_version", schemaVersion);
        ListTag rows = new ListTag();
        for (ChapterCompletion completion : completedChapters.values()) {
            CompoundTag row = new CompoundTag();
            row.putString("chapter_id", completion.chapterId());
            row.putUUID("completed_by", completion.completedBy());
            row.putString("completed_by_name", completion.completedByName());
            row.putLong("game_time", completion.gameTime());
            completion.unknownFields().mergeInto(row);
            rows.add(row);
        }
        tag.put("completed_chapters", rows);
        unknownFields.mergeInto(tag);
        return tag;
    }

    public void markChapterCompleted(String chapterId, ServerPlayer player) {
        String canonicalChapterId = ChapterProgressData.canonicalChapterId(chapterId);
        completedChapters.putIfAbsent(canonicalChapterId, new ChapterCompletion(
                canonicalChapterId,
                player.getUUID(),
                player.getGameProfile().getName(),
                player.server.overworld().getGameTime(),
                UnknownTagFields.empty()));
        setDirty();
    }

    /** 検証ハーネス用——FakePlayer は PlayerList に載らないため、明示名でも記録できる。 */
    public void markChapterCompleted(String chapterId, UUID playerId, String playerName, long gameTime) {
        String canonicalChapterId = ChapterProgressData.canonicalChapterId(chapterId);
        completedChapters.putIfAbsent(canonicalChapterId, new ChapterCompletion(
                canonicalChapterId, playerId, playerName, gameTime, UnknownTagFields.empty()));
        setDirty();
    }

    public void restoreFrom(CompoundTag tag, HolderLookup.Provider registries) {
        VillageProgressData snapshot = load(tag, registries);
        schemaVersion = snapshot.schemaVersion;
        unknownFields = snapshot.unknownFields;
        completedChapters.clear();
        completedChapters.putAll(snapshot.completedChapters);
        setDirty();
    }

    public Map<String, ChapterCompletion> completedChapters() {
        return Map.copyOf(completedChapters);
    }

    public Optional<ChapterCompletion> completion(String chapterId) {
        return Optional.ofNullable(completedChapters.get(ChapterProgressData.canonicalChapterId(chapterId)));
    }
}
