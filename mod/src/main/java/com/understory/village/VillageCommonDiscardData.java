package com.understory.village;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Issue #360：共同の捨て場へ預けられた物の共有台帳。
 * 景観へ集約された通常ガラクタも、所有者別の貢献量として由来を残す。
 */
public class VillageCommonDiscardData extends SavedData {
    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final String DATA_NAME = "understory_village_common_discard";

    private int schemaVersion = CURRENT_SCHEMA_VERSION;
    private final Map<UUID, OwnerContribution> contributions = new LinkedHashMap<>();
    private final Map<Long, String> aggregatePlacements = new LinkedHashMap<>();

    public static class OwnerContribution {
        private String ownerName = "";
        private int totalCount;
        private int physicalCount;
        private final Map<String, Integer> aggregateCounts = new LinkedHashMap<>();

        public String ownerName() {
            return ownerName;
        }

        public int totalCount() {
            return totalCount;
        }

        public int physicalCount() {
            return physicalCount;
        }

        public int aggregateCount(String category) {
            return Math.max(0, aggregateCounts.getOrDefault(category, 0));
        }

        public Map<String, Integer> aggregateCounts() {
            return java.util.Collections.unmodifiableMap(aggregateCounts);
        }

        private void recordAggregate(String name, String category, int count) {
            rememberName(name);
            totalCount = addSaturating(totalCount, count);
            aggregateCounts.put(category, addSaturating(aggregateCount(category), count));
        }

        private void recordPhysical(String name, int count) {
            rememberName(name);
            totalCount = addSaturating(totalCount, count);
            physicalCount = addSaturating(physicalCount, count);
        }

        private void rememberName(String name) {
            if (ownerName.isEmpty() && name != null) {
                ownerName = name;
            }
        }
    }

    public static VillageCommonDiscardData create() {
        return new VillageCommonDiscardData();
    }

