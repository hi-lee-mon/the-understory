package com.understory.encounter;

import com.understory.save.UnknownTagFields;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** C2-05：未読の座礁船の共有encounter正本。実体や絶対tickではなく、このSavedDataを再起動後の再構成起点にする。 */
public class UnreadShipEncounterData extends SavedData {
    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final String DATA_NAME = "understory_unread_ship_encounter";

    private static final Set<String> ROOT_KEYS = Set.of(
            "schema_version", "state", "paused_state", "state_ticks", "p1_progress", "p2_progress",
            "p1_requirement_cache", "p2_requirement_cache", "max_participants", "participants",
            "wave_index", "wave_ticks_remaining", "wave_seed", "pending_mailbag_ticks", "pending_swarm_ticks",
            "empty_since", "intermission_started_at", "last_rewind_phase", "supply_letters", "p3_letter_state", "f11_carrier", "f11_entity_uuid",
            "core_entity_uuid", "armor_visual_generation", "cargo_blockade_placed", "completed_at",
            "pending_rewards", "rewarded_participants", "last_intermission_cause", "guide_shown",
            "attempt_started_at", "attempt_active");

    public enum EncounterState {
        IDLE,
        ENGAGED,
        P1,
        P2,
        P3_OPEN,
        DELIVERABLE,
        COMPLETED,
        INTERMISSION;

        public static EncounterState byName(String name) {
            for (EncounterState state : values()) {
                if (state.name().equalsIgnoreCase(name)) {
                    return state;
                }
            }
            return IDLE;
        }

        public boolean combatActive() {
            return this == ENGAGED || this == P1 || this == P2 || this == P3_OPEN || this == DELIVERABLE;
        }
    }

    public enum P3LetterState {
        NOT_SPAWNED,
        IN_CARGO,
        CARRIED,
        DELIVERED;

        public static P3LetterState byName(String name) {
            for (P3LetterState state : values()) {
                if (state.name().equalsIgnoreCase(name)) {
                    return state;
                }
            }
            return NOT_SPAWNED;
        }
    }

    public record SupplyLetter(UUID uuid, int x, int y, int z, int waveIndex) {
        private static SupplyLetter load(CompoundTag tag) {
            try {
                return new SupplyLetter(UUID.fromString(tag.getString("uuid")),
                        tag.getInt("x"), tag.getInt("y"), tag.getInt("z"), tag.getInt("wave"));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }

        private CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putString("uuid", uuid.toString());
            tag.putInt("x", x);
            tag.putInt("y", y);
            tag.putInt("z", z);
            tag.putInt("wave", waveIndex);
            return tag;
        }
    }

    private int schemaVersion = CURRENT_SCHEMA_VERSION;
    private EncounterState state = EncounterState.IDLE;
    private EncounterState pausedState = EncounterState.P1;
    private int stateTicks;
    private int p1Progress;
    private int p2Progress;
    private int p1RequirementCache = 10;
    private int p2RequirementCache = 15;
    private int maxParticipants;
    private final LinkedHashSet<UUID> participants = new LinkedHashSet<>();
    private int waveIndex;
    private int waveTicksRemaining = 30;
    private long waveSeed = 20261218L;
    private int pendingMailbagTicks = -1;
    private int pendingSwarmTicks = -1;
    private long emptySinceGameTime = -1L;
    private long intermissionStartedGameTime = -1L;
    private String lastRewindPhase = "";
    private final LinkedHashMap<UUID, SupplyLetter> supplyLetters = new LinkedHashMap<>();
    private P3LetterState p3LetterState = P3LetterState.NOT_SPAWNED;
    private String f11Carrier = "";
    private String f11EntityUuid = "";
    private String coreEntityUuid = "";
    private int armorVisualGeneration;
    private boolean cargoBlockadePlaced;
    private long completedAtGameTime;
    private final LinkedHashSet<UUID> pendingRewards = new LinkedHashSet<>();
    private final LinkedHashSet<UUID> rewardedParticipants = new LinkedHashSet<>();
    private String lastIntermissionCause = "";
    private final LinkedHashSet<UUID> guideShown = new LinkedHashSet<>();
    private long attemptStartedGameTime;
    private boolean attemptActive;
    private UnknownTagFields unknownFields = UnknownTagFields.empty();

