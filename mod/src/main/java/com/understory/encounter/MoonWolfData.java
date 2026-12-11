package com.understory.encounter;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** VS-25：月欠狼の共有戦闘状態。実体ではなくこの SavedData を正本にする。 */
public class MoonWolfData extends SavedData {
    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final String DATA_NAME = "understory_moon_wolf";

    public enum CombatState {
        PATROL,
        ENGAGED,
        INTERLUDE,
        RETURNING_LIGHT,
        COMPLETED;

        public static CombatState byName(String name) {
            for (CombatState state : values()) {
                if (state.name().equalsIgnoreCase(name)) {
                    return state;
                }
            }
            return PATROL;
        }
    }

    public enum ElderStage {
        NONE,
        ENTRANCE,
        MOVING,
        EDGE;

        public static ElderStage byName(String name) {
            for (ElderStage stage : values()) {
                if (stage.name().equalsIgnoreCase(name)) {
                    return stage;
                }
            }
            return NONE;
        }
    }

    private int schemaVersion = CURRENT_SCHEMA_VERSION;
    private CombatState state = CombatState.PATROL;
    private String entityUuid = "";
    private final LinkedHashSet<UUID> participants = new LinkedHashSet<>();
    private float savedHealth = -1.0F;
    private float scaledMaxHealth = 200.0F;
    private int chargeStage;
    private int lastChargedWindowSerial;
    private ElderStage elderStage = ElderStage.NONE;
    private int elderMoveTicks;
    private long emptySinceGameTime = -1L;
    private long combatStartedGameTime;
    private long completedAtGameTime;
    private int returnLightTicks;
    private double returnStartX;
    private double returnStartY;
    private double returnStartZ;
    private final LinkedHashSet<UUID> pendingRewards = new LinkedHashSet<>();
    private final LinkedHashSet<UUID> rewardedParticipants = new LinkedHashSet<>();

    public static MoonWolfData create() {
        return new MoonWolfData();
    }

    public static MoonWolfData load(CompoundTag tag, HolderLookup.Provider registries) {
        MoonWolfData data = new MoonWolfData();
        data.schemaVersion = tag.contains("schema_version") ? tag.getInt("schema_version") : CURRENT_SCHEMA_VERSION;
        data.state = CombatState.byName(tag.getString("state"));
        data.entityUuid = tag.getString("entity_uuid");
        readUuidSet(tag, "participants", data.participants);
        data.savedHealth = tag.contains("saved_health") ? tag.getFloat("saved_health") : -1.0F;
        data.scaledMaxHealth = tag.contains("scaled_max_health") ? tag.getFloat("scaled_max_health") : 200.0F;
        data.chargeStage = tag.getInt("charge_stage");
        data.lastChargedWindowSerial = tag.getInt("last_charged_window_serial");
        data.elderStage = ElderStage.byName(tag.getString("elder_stage"));
        data.elderMoveTicks = tag.getInt("elder_move_ticks");
        data.emptySinceGameTime = tag.contains("empty_since") ? tag.getLong("empty_since") : -1L;
        data.combatStartedGameTime = tag.getLong("combat_started_at");
        data.completedAtGameTime = tag.getLong("completed_at");
        data.returnLightTicks = tag.getInt("return_light_ticks");
        data.returnStartX = tag.getDouble("return_start_x");
        data.returnStartY = tag.getDouble("return_start_y");
        data.returnStartZ = tag.getDouble("return_start_z");
        readUuidSet(tag, "pending_rewards", data.pendingRewards);
        readUuidSet(tag, "rewarded_participants", data.rewardedParticipants);
        return data;
    }

