package com.understory.village;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** VS-22：章完了の最小共有台帳。実際の完了イベントは VS-26 以降が書き込む。 */
public class VillageProgressData extends SavedData {
    public static final int CURRENT_SCHEMA_VERSION = 1;
    private static final int UNVERSIONED_SCHEMA_VERSION = 1;

    public static final String DATA_NAME = "understory_village_progress";

    private final Map<String, ChapterCompletion> completedChapters = new HashMap<>();
    private int schemaVersion = CURRENT_SCHEMA_VERSION;

    public record ChapterCompletion(String chapterId, UUID completedBy, String completedByName, long gameTime) {
    }

    public static VillageProgressData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(factory(), DATA_NAME);
    }

    public static SavedData.Factory<VillageProgressData> factory() {
        return new SavedData.Factory<>(VillageProgressData::new, VillageProgressData::load, null);
    }

    public static VillageProgressData load(CompoundTag tag, HolderLookup.Provider registries) {
        VillageProgressData data = new VillageProgressData();
        data.schemaVersion = tag.contains("schema_version") ? tag.getInt("schema_version") : UNVERSIONED_SCHEMA_VERSION;
        ListTag rows = tag.getList("completed_chapters", Tag.TAG_COMPOUND);
        for (int i = 0; i < rows.size(); i++) {
            CompoundTag row = rows.getCompound(i);
            if (!row.hasUUID("completed_by")) {
                continue;
            }
            ChapterCompletion completion = new ChapterCompletion(
                    row.getString("chapter_id"),
                    row.getUUID("completed_by"),
                    row.getString("completed_by_name"),
                    row.getLong("game_time"));
            data.completedChapters.put(completion.chapterId(), completion);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("schema_version", schemaVersion);
        ListTag rows = new ListTag();
        for (ChapterCompletion completion : completedChapters.values()) {
            CompoundTag row = new CompoundTag();
            row.putString("chapter_id", completion.chapterId());
            row.putUUID("completed_by", completion.completedBy());
            row.putString("completed_by_name", completion.completedByName());
            row.putLong("game_time", completion.gameTime());
            rows.add(row);
        }
        tag.put("completed_chapters", rows);
        return tag;
    }

    public void markChapterCompleted(String chapterId, ServerPlayer player) {
        completedChapters.putIfAbsent(chapterId, new ChapterCompletion(
                chapterId,
                player.getUUID(),
                player.getGameProfile().getName(),
                player.server.overworld().getGameTime()));
        setDirty();
    }

    /** 検証ハーネス用——FakePlayer は PlayerList に載らないため、明示名でも記録できる。 */
    public void markChapterCompleted(String chapterId, UUID playerId, String playerName, long gameTime) {
        completedChapters.putIfAbsent(chapterId, new ChapterCompletion(chapterId, playerId, playerName, gameTime));
        setDirty();
    }

    public void restoreFrom(CompoundTag tag, HolderLookup.Provider registries) {
        VillageProgressData snapshot = load(tag, registries);
        schemaVersion = snapshot.schemaVersion;
        completedChapters.clear();
        completedChapters.putAll(snapshot.completedChapters);
        setDirty();
    }

    public Map<String, ChapterCompletion> completedChapters() {
        return Map.copyOf(completedChapters);
    }

    public Optional<ChapterCompletion> completion(String chapterId) {
        return Optional.ofNullable(completedChapters.get(chapterId));
    }
}