    public static VillageCommonDiscardData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(factory(), DATA_NAME);
    }

    public static Factory<VillageCommonDiscardData> factory() {
        return new Factory<>(VillageCommonDiscardData::create, VillageCommonDiscardData::load);
    }

    public static VillageCommonDiscardData load(CompoundTag tag, HolderLookup.Provider registries) {
        VillageCommonDiscardData data = new VillageCommonDiscardData();
        data.schemaVersion = tag.contains("schema_version") ? tag.getInt("schema_version") : CURRENT_SCHEMA_VERSION;
        ListTag rows = tag.getList("contributions", Tag.TAG_COMPOUND);
        for (int i = 0; i < rows.size(); i++) {
            CompoundTag row = rows.getCompound(i);
            try {
                UUID owner = UUID.fromString(row.getString("player_uuid"));
                OwnerContribution contribution = new OwnerContribution();
                contribution.ownerName = row.getString("owner_name");
                contribution.totalCount = Math.max(0, row.getInt("total_count"));
                contribution.physicalCount = Math.max(0, row.getInt("physical_count"));
                ListTag aggregateRows = row.getList("aggregate_counts", Tag.TAG_COMPOUND);
                for (int j = 0; j < aggregateRows.size(); j++) {
                    CompoundTag aggregate = aggregateRows.getCompound(j);
                    String category = aggregate.getString("category");
                    int count = Math.max(0, aggregate.getInt("count"));
                    if (!category.isEmpty() && count > 0) {
                        contribution.aggregateCounts.put(category, count);
                    }
                }
                data.contributions.put(owner, contribution);
            } catch (IllegalArgumentException ignored) {
                // 壊れた1行だけで共同の捨て場全体を読み落とさない。
            }
        }
        ListTag placementRows = tag.getList("aggregate_placements", Tag.TAG_COMPOUND);
        for (int i = 0; i < placementRows.size(); i++) {
            CompoundTag row = placementRows.getCompound(i);
            String category = row.getString("category");
            if (!category.isEmpty()) {
                data.aggregatePlacements.put(row.getLong("pos"), category);
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("schema_version", schemaVersion);
        ListTag rows = new ListTag();
        for (Map.Entry<UUID, OwnerContribution> entry : contributions.entrySet()) {
            CompoundTag row = new CompoundTag();
            row.putString("player_uuid", entry.getKey().toString());
            row.putString("owner_name", entry.getValue().ownerName());
            row.putInt("total_count", entry.getValue().totalCount());
            row.putInt("physical_count", entry.getValue().physicalCount());
            ListTag aggregateRows = new ListTag();
            for (Map.Entry<String, Integer> aggregate : entry.getValue().aggregateCounts().entrySet()) {
                CompoundTag aggregateRow = new CompoundTag();
                aggregateRow.putString("category", aggregate.getKey());
                aggregateRow.putInt("count", aggregate.getValue());
                aggregateRows.add(aggregateRow);
            }
            row.put("aggregate_counts", aggregateRows);
            rows.add(row);
        }
        tag.put("contributions", rows);
        ListTag placementRows = new ListTag();
        for (Map.Entry<Long, String> placement : aggregatePlacements.entrySet()) {
            CompoundTag row = new CompoundTag();
            row.putLong("pos", placement.getKey());
            row.putString("category", placement.getValue());
            placementRows.add(row);
        }
        tag.put("aggregate_placements", placementRows);
        return tag;
    }

    /** 検証で、保存済みスナップショットの内容をこのインスタンスへ復元する。 */
    public void restoreFrom(CompoundTag tag, HolderLookup.Provider registries) {
        VillageCommonDiscardData snapshot = load(tag, registries);
        schemaVersion = snapshot.schemaVersion;
        contributions.clear();
        contributions.putAll(snapshot.contributions);
        aggregatePlacements.clear();
        aggregatePlacements.putAll(snapshot.aggregatePlacements);
        setDirty();
    }

    public void recordGarbage(UUID owner, String ownerName, String category, int count) {
        if (count <= 0 || category == null || category.isEmpty()) {
            return;
        }
        contributions.computeIfAbsent(owner, unused -> new OwnerContribution())
                .recordAggregate(ownerName, category, count);
        setDirty();
    }

    public void recordPhysical(UUID owner, String ownerName, int count) {
        if (count <= 0) {
            return;
        }
        contributions.computeIfAbsent(owner, unused -> new OwnerContribution())
                .recordPhysical(ownerName, count);
        setDirty();
    }

    public Map<UUID, OwnerContribution> contributions() {
        return java.util.Collections.unmodifiableMap(contributions);
    }

    public OwnerContribution contribution(UUID owner) {
        return contributions.getOrDefault(owner, new OwnerContribution());
    }


    /** 生成済みの集約景観位置。同種blockをプレイヤーが置いても生成物と取り違えないよう位置を正本にする。 */
    public void recordAggregatePlacement(BlockPos pos, String category) {
        if (pos == null || category == null || category.isEmpty()) {
            return;
        }
        aggregatePlacements.put(pos.asLong(), category);
        setDirty();
    }

    public Map<Long, String> aggregatePlacements() {
        return java.util.Collections.unmodifiableMap(aggregatePlacements);
    }

    /** 共同の捨て場の景観量。全員分を合算し、カテゴリごとの累積で収束させる。 */
    public Map<String, Integer> aggregateTotals() {
        Map<String, Integer> totals = new LinkedHashMap<>();
        for (OwnerContribution contribution : contributions.values()) {
            for (Map.Entry<String, Integer> entry : contribution.aggregateCounts().entrySet()) {
                totals.put(entry.getKey(), addSaturating(totals.getOrDefault(entry.getKey(), 0), entry.getValue()));
            }
        }
        return totals;
    }

    public int schemaVersion() {
        return schemaVersion;
    }

    private static int addSaturating(int current, int delta) {
        if (delta <= 0) {
            return Math.max(0, current);
        }
        long next = (long) Math.max(0, current) + delta;
        return next >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) next;
    }
}
