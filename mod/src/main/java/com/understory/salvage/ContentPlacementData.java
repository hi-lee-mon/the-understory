package com.understory.salvage;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * VS-16：コンテンツ配置の動的状態を保持する共有層 SavedData。
 * 静的な配置定義は JSON に置き、ここには実体化済み/取得済みだけを置く。
 */
public class ContentPlacementData extends SavedData {
    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final String DATA_NAME = "understory_content_placements";

    private int schemaVersion = CURRENT_SCHEMA_VERSION;
    private final Map<String, PlacementState> placements = new HashMap<>();

    public static ContentPlacementData create() {
        return new ContentPlacementData();
    }

    public static ContentPlacementData load(CompoundTag tag, HolderLookup.Provider registries) {
        ContentPlacementData data = new ContentPlacementData();
        data.schemaVersion = tag.contains("schema_version") ? tag.getInt("schema_version") : CURRENT_SCHEMA_VERSION;
        ListTag rows = tag.getList("placements", Tag.TAG_COMPOUND);
        for (int i = 0; i < rows.size(); i++) {
            CompoundTag row = rows.getCompound(i);
            PlacementState state = new PlacementState();
            state.materialized = row.getBoolean("materialized");
            state.schemaVersion = row.contains("schema_version") ? row.getInt("schema_version") : 0;
            state.takenAt = row.getLong("taken_at");
            if (row.hasUUID("taken_by")) {
                state.takenBy = row.getUUID("taken_by");
            }
            ListTag acquired = row.getList("acquired_by", Tag.TAG_STRING);
            for (int j = 0; j < acquired.size(); j++) {
                try {
                    state.acquiredBy.add(UUID.fromString(acquired.getString(j)));
                } catch (IllegalArgumentException ignored) {
                    // 壊れた1行だけで配置台帳全体を読み落とさない。
                }
            }
            data.placements.put(row.getString("placement_id"), state);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("schema_version", schemaVersion);
        ListTag rows = new ListTag();
        for (Map.Entry<String, PlacementState> entry : placements.entrySet()) {
            CompoundTag row = new CompoundTag();
            row.putString("placement_id", entry.getKey());
            PlacementState state = entry.getValue();
            row.putBoolean("materialized", state.materialized);
            row.putInt("schema_version", state.schemaVersion);
            row.putLong("taken_at", state.takenAt);
            if (state.takenBy != null) {
                row.putUUID("taken_by", state.takenBy);
            }
            ListTag acquired = new ListTag();
            for (UUID id : state.acquiredBy) {
                acquired.add(StringTag.valueOf(id.toString()));
            }
            row.put("acquired_by", acquired);
            rows.add(row);
        }
        tag.put("placements", rows);
        return tag;
    }

    /** 検証や移行で、保存済みスナップショットの内容をこのインスタンスへ復元する。 */
    public void restoreFrom(CompoundTag tag, HolderLookup.Provider registries) {
        ContentPlacementData snapshot = load(tag, registries);
        schemaVersion = snapshot.schemaVersion;
        placements.clear();
        placements.putAll(snapshot.placements);
        setDirty();
    }

    public boolean isMaterialized(String placementId) {
        PlacementState state = placements.get(placementId);
        return state != null && state.materialized;
    }

    public void markMaterialized(String placementId, int schemaVersion) {
        PlacementState state = placements.computeIfAbsent(placementId, key -> new PlacementState());
        state.materialized = true;
        state.schemaVersion = schemaVersion;
        setDirty();
    }

    public boolean isTaken(String placementId) {
        PlacementState state = placements.get(placementId);
        return state != null && state.takenBy != null;
    }

    public Optional<UUID> takenBy(String placementId) {
        PlacementState state = placements.get(placementId);
        return state == null ? Optional.empty() : Optional.ofNullable(state.takenBy);
    }

    public void markTaken(String placementId, UUID playerId, long gameTime, int schemaVersion) {
        PlacementState state = placements.computeIfAbsent(placementId, key -> new PlacementState());
        state.materialized = true;
        state.takenBy = playerId;
        state.takenAt = gameTime;
        state.schemaVersion = schemaVersion;
        setDirty();
    }

    public boolean hasAcquired(String placementId, UUID playerId) {
        PlacementState state = placements.get(placementId);
        return state != null && state.acquiredBy.contains(playerId);
    }

    public void markAcquired(String placementId, UUID playerId, int schemaVersion) {
        PlacementState state = placements.computeIfAbsent(placementId, key -> new PlacementState());
        state.materialized = true;
        state.schemaVersion = schemaVersion;
        state.acquiredBy.add(playerId);
        setDirty();
    }

    /** 検証が既存ワールドで繰り返し立つよう、検証対象IDだけを隔離して消す。 */
    public void clearPlacement(String placementId) {
        if (placements.remove(placementId) != null) {
            setDirty();
        }
    }

    public int schemaVersion() {
        return schemaVersion;
    }

    public Map<String, Optional<UUID>> takenView() {
        Map<String, Optional<UUID>> view = new HashMap<>();
        for (Map.Entry<String, PlacementState> entry : placements.entrySet()) {
            view.put(entry.getKey(), Optional.ofNullable(entry.getValue().takenBy));
        }
        return Map.copyOf(view);
    }

    private static final class PlacementState {
        private boolean materialized;
        private int schemaVersion;
        private UUID takenBy;
        private long takenAt;
        private final Set<UUID> acquiredBy = new HashSet<>();
    }

    public static Factory<ContentPlacementData> factory() {
        return new Factory<>(ContentPlacementData::create, ContentPlacementData::load);
    }
}
