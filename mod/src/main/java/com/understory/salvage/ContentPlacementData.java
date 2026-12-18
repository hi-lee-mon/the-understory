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
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * VS-16：コンテンツ配置の動的状態を保持する共有層 SavedData。
 * 静的な配置定義は JSON に置き、ここには実体化済み/取得済みだけを置く。
 */
public class ContentPlacementData extends SavedData {
    public static final int CURRENT_SCHEMA_VERSION = 6;
    public static final String DATA_NAME = "understory_content_placements";

    private int schemaVersion = CURRENT_SCHEMA_VERSION;
    private final NavigableMap<String, PlacementState> placements = new TreeMap<>();
    private final NavigableMap<String, GenerationSummary> discardObjectGenerations = new TreeMap<>();
    private final Map<Long, Set<String>> materializedPositionIndex = new HashMap<>();

    public static ContentPlacementData create() {
        return new ContentPlacementData();
    }

    public static ContentPlacementData load(CompoundTag tag, HolderLookup.Provider registries) {
        ContentPlacementData data = new ContentPlacementData();
        int loadedVersion = tag.contains("schema_version") ? tag.getInt("schema_version") : 1;
        data.schemaVersion = Math.max(loadedVersion, CURRENT_SCHEMA_VERSION);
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
        if (loadedVersion >= 6) {
            loadGenerationSummaries(data, tag);
        }
        int invalidGenerationRows = data.retireInvalidDiscardObjectGenerationRows();
        if (invalidGenerationRows > 0) {
            TheUnderstory.LOGGER.warn("Content placement migration retired {} invalid discard_object generation row(s)", invalidGenerationRows);
        }
        if (loadedVersion < 6) {
            int compactedRows = data.migrateLegacyDiscardObjectGenerations();
            if (compactedRows > 0) {
                TheUnderstory.LOGGER.info("Content placement migration compacted {} discard_object generation row(s) into ceilings", compactedRows);
            }
        } else {
            data.repairDiscardObjectGenerationSummaries();
        }
        return data;
    }

    private static void loadGenerationSummaries(ContentPlacementData data, CompoundTag tag) {
        ListTag rows = tag.getList("discard_object_generations", Tag.TAG_COMPOUND);
        for (int i = 0; i < rows.size(); i++) {
            CompoundTag row = rows.getCompound(i);
            String baseId = row.getString("base_id");
            if (baseId.isEmpty()) {
                continue;
            }
            GenerationSummary summary = data.discardObjectGenerations.computeIfAbsent(baseId, key -> new GenerationSummary());
            summary.maxTakenGeneration = Math.max(summary.maxTakenGeneration, Math.max(0, row.getInt("max_taken_generation")));
            summary.maxSupersededGeneration = Math.max(summary.maxSupersededGeneration, Math.max(0, row.getInt("max_superseded_generation")));
            summary.schemaVersion = row.getInt("schema_version");
        }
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
        ListTag generationRows = new ListTag();
        for (Map.Entry<String, GenerationSummary> entry : discardObjectGenerations.entrySet()) {
            CompoundTag row = new CompoundTag();
            row.putString("base_id", entry.getKey());
            GenerationSummary summary = entry.getValue();
            row.putInt("max_taken_generation", Math.max(0, summary.maxTakenGeneration));
            row.putInt("max_superseded_generation", Math.max(0, summary.maxSupersededGeneration));
            row.putInt("schema_version", summary.schemaVersion);
            generationRows.add(row);
        }
        tag.put("discard_object_generations", generationRows);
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
        discardObjectGenerations.clear();
        materializedPositionIndex.clear();
        placements.putAll(snapshot.placements);
        discardObjectGenerations.putAll(snapshot.discardObjectGenerations);
        for (Map.Entry<String, PlacementState> entry : placements.entrySet()) {
            indexPosition(entry.getKey(), entry.getValue());
        }
        setDirty();
    }

