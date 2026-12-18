package com.understory.letter;

import com.understory.save.UnknownTagFields;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** C2-04：読まれなかった港の共有霧cell正本。個人霧状態は作らない。 */
public class UnreadHarborFogData extends SavedData {
    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final String DATA_NAME = "understory_unread_harbor_fog";

    private int schemaVersion = CURRENT_SCHEMA_VERSION;
    private boolean initialized;
    private boolean allCleared;
    private final Set<Long> clearedCells = new HashSet<>();
    private final Map<String, Integer> mobLetterCounts = new HashMap<>();
    private UnknownTagFields unknownFields = UnknownTagFields.empty();

    private static final Set<String> ROOT_KEYS = Set.of("schema_version", "initialized", "all_cleared", "cleared_cells", "mob_letter_counts");

    public static UnreadHarborFogData create() {
        return new UnreadHarborFogData();
    }

    public static UnreadHarborFogData load(CompoundTag tag, HolderLookup.Provider registries) {
        UnreadHarborFogData data = new UnreadHarborFogData();
        data.unknownFields = UnknownTagFields.capture(tag, ROOT_KEYS);
        int loadedVersion = tag.contains("schema_version") ? tag.getInt("schema_version") : 1;
        data.schemaVersion = Math.max(loadedVersion, CURRENT_SCHEMA_VERSION);
        data.initialized = tag.getBoolean("initialized");
        data.allCleared = tag.getBoolean("all_cleared");
        ListTag rows = tag.getList("cleared_cells", Tag.TAG_COMPOUND);
        for (int i = 0; i < rows.size(); i++) {
            CompoundTag row = rows.getCompound(i);
            if (!row.contains("cell_x") || !row.contains("cell_z")) {
                continue;
            }
            data.clearedCells.add(key(row.getInt("cell_x"), row.getInt("cell_z")));
        }
        ListTag countRows = tag.getList("mob_letter_counts", Tag.TAG_COMPOUND);
        for (int i = 0; i < countRows.size(); i++) {
            CompoundTag row = countRows.getCompound(i);
            String zone = row.getString("zone");
            int count = row.getInt("count");
            if (!zone.isEmpty() && count > 0) {
                data.mobLetterCounts.put(zone, Math.min(count, 1024));
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("schema_version", schemaVersion);
        tag.putBoolean("initialized", initialized);
        tag.putBoolean("all_cleared", allCleared);
        ListTag rows = new ListTag();
        for (long cellKey : clearedCells) {
            CompoundTag row = new CompoundTag();
            row.putInt("cell_x", cellX(cellKey));
            row.putInt("cell_z", cellZ(cellKey));
            rows.add(row);
        }
        tag.put("cleared_cells", rows);
        ListTag countRows = new ListTag();
        for (Map.Entry<String, Integer> entry : mobLetterCounts.entrySet()) {
            if (entry.getValue() <= 0) {
                continue;
            }
            CompoundTag row = new CompoundTag();
            row.putString("zone", entry.getKey());
            row.putInt("count", entry.getValue());
            countRows.add(row);
        }
        tag.put("mob_letter_counts", countRows);
        unknownFields.mergeInto(tag);
        return tag;
    }

    public static long key(int cellX, int cellZ) {
        return ((long) cellX << 32) | (cellZ & 0xFFFFFFFFL);
    }

    public static int cellX(long key) {
        return (int) (key >> 32);
    }

    public static int cellZ(long key) {
        return (int) key;
    }

    public boolean initialized() {
        return initialized;
    }

    public void setInitialized(boolean initialized) {
        this.initialized = initialized;
        setDirty();
    }

    public boolean allCleared() {
        return allCleared;
    }

    public void setAllCleared(boolean allCleared) {
        this.allCleared = allCleared;
        setDirty();
    }

    public boolean isCleared(int cellX, int cellZ) {
        return allCleared || clearedCells.contains(key(cellX, cellZ));
    }

    public boolean markCleared(int cellX, int cellZ) {
        if (allCleared) {
            return false;
        }
        boolean added = clearedCells.add(key(cellX, cellZ));
        if (added) {
            setDirty();
        }
        return added;
    }

    /** mob由来の静止手紙数はchunk読込状態へ依存しない台帳で数える。 */
    public int mobLetterCount(String zoneId) {
        return mobLetterCounts.getOrDefault(zoneId, 0);
    }

    public void incrementMobLetterCount(String zoneId) {
        if (zoneId == null || zoneId.isEmpty()) {
            return;
        }
        mobLetterCounts.put(zoneId, Math.min(1024, mobLetterCount(zoneId) + 1));
        setDirty();
    }

    public void decrementMobLetterCount(String zoneId) {
        if (zoneId == null || zoneId.isEmpty()) {
            return;
        }
        int next = mobLetterCount(zoneId) - 1;
        if (next <= 0) {
            mobLetterCounts.remove(zoneId);
        } else {
            mobLetterCounts.put(zoneId, next);
        }
        setDirty();
    }

    public int schemaVersionForVerification() {
        return schemaVersion;
    }

    public Set<Long> clearedCellsView() {
        return Collections.unmodifiableSet(clearedCells);
    }

    /** 検証worldを検査前の状態へ戻すためのrestore。本番schema migrationではloadだけを使う。 */
    public void restoreFrom(CompoundTag tag, HolderLookup.Provider registries) {
        UnreadHarborFogData snapshot = load(tag, registries);
        schemaVersion = snapshot.schemaVersion;
        initialized = snapshot.initialized;
        allCleared = snapshot.allCleared;
        unknownFields = snapshot.unknownFields;
        clearedCells.clear();
        clearedCells.addAll(snapshot.clearedCells);
        mobLetterCounts.clear();
        mobLetterCounts.putAll(snapshot.mobLetterCounts);
        setDirty();
    }

    public static Factory<UnreadHarborFogData> factory() {
        return new Factory<>(UnreadHarborFogData::create, UnreadHarborFogData::load);
    }
}