    private static void readUuidSet(CompoundTag tag, String key, LinkedHashSet<UUID> out) {
        ListTag rows = tag.getList(key, Tag.TAG_STRING);
        for (int i = 0; i < rows.size(); i++) {
            try {
                out.add(UUID.fromString(rows.getString(i)));
            } catch (IllegalArgumentException ignored) {
                // 壊れた参加者1件で戦闘状態全体を失わない。
            }
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("schema_version", schemaVersion);
        tag.putString("state", state.name().toLowerCase(java.util.Locale.ROOT));
        tag.putString("entity_uuid", entityUuid);
        writeUuidSet(tag, "participants", participants);
        tag.putFloat("saved_health", savedHealth);
        tag.putFloat("scaled_max_health", scaledMaxHealth);
        tag.putInt("charge_stage", chargeStage);
        tag.putInt("last_charged_window_serial", lastChargedWindowSerial);
        tag.putString("elder_stage", elderStage.name().toLowerCase(java.util.Locale.ROOT));
        tag.putInt("elder_move_ticks", elderMoveTicks);
        if (emptySinceGameTime >= 0L) {
            tag.putLong("empty_since", emptySinceGameTime);
        }
        tag.putLong("combat_started_at", combatStartedGameTime);
        tag.putLong("completed_at", completedAtGameTime);
        tag.putInt("return_light_ticks", returnLightTicks);
        tag.putDouble("return_start_x", returnStartX);
        tag.putDouble("return_start_y", returnStartY);
        tag.putDouble("return_start_z", returnStartZ);
        writeUuidSet(tag, "pending_rewards", pendingRewards);
        writeUuidSet(tag, "rewarded_participants", rewardedParticipants);
        return tag;
    }

    private static void writeUuidSet(CompoundTag tag, String key, Set<UUID> values) {
        ListTag rows = new ListTag();
        for (UUID value : values) {
            rows.add(StringTag.valueOf(value.toString()));
        }
        tag.put(key, rows);
    }

    public CombatState state() { return state; }
    public void state(CombatState next) {
        if (state != next) {
            state = next;
            setDirty();
        }
    }

    public String entityUuid() { return entityUuid; }
    public Optional<UUID> entityUuidParsed() {
        if (entityUuid.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(entityUuid));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
    public void entityUuid(UUID uuid) {
        String next = uuid.toString();
        if (!next.equals(entityUuid)) {
            entityUuid = next;
            setDirty();
        }
    }
    public void clearEntityUuid() {
        if (!entityUuid.isEmpty()) {
            entityUuid = "";
            setDirty();
        }
    }

    public Set<UUID> participants() { return java.util.Collections.unmodifiableSet(participants); }
    public int participantCount() { return Math.max(1, participants.size()); }
    public boolean addParticipant(UUID uuid) {
        boolean added = participants.add(uuid);
        if (added) {
            setDirty();
        }
        return added;
    }
    public boolean isParticipant(UUID uuid) { return participants.contains(uuid); }
    public void clearParticipants() {
        if (!participants.isEmpty()) {
            participants.clear();
            setDirty();
        }
    }

    public float savedHealth() { return savedHealth; }
    public void savedHealth(float value) {
        if (savedHealth != value) {
            savedHealth = value;
            setDirty();
        }
    }
    public float scaledMaxHealth() { return scaledMaxHealth; }
    public void scaledMaxHealth(float value) {
        if (scaledMaxHealth != value) {
            scaledMaxHealth = value;
            setDirty();
        }
    }

    public int chargeStage() { return chargeStage; }
    public void chargeStage(int value) {
        value = Math.max(0, Math.min(3, value));
        if (chargeStage != value) {
            chargeStage = value;
            setDirty();
        }
    }
    public int lastChargedWindowSerial() { return lastChargedWindowSerial; }
    public void lastChargedWindowSerial(int value) {
        if (lastChargedWindowSerial != value) {
            lastChargedWindowSerial = value;
            setDirty();
        }
    }

    public ElderStage elderStage() { return elderStage; }
    public void elderStage(ElderStage value) {
        if (elderStage != value) {
            elderStage = value;
            setDirty();
        }
    }
    public int elderMoveTicks() { return elderMoveTicks; }
    public void elderMoveTicks(int value) {
        if (elderMoveTicks != value) {
            elderMoveTicks = Math.max(0, value);
            setDirty();
        }
    }

    public long emptySinceGameTime() { return emptySinceGameTime; }
    public void emptySinceGameTime(long value) {
        if (emptySinceGameTime != value) {
            emptySinceGameTime = value;
            setDirty();
        }
    }
    public long combatStartedGameTime() { return combatStartedGameTime; }
    public void combatStartedGameTime(long value) {
        if (combatStartedGameTime != value) {
            combatStartedGameTime = value;
            setDirty();
        }
    }
    public long completedAtGameTime() { return completedAtGameTime; }
    public void completedAtGameTime(long value) {
        if (completedAtGameTime != value) {
            completedAtGameTime = value;
            setDirty();
        }
    }

    public int returnLightTicks() { return returnLightTicks; }
    public void returnLightTicks(int value) {
        if (returnLightTicks != value) {
            returnLightTicks = Math.max(0, value);
            setDirty();
        }
    }
    public double returnStartX() { return returnStartX; }
    public double returnStartY() { return returnStartY; }
    public double returnStartZ() { return returnStartZ; }
    public void returnStart(double x, double y, double z) {
        returnStartX = x;
        returnStartY = y;
        returnStartZ = z;
        setDirty();
    }

    public Set<UUID> pendingRewards() { return java.util.Collections.unmodifiableSet(pendingRewards); }
    public void addPendingReward(UUID uuid) {
        if (!rewardedParticipants.contains(uuid) && pendingRewards.add(uuid)) {
            setDirty();
        }
    }
    public void removePendingReward(UUID uuid) {
        if (pendingRewards.remove(uuid)) {
            setDirty();
        }
    }
    public boolean isRewarded(UUID uuid) { return rewardedParticipants.contains(uuid); }
    public void markRewarded(UUID uuid) {
        pendingRewards.remove(uuid);
        if (rewardedParticipants.add(uuid)) {
            setDirty();
        } else {
            setDirty();
        }
    }

    public void rewindCombat() {
        state = CombatState.PATROL;
        participants.clear();
        chargeStage = 0;
        lastChargedWindowSerial = 0;
        elderStage = ElderStage.NONE;
        elderMoveTicks = 0;
        emptySinceGameTime = -1L;
        combatStartedGameTime = 0L;
        returnLightTicks = 0;
        returnStart(0.0D, 0.0D, 0.0D);
        scaledMaxHealth = 200.0F;
        savedHealth = scaledMaxHealth;
        setDirty();
    }

    public void resetForTest() {
        schemaVersion = CURRENT_SCHEMA_VERSION;
        rewindCombat();
        entityUuid = "";
        completedAtGameTime = 0L;
        pendingRewards.clear();
        rewardedParticipants.clear();
        setDirty();
    }

    public void restoreFrom(CompoundTag tag, HolderLookup.Provider registries) {
        MoonWolfData snapshot = load(tag, registries);
        schemaVersion = snapshot.schemaVersion;
        state = snapshot.state;
        entityUuid = snapshot.entityUuid;
        participants.clear();
        participants.addAll(snapshot.participants);
        savedHealth = snapshot.savedHealth;
        scaledMaxHealth = snapshot.scaledMaxHealth;
        chargeStage = snapshot.chargeStage;
        lastChargedWindowSerial = snapshot.lastChargedWindowSerial;
        elderStage = snapshot.elderStage;
        elderMoveTicks = snapshot.elderMoveTicks;
        emptySinceGameTime = snapshot.emptySinceGameTime;
        combatStartedGameTime = snapshot.combatStartedGameTime;
        completedAtGameTime = snapshot.completedAtGameTime;
        returnLightTicks = snapshot.returnLightTicks;
        returnStartX = snapshot.returnStartX;
        returnStartY = snapshot.returnStartY;
        returnStartZ = snapshot.returnStartZ;
        pendingRewards.clear();
        pendingRewards.addAll(snapshot.pendingRewards);
        rewardedParticipants.clear();
        rewardedParticipants.addAll(snapshot.rewardedParticipants);
        setDirty();
    }

    public static Factory<MoonWolfData> factory() {
        return new Factory<>(MoonWolfData::create, MoonWolfData::load);
    }
}