    /**
     * 有効なbaseにぶら下がる壊れたgeneration suffixを安全側へ修復する。
     * int/long範囲外の数値は現行runtimeが生成しえないため行を消し、非数値suffixは証拠を残しつつsupersededへする。
     */
    private int retireInvalidDiscardObjectGenerationRows() {
        int retired = 0;
        for (String placementId : placementIdsWithPrefix(ContentPlacementIds.DISCARD_OBJECT_PREFIX)) {
            Optional<ContentPlacementIds.DiscardObjectGeneration> parsed = ContentPlacementIds.parseDiscardObjectGeneration(placementId);
            if (parsed.isPresent() && !parsed.orElseThrow().overflow()) {
                continue;
            }
            int suffixStart = placementId.lastIndexOf(':');
            if (suffixStart < 0) {
                continue;
            }
            String baseId = placementId.substring(0, suffixStart);
            String suffix = placementId.substring(suffixStart + 1);
            if (!ContentPlacementIds.isDiscardObjectBase(baseId)) {
                continue;
            }
            boolean numericSuffix = !suffix.isEmpty() && suffix.chars().allMatch(Character::isDigit);
            boolean outOfRange = parsed.map(ContentPlacementIds.DiscardObjectGeneration::overflow).orElse(numericSuffix);
            if (outOfRange) {
                if (removePlacement(placementId) != null) {
                    retired++;
                }
                continue;
            }
            PlacementState state = placements.get(placementId);
            if (state != null && !state.superseded) {
                state.superseded = true;
                retired++;
            }
        }
        if (retired > 0) {
            setDirty();
        }
        return retired;
    }

    /**
     * schema v6より前の世代行を、baseごとのtaken/superseded ceilingへ畳む。
     * 現在の未拾得generationだけは実体化位置を失わないよう正確な行で残す。
     */
    private int migrateLegacyDiscardObjectGenerations() {
        Map<String, java.util.List<LegacyGenerationRow>> rowsByBase = new HashMap<>();
        for (Map.Entry<String, PlacementState> entry : placements.entrySet()) {
            Optional<ContentPlacementIds.DiscardObjectGeneration> parsed = ContentPlacementIds.parseDiscardObjectGeneration(entry.getKey());
            if (parsed.isEmpty() || parsed.orElseThrow().overflow()) {
                // overflow行は直前のinvalid suffix repairで除去済み。ここでは厳密に読める世代だけを畳む。
                continue;
            }
            ContentPlacementIds.DiscardObjectGeneration generation = parsed.orElseThrow();
            rowsByBase.computeIfAbsent(generation.baseId(), key -> new java.util.ArrayList<>())
                    .add(new LegacyGenerationRow(generation.generation(), entry.getValue()));
        }

        int compacted = 0;
        for (Map.Entry<String, java.util.List<LegacyGenerationRow>> baseRows : rowsByBase.entrySet()) {
            int keepGeneration = -1;
            int maxTaken = 0;
            for (LegacyGenerationRow row : baseRows.getValue()) {
                if (row.state().materialized && row.state().takenBy == null && !row.state().superseded) {
                    keepGeneration = Math.max(keepGeneration, row.generation());
                }
                if (row.state().takenBy != null) {
                    maxTaken = Math.max(maxTaken, row.generation());
                }
            }

            int maxSuperseded = 0;
            if (keepGeneration >= 0 && keepGeneration <= maxTaken) {
                // 既により新しいgenerationが拾われているのに古いgenerationがactiveに見える入力は、重複取得防止を優先してactive扱いしない。
                TheUnderstory.LOGGER.warn("Discard object migration found active generation {} below taken ceiling {} for {}; repairing it as superseded",
                        keepGeneration, maxTaken, baseRows.getKey());
                maxSuperseded = keepGeneration;
                keepGeneration = -1;
            }
            for (LegacyGenerationRow row : baseRows.getValue()) {
                if (row.generation() != keepGeneration && row.state().takenBy == null) {
                    maxSuperseded = Math.max(maxSuperseded, row.generation());
                }
            }
            if (keepGeneration >= 0) {
                // generationは累積countなので、現在世代が残るなら欠番を含む前世代は全て stale である。
                maxSuperseded = Math.max(maxSuperseded, keepGeneration - 1);
            }

            if (maxTaken > 0 || maxSuperseded > 0) {
                GenerationSummary summary = discardObjectGenerations.computeIfAbsent(baseRows.getKey(), key -> new GenerationSummary());
                summary.maxTakenGeneration = Math.max(summary.maxTakenGeneration, maxTaken);
                summary.maxSupersededGeneration = Math.max(summary.maxSupersededGeneration, maxSuperseded);
                summary.schemaVersion = Math.max(summary.schemaVersion, CURRENT_SCHEMA_VERSION);
                setDirty();
            }
            compacted += compactDiscardObjectRows(baseRows.getKey());
        }
        return compacted;
    }

