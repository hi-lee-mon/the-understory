package com.understory.encounter;

import com.understory.content.PlacementIdMigration;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** VS-21：窪地の没腐の塊の論理状態。実体検索ではなくこの共有台帳を正本にする。 */
public class SmallEncounterData extends SavedData {
    public static final int CURRENT_SCHEMA_VERSION = 2;
    public static final String DATA_NAME = "understory_small_encounter";

    private int schemaVersion = CURRENT_SCHEMA_VERSION;
    private EncounterStateMachine.Phase phase = EncounterStateMachine.Phase.WAITING;
    private int phaseTicks;
    private String coreDeliveryId = "";
    private boolean fallbackCore;
    private boolean fallbackCompleted;
    private String entityUuid = "";
    private final List<UUID> participants = new ArrayList<>();
    private float savedHealth = -1.0F;
    private float scaledMaxHealth = 30.0F;
    private long exposedAtGameTime;
    private long emptySinceGameTime = -1L;
    private boolean unfinished;
    private String completedBy = "";
    private long completedAtGameTime;
    private long lastCompassGameTime;

    public static SmallEncounterData create() {
        return new SmallEncounterData();
    }

    public static SmallEncounterData load(CompoundTag tag, HolderLookup.Provider registries) {
        SmallEncounterData data = new SmallEncounterData();
        int storedSchemaVersion = tag.contains("schema_version") ? tag.getInt("schema_version") : CURRENT_SCHEMA_VERSION;
        data.schemaVersion = Math.max(storedSchemaVersion, CURRENT_SCHEMA_VERSION);
        data.phase = EncounterStateMachine.Phase.byName(tag.getString("phase"));
        data.phaseTicks = tag.getInt("phase_ticks");
        data.coreDeliveryId = PlacementIdMigration.canonicalize(tag.getString("core_delivery_id"));
        data.fallbackCore = tag.getBoolean("fallback_core");
        data.fallbackCompleted = tag.getBoolean("fallback_completed");
        data.entityUuid = tag.getString("entity_uuid");
        data.savedHealth = tag.contains("saved_health") ? tag.getFloat("saved_health") : -1.0F;
        data.scaledMaxHealth = tag.contains("scaled_max_health") ? tag.getFloat("scaled_max_health") : 30.0F;
        data.exposedAtGameTime = tag.getLong("exposed_at");
        data.emptySinceGameTime = tag.contains("empty_since") ? tag.getLong("empty_since") : -1L;
        data.unfinished = tag.getBoolean("unfinished");
        data.completedBy = tag.getString("completed_by");
        data.completedAtGameTime = tag.getLong("completed_at");
        data.lastCompassGameTime = tag.getLong("last_compass_at");
        ListTag rows = tag.getList("participants", Tag.TAG_STRING);
        for (int i = 0; i < rows.size(); i++) {
            try {
                data.participants.add(UUID.fromString(rows.getString(i)));
            } catch (IllegalArgumentException ignored) {
                // 壊れた参加者1件で遭遇状態全体を失わない。
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("schema_version", schemaVersion);
        tag.putString("phase", phase.name().toLowerCase(java.util.Locale.ROOT));
        tag.putInt("phase_ticks", phaseTicks);
        tag.putString("core_delivery_id", coreDeliveryId);
        tag.putBoolean("fallback_core", fallbackCore);
        tag.putBoolean("fallback_completed", fallbackCompleted);
        tag.putString("entity_uuid", entityUuid);
        tag.putFloat("saved_health", savedHealth);
        tag.putFloat("scaled_max_health", scaledMaxHealth);
        tag.putLong("exposed_at", exposedAtGameTime);
        if (emptySinceGameTime >= 0L) {
            tag.putLong("empty_since", emptySinceGameTime);
        }
        tag.putBoolean("unfinished", unfinished);
        tag.putString("completed_by", completedBy);
        tag.putLong("completed_at", completedAtGameTime);
        tag.putLong("last_compass_at", lastCompassGameTime);
        ListTag rows = new ListTag();
        for (UUID participant : participants) {
            rows.add(StringTag.valueOf(participant.toString()));
        }
        tag.put("participants", rows);
        return tag;
    }

    public EncounterStateMachine.Phase phase() { return phase; }
    public int phaseTicks() { return phaseTicks; }

    public void transition(EncounterStateMachine.Phase next) {
        if (phase != next) {
            phase = next;
            phaseTicks = 0;
            setDirty();
        }
    }

    public void tickPhase() {
        phaseTicks++;
        if (phaseTicks % 20 == 0) {
            setDirty();
        }
    }

    public String coreDeliveryId() { return coreDeliveryId; }
    public boolean hasCoreDelivery() { return !coreDeliveryId.isEmpty(); }
    public boolean fallbackCore() { return fallbackCore; }
    public boolean fallbackCompleted() { return fallbackCompleted; }
    public void selectDeliveryCore(String id) {
        coreDeliveryId = id;
        fallbackCore = false;
        resetRun();
    }
    public void selectFallbackCore() {
        coreDeliveryId = "";
        fallbackCore = true;
        resetRun();
    }
    public void clearCore() {
        coreDeliveryId = "";
        fallbackCore = false;
    }
    private void resetRun() {
        participants.clear();
        savedHealth = -1.0F;
        scaledMaxHealth = 30.0F;
        exposedAtGameTime = 0L;
        emptySinceGameTime = -1L;
        unfinished = false;
        completedBy = "";
        completedAtGameTime = 0L;
        entityUuid = "";
        setDirty();
    }
    public void markFallbackCompleted() { fallbackCompleted = true; setDirty(); }

    public String entityUuid() { return entityUuid; }
    public Optional<UUID> entityUuidParsed() {
        if (entityUuid.isEmpty()) return Optional.empty();
        try { return Optional.of(UUID.fromString(entityUuid)); } catch (IllegalArgumentException e) { return Optional.empty(); }
    }
    public void entityUuid(UUID uuid) { entityUuid = uuid.toString(); setDirty(); }

    public List<UUID> participants() { return List.copyOf(participants); }
    public boolean addParticipant(UUID uuid) {
        if (participants.contains(uuid)) return false;
        participants.add(uuid);
        setDirty();
        return true;
    }
    public boolean isParticipant(UUID uuid) { return participants.contains(uuid); }
    public int participantCount() { return Math.max(1, participants.size()); }

    public float savedHealth() { return savedHealth; }
    public void savedHealth(float value) { savedHealth = value; setDirty(); }
    public float scaledMaxHealth() { return scaledMaxHealth; }
    public void scaledMaxHealth(float value) { scaledMaxHealth = value; setDirty(); }

    public long exposedAtGameTime() { return exposedAtGameTime; }
    public void exposedAtGameTime(long value) { exposedAtGameTime = value; setDirty(); }
    public long emptySinceGameTime() { return emptySinceGameTime; }
    public void emptySinceGameTime(long value) { emptySinceGameTime = value; setDirty(); }

    public boolean unfinished() { return unfinished; }
    public void unfinished(boolean value) { unfinished = value; setDirty(); }

    public String completedBy() { return completedBy; }
    public void completedBy(UUID uuid) { completedBy = uuid.toString(); setDirty(); }
    public long completedAtGameTime() { return completedAtGameTime; }
    public void completedAtGameTime(long value) { completedAtGameTime = value; setDirty(); }
    public long lastCompassGameTime() { return lastCompassGameTime; }
    public void lastCompassGameTime(long value) { lastCompassGameTime = value; setDirty(); }

    /** 検証・移行用に保存済み状態をこの台帳へ復元する。 */
    public void restoreFrom(CompoundTag tag, HolderLookup.Provider registries) {
        SmallEncounterData snapshot = load(tag, registries);
        schemaVersion = snapshot.schemaVersion;
        phase = snapshot.phase;
        phaseTicks = snapshot.phaseTicks;
        coreDeliveryId = snapshot.coreDeliveryId;
        fallbackCore = snapshot.fallbackCore;
        fallbackCompleted = snapshot.fallbackCompleted;
        entityUuid = snapshot.entityUuid;
        participants.clear();
        participants.addAll(snapshot.participants);
        savedHealth = snapshot.savedHealth;
        scaledMaxHealth = snapshot.scaledMaxHealth;
        exposedAtGameTime = snapshot.exposedAtGameTime;
        emptySinceGameTime = snapshot.emptySinceGameTime;
        unfinished = snapshot.unfinished;
        completedBy = snapshot.completedBy;
        completedAtGameTime = snapshot.completedAtGameTime;
        lastCompassGameTime = snapshot.lastCompassGameTime;
        setDirty();
    }

    /** 検証が独立して遭遇を作れるよう、現在の論理遭遇だけを初期化する。 */
    public void resetForTest() {
        schemaVersion = CURRENT_SCHEMA_VERSION;
        phase = EncounterStateMachine.Phase.WAITING;
        phaseTicks = 0;
        coreDeliveryId = "";
        fallbackCore = false;
        fallbackCompleted = false;
        entityUuid = "";
        participants.clear();
        savedHealth = -1.0F;
        scaledMaxHealth = 30.0F;
        exposedAtGameTime = 0L;
        emptySinceGameTime = -1L;
        unfinished = false;
        completedBy = "";
        completedAtGameTime = 0L;
        lastCompassGameTime = 0L;
        setDirty();
    }

    public static Factory<SmallEncounterData> factory() {
        return new Factory<>(SmallEncounterData::create, SmallEncounterData::load);
    }
}