    public static UnreadShipEncounterData create() {
        return new UnreadShipEncounterData();
    }

    public static UnreadShipEncounterData load(CompoundTag tag, HolderLookup.Provider registries) {
        UnreadShipEncounterData data = new UnreadShipEncounterData();
        data.unknownFields = UnknownTagFields.capture(tag, ROOT_KEYS);
        data.schemaVersion = tag.contains("schema_version") ? Math.max(tag.getInt("schema_version"), CURRENT_SCHEMA_VERSION) : CURRENT_SCHEMA_VERSION;
        data.state = EncounterState.byName(tag.getString("state"));
        data.pausedState = EncounterState.byName(tag.getString("paused_state"));
        if (!data.pausedState.combatActive()) {
            data.pausedState = EncounterState.P1;
        }
        data.stateTicks = Math.max(0, tag.getInt("state_ticks"));
        data.p1Progress = Math.max(0, tag.getInt("p1_progress"));
        data.p2Progress = Math.max(0, tag.getInt("p2_progress"));
        data.p1RequirementCache = Math.max(1, tag.contains("p1_requirement_cache") ? tag.getInt("p1_requirement_cache") : 10);
        data.p2RequirementCache = Math.max(1, tag.contains("p2_requirement_cache") ? tag.getInt("p2_requirement_cache") : 15);
        data.maxParticipants = Math.max(0, tag.getInt("max_participants"));
        readUuidSet(tag, "participants", data.participants);
        data.waveIndex = Math.max(0, tag.getInt("wave_index"));
        data.waveTicksRemaining = Math.max(0, tag.contains("wave_ticks_remaining") ? tag.getInt("wave_ticks_remaining") : 30);
        data.waveSeed = tag.contains("wave_seed") ? tag.getLong("wave_seed") : 20261218L;
        // telegraph済み未発射の郵袋/swarmは再起動後へ持ち越さない。wave timingだけを再開し、攻撃は次waveから再構成する。
        data.pendingMailbagTicks = -1;
        data.pendingSwarmTicks = -1;
        data.emptySinceGameTime = tag.contains("empty_since") ? tag.getLong("empty_since") : -1L;
        data.intermissionStartedGameTime = tag.contains("intermission_started_at") ? tag.getLong("intermission_started_at") : -1L;
        data.lastRewindPhase = tag.getString("last_rewind_phase");
        ListTag supplyRows = tag.getList("supply_letters", Tag.TAG_COMPOUND);
        for (int i = 0; i < supplyRows.size(); i++) {
            SupplyLetter row = SupplyLetter.load(supplyRows.getCompound(i));
            if (row != null) {
                data.supplyLetters.put(row.uuid(), row);
            }
        }
        data.p3LetterState = P3LetterState.byName(tag.getString("p3_letter_state"));
        data.f11Carrier = tag.getString("f11_carrier");
        data.f11EntityUuid = tag.getString("f11_entity_uuid");
        data.coreEntityUuid = tag.getString("core_entity_uuid");
        data.armorVisualGeneration = Math.max(0, tag.getInt("armor_visual_generation"));
        data.cargoBlockadePlaced = tag.getBoolean("cargo_blockade_placed");
        data.completedAtGameTime = tag.getLong("completed_at");
        readUuidSet(tag, "pending_rewards", data.pendingRewards);
        readUuidSet(tag, "rewarded_participants", data.rewardedParticipants);
        data.lastIntermissionCause = tag.getString("last_intermission_cause");
        readUuidSet(tag, "guide_shown", data.guideShown);
        data.attemptStartedGameTime = tag.getLong("attempt_started_at");
        data.attemptActive = tag.getBoolean("attempt_active");
        return data;
    }