    /**
     * schema v6以降の保存済みceilingを点検する。正確な行が残っている限り、そこで観測できるgenerationを超える
     * ceilingは保存破損とみなし、警告つきで観測最大値へclampする。行が全て圧縮済みで観測値がない場合は、
     * それが正当な終端か破損かを区別できないため、ceilingを勝手に下げず残す。
     */
    private void repairDiscardObjectGenerationSummaries() {
        for (String baseId : java.util.List.copyOf(discardObjectGenerations.keySet())) {
            int maxObservedGeneration = -1;
            int maxActiveGeneration = -1;
            for (String placementId : placementIdsWithPrefix(baseId + ":")) {
                Optional<ContentPlacementIds.DiscardObjectGeneration> parsed = ContentPlacementIds.parseDiscardObjectGeneration(placementId);
                if (parsed.isEmpty() || parsed.orElseThrow().overflow() || !parsed.orElseThrow().baseId().equals(baseId)) {
                    continue;
                }
                int generation = parsed.orElseThrow().generation();
                maxObservedGeneration = Math.max(maxObservedGeneration, generation);
                PlacementState state = placements.get(placementId);
                if (state != null && state.materialized && state.takenBy == null && !state.superseded) {
                    maxActiveGeneration = Math.max(maxActiveGeneration, generation);
                }
            }
            GenerationSummary summary = discardObjectGenerations.get(baseId);
            if (maxActiveGeneration > 0 && summary.maxSupersededGeneration < maxActiveGeneration - 1) {
                // 世代は累積countとして単調増加する。activeな現行世代が分かるなら、欠番を含む前世代は全てstaleである。
                summary.maxSupersededGeneration = maxActiveGeneration - 1;
                setDirty();
            }
            if (maxObservedGeneration >= 0) {
                // activeな正確な行は「その世代がtaken/supersededではない」という直接証拠になる。
                // したがってceilingはactive未満までしか修復せず、壊れた入力で現行世代までtaken扱いしない。
                int repairLimit = maxActiveGeneration >= 0 ? maxActiveGeneration - 1 : maxObservedGeneration;
                if (summary.maxTakenGeneration > repairLimit) {
                    TheUnderstory.LOGGER.warn("Discard object taken ceiling {} exceeds repairable generation {} for {}; clamped during load",
                            summary.maxTakenGeneration, repairLimit, baseId);
                    summary.maxTakenGeneration = Math.max(0, repairLimit);
                    setDirty();
                }
                if (summary.maxSupersededGeneration > repairLimit) {
                    TheUnderstory.LOGGER.warn("Discard object superseded ceiling {} exceeds repairable generation {} for {}; clamped during load",
                            summary.maxSupersededGeneration, repairLimit, baseId);
                    summary.maxSupersededGeneration = Math.max(0, repairLimit);
                    setDirty();
                }
            }
            compactDiscardObjectRows(baseId);
        }
    }

    /** ceilingで表せる世代行を消し、現在generationと解析できない証拠行だけを残す。 */
    private int compactDiscardObjectRows(String baseId) {
        GenerationSummary summary = discardObjectGenerations.get(baseId);
        if (summary == null) {
            return 0;
        }
        int removed = 0;
        for (String placementId : placementIdsWithPrefix(baseId + ":")) {
            Optional<ContentPlacementIds.DiscardObjectGeneration> parsed = ContentPlacementIds.parseDiscardObjectGeneration(placementId);
            if (parsed.isEmpty() || parsed.orElseThrow().overflow() || !parsed.orElseThrow().baseId().equals(baseId)) {
                continue;
            }
            int generation = parsed.orElseThrow().generation();
            if (generation <= summary.maxTakenGeneration || generation <= summary.maxSupersededGeneration) {
                if (removePlacement(placementId) != null) {
                    removed++;
                }
            }
        }
        if (removed > 0) {
            setDirty();
        }
        return removed;
    }

