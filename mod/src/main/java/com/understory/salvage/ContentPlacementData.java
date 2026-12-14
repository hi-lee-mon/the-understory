package com.understory.salvage;

import com.understory.TheUnderstory;
import com.understory.content.PlacementIdMigration;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * VS-16：コンテンツ配置の動的状態を保持する共有層 SavedData。
 * 静的な配置定義は JSON に置き、ここには実体化済み/取得済みだけを置く。
 */
public class ContentPlacementData extends SavedData {
    public static final int CURRENT_SCHEMA_VERSION = 5;
    public static final String DATA_NAME = "understory_content_placements";

    private int schemaVersion = CURRENT_SCHEMA_VERSION;
    private final NavigableMap<String, PlacementState> placements = new TreeMap<>();
    private final Map<Long, Set<String>> materializedPositionIndex = new HashMap<>();

    public static ContentPlacementData create() {
        return new ContentPlacementData();
    }

    public static ContentPlacementData load(CompoundTag tag, HolderLookup.Provider registries) {
        ContentPlacementData data = new ContentPlacementData();
        data.schemaVersion = Math.max(tag.contains("schema_version") ? tag.getInt("schema_version") : 1, CURRENT_SCHEMA_VERSION);
        Map<String, Boolean> canonicalSources = new HashMap<>();
        ListTag rows = tag.getList("placements", Tag.TAG_COMPOUND);
        for (int i = 0; i < rows.size(); i++) {
            CompoundTag row = rows.getCompound(i);
            PlacementState state = new PlacementState();
            state.materialized = row.getBoolean("materialized");
            state.superseded = row.getBoolean("superseded");
            state.defeated = row.getBoolean("defeated");
            state.schemaVersion = row.contains("schema_version") ? row.getInt("schema_version") : 0;
            state.takenAt = row.getLong("taken_at");
            if (row.contains("position")) {
                state.hasPosition = true;
                state.position = row.getLong("position");
            }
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
            String storedPlacementId = row.getString("placement_id");
            String placementId = PlacementIdMigration.canonicalize(storedPlacementId);
            boolean canonicalSource = placementId.equals(storedPlacementId);
            PlacementState previous = data.placements.get(placementId);
            if (previous == null) {
                data.placements.put(placementId, state);
                canonicalSources.put(placementId, canonicalSource);
                data.indexPosition(placementId, state);
            } else {
                boolean previousCanonicalSource = canonicalSources.getOrDefault(placementId, true);
                data.unindexPosition(placementId, previous);
                mergePlacementState(placementId, previous, state, previousCanonicalSource, canonicalSource);
                canonicalSources.put(placementId, previousCanonicalSource || canonicalSource);
                data.indexPosition(placementId, previous);
            }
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
            row.putBoolean("superseded", state.superseded);
            row.putBoolean("defeated", state.defeated);
            row.putInt("schema_version", state.schemaVersion);
            row.putLong("taken_at", state.takenAt);
            if (state.hasPosition) {
                row.putLong("position", state.position);
            }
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


    /** v5 migrationで旧rowとcanonical rowが衝突したとき、状態を落とさず1行へ畳む。 */
    private static void mergePlacementState(String placementId, PlacementState target, PlacementState incoming,
                                            boolean targetCanonicalSource, boolean incomingCanonicalSource) {
        boolean materialized = target.materialized || incoming.materialized;
        boolean superseded = target.superseded || incoming.superseded;
        boolean defeated = target.defeated || incoming.defeated;
        int schemaVersion = Math.max(target.schemaVersion, incoming.schemaVersion);

        UUID takenBy = null;
        long takenAt = 0L;
        if (target.takenBy != null && incoming.takenBy != null) {
            if (target.takenAt < incoming.takenAt) {
                takenBy = target.takenBy;
                takenAt = target.takenAt;
            } else if (incoming.takenAt < target.takenAt) {
                takenBy = incoming.takenBy;
                takenAt = incoming.takenAt;
            } else {
                PlacementState canonical = incomingCanonicalSource && !targetCanonicalSource ? incoming : target;
                takenBy = canonical.takenBy;
                takenAt = canonical.takenAt;
            }
        } else if (target.takenBy != null) {
            takenBy = target.takenBy;
            takenAt = target.takenAt;
        } else if (incoming.takenBy != null) {
            takenBy = incoming.takenBy;
            takenAt = incoming.takenAt;
        }

        PlacementState positionPreferred = incomingCanonicalSource && !targetCanonicalSource ? incoming : target;
        PlacementState positionFallback = positionPreferred == incoming ? target : incoming;
        boolean hasPosition = positionPreferred.hasPosition || positionFallback.hasPosition;
        long position = positionPreferred.hasPosition ? positionPreferred.position : positionFallback.position;

        boolean stateDiverged = target.materialized != incoming.materialized
                || target.superseded != incoming.superseded
                || target.defeated != incoming.defeated
                || !java.util.Objects.equals(target.takenBy, incoming.takenBy)
                || target.takenAt != incoming.takenAt
                || target.hasPosition != incoming.hasPosition
                || target.position != incoming.position
                || !target.acquiredBy.equals(incoming.acquiredBy);
        if (stateDiverged) {
            TheUnderstory.LOGGER.warn("Content placement migration merged diverged rows for {} (canonical row preferred for position/taken ties)", placementId);
        }

        target.materialized = materialized;
        target.superseded = superseded;
        target.defeated = defeated;
        target.schemaVersion = schemaVersion;
        target.takenBy = takenBy;
        target.takenAt = takenAt;
        target.hasPosition = hasPosition;
        target.position = position;
        target.acquiredBy.addAll(incoming.acquiredBy);
    }

    /** 検証や移行で、保存済みスナップショットの内容をこのインスタンスへ復元する。 */
    public void restoreFrom(CompoundTag tag, HolderLookup.Provider registries) {
        ContentPlacementData snapshot = load(tag, registries);
        schemaVersion = snapshot.schemaVersion;
        placements.clear();
        materializedPositionIndex.clear();
        placements.putAll(snapshot.placements);
        for (Map.Entry<String, PlacementState> entry : placements.entrySet()) {
            indexPosition(entry.getKey(), entry.getValue());
        }
        setDirty();
    }

    public boolean isMaterialized(String placementId) {
        PlacementState state = placements.get(placementId);
        return state != null && state.materialized;
    }

    /** 世代つき動配置で、実体化された最新世代の数値を返す。世代はprefix直後の整数。 */
    public Optional<Integer> latestMaterializedGeneration(String placementIdPrefix) {
        int latest = -1;
        for (Map.Entry<String, PlacementState> entry : entriesWithPrefix(placementIdPrefix)) {
            if (!entry.getValue().materialized || entry.getValue().superseded) {
                continue;
            }
            try {
                latest = Math.max(latest, Integer.parseInt(entry.getKey().substring(placementIdPrefix.length())));
            } catch (NumberFormatException ignored) {
                // 世代でない配置IDは読み捨てる。
            }
        }
        return latest >= 0 ? Optional.of(latest) : Optional.empty();
    }

    public boolean isSuperseded(String placementId) {
        PlacementState state = placements.get(placementId);
        return state != null && state.superseded;
    }

    public boolean isDefeated(String placementId) {
        PlacementState state = placements.get(placementId);
        return state != null && state.defeated;
    }

    /** 一度だけ出る巡回実体が撃破されたことを、欠損修復と区別できる終端として記録する。 */
    public void markDefeated(String placementId, int schemaVersion) {
        PlacementState state = placements.computeIfAbsent(placementId, key -> new PlacementState());
        state.materialized = true;
        state.defeated = true;
        state.schemaVersion = schemaVersion;
        setDirty();
    }

    /** 古い実体が後から読み込まれても残らないよう、指定世代以外の同系統実体化を無効化する。 */
    public void supersedeMaterializedPrefixExcept(String placementIdPrefix, String keepPlacementId, int schemaVersion) {
        boolean changed = false;
        for (Map.Entry<String, PlacementState> entry : entriesWithPrefix(placementIdPrefix)) {
            PlacementState state = entry.getValue();
            if (!entry.getKey().equals(keepPlacementId)
                    && state.materialized
                    && state.takenBy == null
                    && !state.superseded) {
                state.superseded = true;
                state.schemaVersion = schemaVersion;
                changed = true;
            }
        }
        if (changed) {
            setDirty();
        }
    }

    public void markMaterialized(String placementId, int schemaVersion) {
        PlacementState state = placements.computeIfAbsent(placementId, key -> new PlacementState());
        state.materialized = true;
        state.schemaVersion = schemaVersion;
        setDirty();
    }

    /** 動的実体について、最後に実体化した中心位置も記録する。 */
    public void markMaterializedAt(String placementId, int schemaVersion, long position) {
        PlacementState state = placements.computeIfAbsent(placementId, key -> new PlacementState());
        if (state.hasPosition && state.position != position) {
            unindexPosition(placementId, state);
        }
        state.materialized = true;
        state.schemaVersion = schemaVersion;
        state.hasPosition = true;
        state.position = position;
        indexPosition(placementId, state);
        setDirty();
    }

    public Optional<Long> materializedPosition(String placementId) {
        PlacementState state = placements.get(placementId);
        return state != null && state.hasPosition ? Optional.of(state.position) : Optional.empty();
    }

    /** 実体化座標から配置ID候補を引く逆索引。複数衝突時はID順で返す。 */
    public List<String> materializedPlacementIdsAt(long position) {
        return materializedPositionIndex.getOrDefault(position, Set.of()).stream()
                .sorted()
                .toList();
    }

    public int materializedSchemaVersion(String placementId) {
        PlacementState state = placements.get(placementId);
        return state == null ? -1 : state.schemaVersion;
    }

    public boolean isTaken(String placementId) {
        PlacementState state = placements.get(placementId);
        return state != null && state.takenBy != null;
    }

    public Optional<UUID> takenBy(String placementId) {
        PlacementState state = placements.get(placementId);
        return state == null ? Optional.empty() : Optional.ofNullable(state.takenBy);
    }

    /** 世代つき動配置で、拾われた最新世代の数値を返す。世代はprefix直後の整数。 */
    public Optional<Integer> latestTakenGeneration(String placementIdPrefix) {
        int latest = -1;
        for (Map.Entry<String, PlacementState> entry : entriesWithPrefix(placementIdPrefix)) {
            if (entry.getValue().takenBy == null) {
                continue;
            }
            try {
                latest = Math.max(latest, Integer.parseInt(entry.getKey().substring(placementIdPrefix.length())));
            } catch (NumberFormatException ignored) {
                // 世代でない配置IDは読み捨てる。
            }
        }
        return latest >= 0 ? Optional.of(latest) : Optional.empty();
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
        if (removePlacement(placementId) != null) {
            setDirty();
        }
    }

    /** 世代つき動的配置の検証用隔離。対象prefixにぶら下がる世代をまとめて消す。 */
    public void clearPlacementPrefix(String placementIdPrefix) {
        java.util.List<String> keys = new java.util.ArrayList<>();
        for (Map.Entry<String, PlacementState> entry : entriesWithPrefix(placementIdPrefix)) {
            keys.add(entry.getKey());
        }
        for (String key : keys) {
            removePlacement(key);
        }
        if (!keys.isEmpty()) {
            setDirty();
        }
    }

    private PlacementState removePlacement(String placementId) {
        PlacementState removed = placements.remove(placementId);
        if (removed != null) {
            unindexPosition(placementId, removed);
        }
        return removed;
    }

    private void indexPosition(String placementId, PlacementState state) {
        if (state.hasPosition) {
            materializedPositionIndex.computeIfAbsent(state.position, unused -> new LinkedHashSet<>()).add(placementId);
        }
    }

    private void unindexPosition(String placementId, PlacementState state) {
        if (!state.hasPosition) {
            return;
        }
        Set<String> ids = materializedPositionIndex.get(state.position);
        if (ids == null) {
            return;
        }
        ids.remove(placementId);
        if (ids.isEmpty()) {
            materializedPositionIndex.remove(state.position);
        }
    }

    /** 世代prefixに一致するkeyだけを、全行ではなく順序付きkeyの範囲から返す。 */
    private Iterable<Map.Entry<String, PlacementState>> entriesWithPrefix(String placementIdPrefix) {
        java.util.List<Map.Entry<String, PlacementState>> matches = new java.util.ArrayList<>();
        for (Map.Entry<String, PlacementState> entry : placements.tailMap(placementIdPrefix, true).entrySet()) {
            if (!entry.getKey().startsWith(placementIdPrefix)) {
                break;
            }
            matches.add(entry);
        }
        return matches;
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
        private boolean superseded;
        private boolean defeated;
        private int schemaVersion;
        private UUID takenBy;
        private long takenAt;
        private boolean hasPosition;
        private long position;
        private final Set<UUID> acquiredBy = new HashSet<>();
    }

    public static Factory<ContentPlacementData> factory() {
        return new Factory<>(ContentPlacementData::create, ContentPlacementData::load);
    }
}
