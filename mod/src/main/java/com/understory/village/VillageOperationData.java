package com.understory.village;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** S2-06：村施設の手入れ・巡回回数を持つ共有層台帳。進行権限はここへ置かない。 */
public class VillageOperationData extends SavedData {
    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final String DATA_NAME = "understory_village_operation";

    private int schemaVersion = CURRENT_SCHEMA_VERSION;
    private final Map<String, Integer> operationCounts = new LinkedHashMap<>();
    private String lastFacility = "";
    private long lastOperationGameTime = -1L;

    public static VillageOperationData create() {
        return new VillageOperationData();
    }

    public static VillageOperationData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(factory(), DATA_NAME);
    }

    public static VillageOperationData load(CompoundTag tag, HolderLookup.Provider registries) {
        VillageOperationData data = new VillageOperationData();
        data.schemaVersion = tag.contains("schema_version") ? tag.getInt("schema_version") : 0;
        CompoundTag counts = tag.getCompound("operation_counts");
        for (String key : counts.getAllKeys()) {
            data.operationCounts.put(key, counts.getInt(key));
        }
        data.lastFacility = tag.getString("last_facility");
        data.lastOperationGameTime = tag.getLong("last_operation_game_time");
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        schemaVersion = CURRENT_SCHEMA_VERSION;
        tag.putInt("schema_version", schemaVersion);
        CompoundTag counts = new CompoundTag();
        for (Map.Entry<String, Integer> entry : operationCounts.entrySet()) {
            counts.putInt(entry.getKey(), entry.getValue());
        }
        tag.put("operation_counts", counts);
        tag.putString("last_facility", lastFacility);
        tag.putLong("last_operation_game_time", lastOperationGameTime);
        return tag;
    }

    public void recordOperation(String facility, long gameTime) {
        operationCounts.merge(facility, 1, Integer::sum);
        lastFacility = facility;
        lastOperationGameTime = gameTime;
        setDirty();
    }

    public int count(String facility) {
        return operationCounts.getOrDefault(facility, 0);
    }

    public Map<String, Integer> counts() {
        return Collections.unmodifiableMap(operationCounts);
    }

    public String lastFacility() {
        return lastFacility;
    }

    public long lastOperationGameTime() {
        return lastOperationGameTime;
    }

    public int schemaVersion() {
        return schemaVersion;
    }

    public static Factory<VillageOperationData> factory() {
        return new Factory<>(VillageOperationData::create, VillageOperationData::load);
    }
}