    private static Optional<Integer> generationAfterPrefix(String placementId, String placementIdPrefix) {
        if (!placementId.startsWith(placementIdPrefix)) {
            return Optional.empty();
        }
        String suffix = placementId.substring(placementIdPrefix.length());
        if (suffix.isEmpty() || !suffix.chars().allMatch(Character::isDigit)) {
            return Optional.empty();
        }
        try {
            long generation = Long.parseLong(suffix);
            return generation <= Integer.MAX_VALUE ? Optional.of((int) generation) : Optional.empty();
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private boolean coveredByGenerationSummary(String placementId, java.util.function.ToIntFunction<GenerationSummary> ceiling) {
        Optional<ContentPlacementIds.DiscardObjectGeneration> parsed = ContentPlacementIds.parseDiscardObjectGeneration(placementId);
        if (parsed.isEmpty() || parsed.orElseThrow().overflow()) {
            return false;
        }
        GenerationSummary summary = discardObjectGenerations.get(parsed.orElseThrow().baseId());
        return summary != null && parsed.orElseThrow().generation() <= ceiling.applyAsInt(summary);
    }

    public OptionalInt discardObjectMaxTakenGeneration(String baseId) {
        GenerationSummary summary = discardObjectGenerations.get(baseId);
        return summary == null ? OptionalInt.empty() : OptionalInt.of(summary.maxTakenGeneration);
    }

    public OptionalInt discardObjectMaxSupersededGeneration(String baseId) {
        GenerationSummary summary = discardObjectGenerations.get(baseId);
        return summary == null ? OptionalInt.empty() : OptionalInt.of(summary.maxSupersededGeneration);
    }

    public int discardObjectGenerationSummaryCount() {
        return discardObjectGenerations.size();
    }

    /**
     * 現在の累積countから論理的にありえないceilingを修復する。
     * takenはcurrent以下、supersededはactiveになりうるcurrent未満へclampする。
     */
    public boolean clampDiscardObjectGenerationCeilings(String baseId, int currentGeneration) {
        GenerationSummary summary = discardObjectGenerations.get(baseId);
        if (summary == null) {
            return false;
        }
        int safeCurrent = Math.max(0, currentGeneration);
        PlacementState current = placements.get(baseId + ":" + safeCurrent);
        boolean activeCurrent = current != null && current.materialized && current.takenBy == null && !current.superseded;
        int takenLimit = activeCurrent ? Math.max(0, safeCurrent - 1) : safeCurrent;
        int taken = Math.min(summary.maxTakenGeneration, takenLimit);
        int superseded = Math.min(summary.maxSupersededGeneration, Math.max(0, safeCurrent - 1));
        boolean changed = taken != summary.maxTakenGeneration || superseded != summary.maxSupersededGeneration;
        if (changed) {
            summary.maxTakenGeneration = taken;
            summary.maxSupersededGeneration = superseded;
            setDirty();
        }
        return changed;
    }

    /** prefix配下の正確な配置IDをID順で返す。terminal行のarchive照合など、走査対象を限定した保守処理向け。 */
    public java.util.List<String> placementIdsWithPrefix(String placementIdPrefix) {
        java.util.List<String> ids = new java.util.ArrayList<>();
        for (Map.Entry<String, PlacementState> entry : entriesWithPrefix(placementIdPrefix)) {
            ids.add(entry.getKey());
        }
        return ids;
    }

    public boolean isMaterialized(String placementId) {
        PlacementState state = placements.get(placementId);
        return state != null && state.materialized;
    }

    /** 世代つき動配置で、実体化された最新世代の数値を返す。prefixを外した末尾だけを数値として読む。 */
    public Optional<Integer> latestMaterializedGeneration(String placementIdPrefix) {
        int latest = -1;
        for (Map.Entry<String, PlacementState> entry : entriesWithPrefix(placementIdPrefix)) {
            if (!entry.getValue().materialized || entry.getValue().superseded) {
                continue;
            }
            Optional<Integer> generation = generationAfterPrefix(entry.getKey(), placementIdPrefix);
            if (generation.isPresent()) {
                latest = Math.max(latest, generation.orElseThrow());
            }
        }
        return latest >= 0 ? Optional.of(latest) : Optional.empty();
    }

    public boolean isSuperseded(String placementId) {
        Optional<ContentPlacementIds.DiscardObjectGeneration> parsed = ContentPlacementIds.parseDiscardObjectGeneration(placementId);
        if (parsed.isPresent() && parsed.orElseThrow().overflow()) {
            // 現行generationはintの累積countなので、int超過IDは正しい現行世代になりえない。
            return true;
        }
        PlacementState state = placements.get(placementId);
        return (state != null && state.superseded)
                || coveredByGenerationSummary(placementId, summary -> summary.maxSupersededGeneration);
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
        Optional<ContentPlacementIds.DiscardObjectGeneration> keep = ContentPlacementIds.parseDiscardObjectGeneration(keepPlacementId);
        if (keep.isPresent() && !keep.orElseThrow().overflow()
                && (keep.orElseThrow().baseId() + ":").equals(placementIdPrefix)) {
            GenerationSummary summary = discardObjectGenerations.computeIfAbsent(keep.orElseThrow().baseId(), key -> new GenerationSummary());
            // generationは累積countとして単調増加する。現在generationが確定した時点で、欠番を含む前世代は全てstaleである。
            summary.maxSupersededGeneration = Math.max(summary.maxSupersededGeneration, keep.orElseThrow().generation() - 1);
            summary.schemaVersion = Math.max(summary.schemaVersion, CURRENT_SCHEMA_VERSION);
            // 現在countより新しいactive行は現行runtimeでは作れない。ceilingへ畳めなくても、hidden実体化へ残さない。
            for (String placementId : placementIdsWithPrefix(keep.orElseThrow().baseId() + ":")) {
                Optional<ContentPlacementIds.DiscardObjectGeneration> rowGeneration = ContentPlacementIds.parseDiscardObjectGeneration(placementId);
                if (rowGeneration.isEmpty() || rowGeneration.orElseThrow().overflow()
                        || !rowGeneration.orElseThrow().baseId().equals(keep.orElseThrow().baseId())
                        || rowGeneration.orElseThrow().generation() <= keep.orElseThrow().generation()) {
                    continue;
                }
                PlacementState rowState = placements.get(placementId);
                if (rowState != null && rowState.materialized && rowState.takenBy == null && !rowState.superseded) {
                    rowState.superseded = true;
                    rowState.schemaVersion = schemaVersion;
                }
            }
            compactDiscardObjectRows(keep.orElseThrow().baseId());
            setDirty();
            return;
        }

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
        if (coveredByGenerationSummary(placementId, summary -> summary.maxTakenGeneration)
                || coveredByGenerationSummary(placementId, summary -> summary.maxSupersededGeneration)) {
            // ceiling済みの古い世代を正確な行として復活させない。hiddenな旧実体は実体側でretire/再利用される。
            if (removePlacement(placementId) != null) {
                setDirty();
            }
            return;
        }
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
        return (state != null && state.takenBy != null)
                || coveredByGenerationSummary(placementId, summary -> summary.maxTakenGeneration);
    }

    public Optional<UUID> takenBy(String placementId) {
        PlacementState state = placements.get(placementId);
        return state == null ? Optional.empty() : Optional.ofNullable(state.takenBy);
    }

    /** 世代つき動配置で、拾われた最新世代の数値を返す。prefixを外した末尾だけを数値として読む。 */
    public Optional<Integer> latestTakenGeneration(String placementIdPrefix) {
        int latest = -1;
        for (Map.Entry<String, PlacementState> entry : entriesWithPrefix(placementIdPrefix)) {
            if (entry.getValue().takenBy == null) {
                continue;
            }
            Optional<Integer> generation = generationAfterPrefix(entry.getKey(), placementIdPrefix);
            if (generation.isPresent()) {
                latest = Math.max(latest, generation.orElseThrow());
            }
        }
        if (placementIdPrefix.endsWith(":")) {
            String baseId = placementIdPrefix.substring(0, placementIdPrefix.length() - 1);
            GenerationSummary summary = discardObjectGenerations.get(baseId);
            if (summary != null) {
                latest = Math.max(latest, summary.maxTakenGeneration);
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
        Optional<ContentPlacementIds.DiscardObjectGeneration> parsed = ContentPlacementIds.parseDiscardObjectGeneration(placementId);
        if (parsed.isPresent() && !parsed.orElseThrow().overflow()) {
            GenerationSummary summary = discardObjectGenerations.computeIfAbsent(parsed.orElseThrow().baseId(), key -> new GenerationSummary());
            summary.maxTakenGeneration = Math.max(summary.maxTakenGeneration, parsed.orElseThrow().generation());
            summary.schemaVersion = Math.max(summary.schemaVersion, CURRENT_SCHEMA_VERSION);
            compactDiscardObjectRows(parsed.orElseThrow().baseId());
        }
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

    /** personal_instance化前のworld_unique行を、取得者集合だけが正本の状態へ正規化する。 */
    public void migrateTakenToAcquired(String placementId, int schemaVersion) {
        PlacementState state = placements.get(placementId);
        if (state == null || state.takenBy == null) {
            return;
        }
        state.materialized = true;
        state.schemaVersion = schemaVersion;
        state.acquiredBy.add(state.takenBy);
        state.takenBy = null;
        state.takenAt = 0L;
        setDirty();
    }

    /** 検証が既存ワールドで繰り返し立つよう、検証対象IDの正確な行だけを隔離して消す。generation ceilingは消さない。 */
    public void clearPlacement(String placementId) {
        if (removePlacement(placementId) != null) {
            setDirty();
        }
    }

    /** 本番でterminalへ確定した配置行を消す。generation ceilingや他のprefixには触れない。 */
    public boolean removeTerminalPlacement(String placementId) {
        PlacementState removed = removePlacement(placementId);
        if (removed != null) {
            setDirty();
            return true;
        }
        return false;
    }

    /**
     * 世代つき動的配置の低レベル隔離。正確な行だけを消し、重複取得防止のgeneration ceilingは残す。
     * 本番データを消せる危険があるため、通常の検証は clearPlacementPrefixForVerification を使う。
     */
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

    /** 検証専用の隔離。正確な行に加えて、同じprefix配下のgeneration ceilingも明示的に消す。 */
    public void clearPlacementPrefixForVerification(String placementIdPrefix) {
        clearPlacementPrefix(placementIdPrefix);
        boolean changed = false;
        for (String baseId : java.util.List.copyOf(discardObjectGenerations.keySet())) {
            if (generationSummaryMatchesPrefix(baseId, placementIdPrefix) && discardObjectGenerations.remove(baseId) != null) {
                changed = true;
            }
        }
        if (changed) {
            setDirty();
        }
    }

    /** owner prefixだけでなく、generation付きbase prefixでも対応summaryを1件だけ特定できるようにする。 */
    private static boolean generationSummaryMatchesPrefix(String baseId, String placementIdPrefix) {
        if (placementIdPrefix.endsWith(":")) {
            return baseId.startsWith(placementIdPrefix)
                    || baseId.equals(placementIdPrefix.substring(0, placementIdPrefix.length() - 1));
        }
        // 区切りのない部分文字列ではownerやbaseをまたいで消えないよう、完全一致だけを認める。
        return baseId.equals(placementIdPrefix);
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

    private record LegacyGenerationRow(int generation, PlacementState state) {
    }

    private static final class GenerationSummary {
        private int maxTakenGeneration;
        private int maxSupersededGeneration;
        private int schemaVersion;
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
