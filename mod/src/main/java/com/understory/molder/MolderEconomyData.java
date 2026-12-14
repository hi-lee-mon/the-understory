package com.understory.molder;

import com.understory.TheUnderstory;
import com.understory.content.PlacementIdMigration;
import com.understory.encounter.EncounterStateMachine;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** S2-02：住人敵対化と素材の精の共有事実。没腐度そのものはここへ置かず、結果だけを残す。 */
public class MolderEconomyData extends SavedData {
    public static final String DATA_NAME = "understory_molder_economy";
    public static final int CURRENT_SCHEMA_VERSION = 2;

    private int schemaVersion = CURRENT_SCHEMA_VERSION;
    private final Map<String, CreatureRecord> creatures = new LinkedHashMap<>();

    public static class CreatureRecord {
        public String id = "";
        public String kind = "";
        public long pos = 0L;
        public UUID entityUuid;
        public EncounterStateMachine.Phase phase = EncounterStateMachine.Phase.WAITING;
        public UUID stilledBy;
        public long stilledAtGameTime;
        public boolean decayedHostile;
        public final Map<String, Integer> attackCounts = new LinkedHashMap<>();

        public int attackCount(UUID playerId) {
            return attackCounts.getOrDefault(playerId.toString(), 0);
        }

        public int incrementAttack(UUID playerId) {
            String key = playerId.toString();
            int next = attackCount(playerId) + 1;
            attackCounts.put(key, next);
            return next;
        }
    }

    public static MolderEconomyData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(factory(), DATA_NAME);
    }

    public static SavedData.Factory<MolderEconomyData> factory() {
        return new SavedData.Factory<>(MolderEconomyData::new, MolderEconomyData::load, null);
    }

    public static MolderEconomyData load(CompoundTag tag, HolderLookup.Provider registries) {
        MolderEconomyData data = new MolderEconomyData();
        data.schemaVersion = Math.max(tag.getInt("schema_version"), CURRENT_SCHEMA_VERSION);
        Map<String, Boolean> canonicalSources = new LinkedHashMap<>();
        ListTag rows = tag.getList("creatures", Tag.TAG_COMPOUND);
        for (int i = 0; i < rows.size(); i++) {
            CompoundTag row = rows.getCompound(i);
            CreatureRecord record = new CreatureRecord();
            String storedId = row.getString("id");
            record.id = PlacementIdMigration.canonicalize(storedId);
            boolean canonicalSource = record.id.equals(storedId);
            record.kind = row.getString("kind");
            record.pos = row.getLong("pos");
            if (row.hasUUID("entity")) {
                record.entityUuid = row.getUUID("entity");
            }
            record.phase = EncounterStateMachine.Phase.byName(row.getString("phase"));
            if (row.hasUUID("stilled_by")) {
                record.stilledBy = row.getUUID("stilled_by");
            }
            record.stilledAtGameTime = row.getLong("stilled_at");
            record.decayedHostile = row.getBoolean("decayed_hostile");
            CompoundTag attacks = row.getCompound("attacks");
            for (String key : attacks.getAllKeys()) {
                record.attackCounts.put(key, attacks.getInt(key));
            }
            if (!record.id.isEmpty()) {
                CreatureRecord existing = data.creatures.get(record.id);
                if (existing == null) {
                    data.creatures.put(record.id, record);
                    canonicalSources.put(record.id, canonicalSource);
                } else {
                    mergeCreatureRecord(record.id, existing, record,
                            canonicalSources.getOrDefault(record.id, true), canonicalSource);
                    canonicalSources.put(record.id, canonicalSources.getOrDefault(record.id, true) || canonicalSource);
                }
            }
        }
        return data;
    }

    /** v2 migration：住人配置IDの旧rowとcanonical rowを1件へ畳む。scalarはcanonical row、攻撃回数はUUIDごとの大きい方。 */
    private static void mergeCreatureRecord(String id, CreatureRecord target, CreatureRecord incoming,
                                            boolean targetCanonicalSource, boolean incomingCanonicalSource) {
        boolean diverged = !target.kind.equals(incoming.kind)
                || target.pos != incoming.pos
                || !java.util.Objects.equals(target.entityUuid, incoming.entityUuid)
                || target.phase != incoming.phase
                || !java.util.Objects.equals(target.stilledBy, incoming.stilledBy)
                || target.stilledAtGameTime != incoming.stilledAtGameTime
                || target.decayedHostile != incoming.decayedHostile
                || !target.attackCounts.equals(incoming.attackCounts);
        if (diverged) {
            TheUnderstory.LOGGER.warn("Molder economy migration merged diverged creature rows for {} (canonical row preferred)", id);
        }
        if (incomingCanonicalSource && !targetCanonicalSource) {
            target.kind = incoming.kind;
            target.pos = incoming.pos;
            target.entityUuid = incoming.entityUuid;
            target.phase = incoming.phase;
            target.stilledBy = incoming.stilledBy;
            target.stilledAtGameTime = incoming.stilledAtGameTime;
            target.decayedHostile = incoming.decayedHostile;
        }
        for (Map.Entry<String, Integer> entry : incoming.attackCounts.entrySet()) {
            target.attackCounts.merge(entry.getKey(), entry.getValue(), Math::max);
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("schema_version", schemaVersion);
        ListTag rows = new ListTag();
        for (CreatureRecord record : creatures.values()) {
            CompoundTag row = new CompoundTag();
            row.putString("id", record.id);
            row.putString("kind", record.kind);
            row.putLong("pos", record.pos);
            if (record.entityUuid != null) {
                row.putUUID("entity", record.entityUuid);
            }
            row.putString("phase", record.phase.name().toLowerCase(java.util.Locale.ROOT));
            if (record.stilledBy != null) {
                row.putUUID("stilled_by", record.stilledBy);
            }
            row.putLong("stilled_at", record.stilledAtGameTime);
            row.putBoolean("decayed_hostile", record.decayedHostile);
            CompoundTag attacks = new CompoundTag();
            for (Map.Entry<String, Integer> entry : record.attackCounts.entrySet()) {
                attacks.putInt(entry.getKey(), entry.getValue());
            }
            row.put("attacks", attacks);
            rows.add(row);
        }
        tag.put("creatures", rows);
        return tag;
    }

    public CreatureRecord creature(String id, String kind, long pos) {
        CreatureRecord record = creatures.computeIfAbsent(id, key -> {
            CreatureRecord created = new CreatureRecord();
            created.id = key;
            created.kind = kind;
            created.pos = pos;
            return created;
        });
        if (record.kind.isEmpty()) {
            record.kind = kind;
        }
        if (record.pos == 0L) {
            record.pos = pos;
        }
        return record;
    }

    public Map<String, CreatureRecord> creatures() {
        return creatures;
    }

    public List<CreatureRecord> creaturesOfKind(String kind) {
        List<CreatureRecord> result = new ArrayList<>();
        for (CreatureRecord record : creatures.values()) {
            if (kind.equals(record.kind)) {
                result.add(record);
            }
        }
        return result;
    }

    public void touch() {
        setDirty();
    }

    public void restoreFrom(CompoundTag tag, HolderLookup.Provider registries) {
        MolderEconomyData snapshot = load(tag, registries);
        schemaVersion = snapshot.schemaVersion;
        creatures.clear();
        creatures.putAll(snapshot.creatures);
        setDirty();
    }
}