    private static void readUuidSet(CompoundTag tag, String key, LinkedHashSet<UUID> out) {
        ListTag rows = tag.getList(key, Tag.TAG_STRING);
        for (int i = 0; i < rows.size(); i++) {
            try {
                out.add(UUID.fromString(rows.getString(i)));
            } catch (IllegalArgumentException ignored) {
                // 壊れた1件でworld state全体を失わない。
            }
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("schema_version", schemaVersion);
        tag.putString("state", state.name().toLowerCase(java.util.Locale.ROOT));
        tag.putString("paused_state", pausedState.name().toLowerCase(java.util.Locale.ROOT));
        tag.putInt("state_ticks", stateTicks);
        tag.putInt("p1_progress", p1Progress);
        tag.putInt("p2_progress", p2Progress);
        tag.putInt("p1_requirement_cache", p1RequirementCache);
        tag.putInt("p2_requirement_cache", p2RequirementCache);
        tag.putInt("max_participants", maxParticipants);
        writeUuidSet(tag, "participants", participants);
        tag.putInt("wave_index", waveIndex);
        tag.putInt("wave_ticks_remaining", waveTicksRemaining);
        tag.putLong("wave_seed", waveSeed);
        tag.putInt("pending_mailbag_ticks", pendingMailbagTicks);
        tag.putInt("pending_swarm_ticks", pendingSwarmTicks);
        if (emptySinceGameTime >= 0L) {
            tag.putLong("empty_since", emptySinceGameTime);
        }
        tag.putLong("intermission_started_at", intermissionStartedGameTime);
        tag.putString("last_rewind_phase", lastRewindPhase);
        ListTag supplyRows = new ListTag();
        for (SupplyLetter row : supplyLetters.values()) {
            supplyRows.add(row.save());
        }
        tag.put("supply_letters", supplyRows);
        tag.putString("p3_letter_state", p3LetterState.name().toLowerCase(java.util.Locale.ROOT));
        tag.putString("f11_carrier", f11Carrier);
        tag.putString("f11_entity_uuid", f11EntityUuid);
        tag.putString("core_entity_uuid", coreEntityUuid);
        tag.putInt("armor_visual_generation", armorVisualGeneration);
        tag.putBoolean("cargo_blockade_placed", cargoBlockadePlaced);
        tag.putLong("completed_at", completedAtGameTime);
        writeUuidSet(tag, "pending_rewards", pendingRewards);
        writeUuidSet(tag, "rewarded_participants", rewardedParticipants);
        tag.putString("last_intermission_cause", lastIntermissionCause);
        writeUuidSet(tag, "guide_shown", guideShown);
        tag.putLong("attempt_started_at", attemptStartedGameTime);
        tag.putBoolean("attempt_active", attemptActive);
        unknownFields.mergeInto(tag);
        return tag;
    }

    private static void writeUuidSet(CompoundTag tag, String key, Set<UUID> values) {
        ListTag rows = new ListTag();
        for (UUID value : values) {
            rows.add(StringTag.valueOf(value.toString()));
        }
        tag.put(key, rows);
    }

    public EncounterState state() { return state; }
    public void state(EncounterState next) {
        if (state != next) {
            state = next;
            stateTicks = 0;
            setDirty();
        }
    }
    public EncounterState pausedState() { return pausedState; }
    public void pausedState(EncounterState next) {
        if (pausedState != next) {
            pausedState = next;
            setDirty();
        }
    }
    public int stateTicks() { return stateTicks; }
    public void incrementStateTicks() {
        stateTicks++;
        if (stateTicks % 20 == 0) {
            setDirty();
        }
    }
    public void resetStateTicks() {
        if (stateTicks != 0) {
            stateTicks = 0;
            setDirty();
        }
    }

    public int p1Progress() { return p1Progress; }
    public int p2Progress() { return p2Progress; }
    public void incrementProgress(EncounterState phase) {
        if (phase == EncounterState.P1) {
            p1Progress++;
        } else if (phase == EncounterState.P2) {
            p2Progress++;
        } else {
            return;
        }
        setDirty();
    }
    public void rewindPhase(EncounterState phase) {
        if (phase == EncounterState.P1 && p1Progress != 0) {
            p1Progress = 0;
            setDirty();
        } else if (phase == EncounterState.P2 && p2Progress != 0) {
            p2Progress = 0;
            setDirty();
        }
    }
    public int p1RequirementCache() { return p1RequirementCache; }
    public int p2RequirementCache() { return p2RequirementCache; }
    public void requirementCache(int p1, int p2) {
        if (p1RequirementCache != p1 || p2RequirementCache != p2) {
            p1RequirementCache = p1;
            p2RequirementCache = p2;
            setDirty();
        }
    }

    public int maxParticipants() { return Math.max(1, maxParticipants); }
    public Set<UUID> participants() { return Collections.unmodifiableSet(participants); }
    public boolean addParticipant(UUID uuid) {
        boolean added = participants.add(uuid);
        maxParticipants = Math.max(maxParticipants, participants.size());
        if (added) {
            setDirty();
        }
        return added;
    }
    public boolean isParticipant(UUID uuid) { return participants.contains(uuid); }

    public int waveIndex() { return waveIndex; }
    public void incrementWaveIndex() { waveIndex++; setDirty(); }
    public int waveTicksRemaining() { return waveTicksRemaining; }
    public void waveTicksRemaining(int ticks) {
        ticks = Math.max(0, ticks);
        if (waveTicksRemaining != ticks) {
            waveTicksRemaining = ticks;
            setDirty();
        }
    }
    public long waveSeed() { return waveSeed; }
    public void waveSeed(long next) {
        if (waveSeed != next) {
            waveSeed = next;
            setDirty();
        }
    }
    public int pendingMailbagTicks() { return pendingMailbagTicks; }
    public void pendingMailbagTicks(int ticks) { pendingMailbagTicks = ticks; setDirty(); }
    public int pendingSwarmTicks() { return pendingSwarmTicks; }
    public void pendingSwarmTicks(int ticks) { pendingSwarmTicks = ticks; setDirty(); }

    public long emptySinceGameTime() { return emptySinceGameTime; }
    public void emptySinceGameTime(long value) {
        if (emptySinceGameTime != value) {
            emptySinceGameTime = value;
            setDirty();
        }
    }

    public long intermissionStartedGameTime() { return intermissionStartedGameTime; }
    public void intermissionStartedGameTime(long value) {
        if (intermissionStartedGameTime != value) {
            intermissionStartedGameTime = value;
            setDirty();
        }
    }
    public String lastRewindPhase() { return lastRewindPhase; }
    public void lastRewindPhase(String value) {
        String normalized = value == null ? "" : value;
        if (!lastRewindPhase.equals(normalized)) {
            lastRewindPhase = normalized;
            setDirty();
        }
    }

    public Map<UUID, SupplyLetter> supplyLetters() { return Collections.unmodifiableMap(supplyLetters); }
    public void addSupplyLetter(SupplyLetter letter) {
        supplyLetters.put(letter.uuid(), letter);
        setDirty();
    }
    public void removeSupplyLetter(UUID uuid) {
        if (supplyLetters.remove(uuid) != null) {
            setDirty();
        }
    }
    public void clearSupplyLetters() {
        if (!supplyLetters.isEmpty()) {
            supplyLetters.clear();
            setDirty();
        }
    }

    public P3LetterState p3LetterState() { return p3LetterState; }
    public void p3LetterState(P3LetterState next) {
        if (p3LetterState != next) {
            p3LetterState = next;
            setDirty();
        }
    }
    public Optional<UUID> f11Carrier() { return parseUuid(f11Carrier); }
    public void f11Carrier(UUID uuid) { setF11Carrier(uuid == null ? "" : uuid.toString()); }
    public void clearF11Carrier() { setF11Carrier(""); }
    private void setF11Carrier(String value) {
        if (!f11Carrier.equals(value)) {
            f11Carrier = value;
            setDirty();
        }
    }
    public Optional<UUID> f11EntityUuid() { return parseUuid(f11EntityUuid); }
    public void f11EntityUuid(UUID uuid) { setF11EntityUuid(uuid == null ? "" : uuid.toString()); }
    public void clearF11EntityUuid() { setF11EntityUuid(""); }
    private void setF11EntityUuid(String value) {
        if (!f11EntityUuid.equals(value)) {
            f11EntityUuid = value;
            setDirty();
        }
    }
    public Optional<UUID> coreEntityUuid() { return parseUuid(coreEntityUuid); }
    public void coreEntityUuid(UUID uuid) {
        String value = uuid.toString();
        if (!coreEntityUuid.equals(value)) {
            coreEntityUuid = value;
            setDirty();
        }
    }
    private static Optional<UUID> parseUuid(String value) {
        if (value == null || value.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(value));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public int armorVisualGeneration() { return armorVisualGeneration; }
    public void incrementArmorVisualGeneration() { armorVisualGeneration++; setDirty(); }
    public boolean cargoBlockadePlaced() { return cargoBlockadePlaced; }
    public void cargoBlockadePlaced(boolean value) {
        if (cargoBlockadePlaced != value) {
            cargoBlockadePlaced = value;
            setDirty();
        }
    }
    public long completedAtGameTime() { return completedAtGameTime; }
    public void completedAtGameTime(long value) { completedAtGameTime = value; setDirty(); }

    public Set<UUID> pendingRewards() { return Collections.unmodifiableSet(pendingRewards); }
    public void addPendingReward(UUID uuid) { pendingRewards.add(uuid); setDirty(); }
    public void removePendingReward(UUID uuid) { pendingRewards.remove(uuid); setDirty(); }
    public boolean isRewarded(UUID uuid) { return rewardedParticipants.contains(uuid); }
    public void markRewarded(UUID uuid) {
        rewardedParticipants.add(uuid);
        pendingRewards.remove(uuid);
        setDirty();
    }

    public String lastIntermissionCause() { return lastIntermissionCause; }
    public void lastIntermissionCause(String value) {
        if (!lastIntermissionCause.equals(value)) {
            lastIntermissionCause = value == null ? "" : value;
            setDirty();
        }
    }
    public boolean markGuideShown(UUID uuid) { boolean added = guideShown.add(uuid); if (added) { setDirty(); } return added; }
    public long attemptStartedGameTime() { return attemptStartedGameTime; }
    public void attemptStartedGameTime(long value) { attemptStartedGameTime = value; setDirty(); }
    public boolean attemptActive() { return attemptActive; }
    public void attemptActive(boolean value) {
        if (attemptActive != value) {
            attemptActive = value;
            setDirty();
        }
    }

    public int schemaVersionForVerification() { return schemaVersion; }

    /** 検証worldを検査前の状態へ戻すためのrestore。本番migrationではloadだけを使う。 */
    public void restoreFrom(CompoundTag tag, HolderLookup.Provider registries) {
        UnreadShipEncounterData loaded = load(tag, registries);
        schemaVersion = loaded.schemaVersion;
        state = loaded.state;
        pausedState = loaded.pausedState;
        stateTicks = loaded.stateTicks;
        p1Progress = loaded.p1Progress;
        p2Progress = loaded.p2Progress;
        p1RequirementCache = loaded.p1RequirementCache;
        p2RequirementCache = loaded.p2RequirementCache;
        maxParticipants = loaded.maxParticipants;
        participants.clear();
        participants.addAll(loaded.participants);
        waveIndex = loaded.waveIndex;
        waveTicksRemaining = loaded.waveTicksRemaining;
        waveSeed = loaded.waveSeed;
        pendingMailbagTicks = loaded.pendingMailbagTicks;
        pendingSwarmTicks = loaded.pendingSwarmTicks;
        emptySinceGameTime = loaded.emptySinceGameTime;
        intermissionStartedGameTime = loaded.intermissionStartedGameTime;
        lastRewindPhase = loaded.lastRewindPhase;
        supplyLetters.clear();
        supplyLetters.putAll(loaded.supplyLetters);
        p3LetterState = loaded.p3LetterState;
        f11Carrier = loaded.f11Carrier;
        f11EntityUuid = loaded.f11EntityUuid;
        coreEntityUuid = loaded.coreEntityUuid;
        armorVisualGeneration = loaded.armorVisualGeneration;
        cargoBlockadePlaced = loaded.cargoBlockadePlaced;
        completedAtGameTime = loaded.completedAtGameTime;
        pendingRewards.clear();
        pendingRewards.addAll(loaded.pendingRewards);
        rewardedParticipants.clear();
        rewardedParticipants.addAll(loaded.rewardedParticipants);
        lastIntermissionCause = loaded.lastIntermissionCause;
        guideShown.clear();
        guideShown.addAll(loaded.guideShown);
        attemptStartedGameTime = loaded.attemptStartedGameTime;
        attemptActive = loaded.attemptActive;
        unknownFields = loaded.unknownFields;
        setDirty();
    }

    public static Factory<UnreadShipEncounterData> factory() {
        return new Factory<>(UnreadShipEncounterData::create, UnreadShipEncounterData::load);
    }
}
