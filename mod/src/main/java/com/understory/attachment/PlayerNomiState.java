package com.understory.attachment;

import com.understory.save.NbtAttachmentSerializer;
import com.understory.save.SaveSchemaSupport;
import com.understory.save.UnknownTagFields;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** VS-19：ノミの出会い、命名、嗅ぎ分け、迷子リカバリ、異物片道の個人進行。 */
public record PlayerNomiState(
        int schemaVersion,
        boolean met,
        boolean foreignRoute,
        boolean foreignRecipePending,
        MotionState motion,
        String entityUuid,
        String customName,
        boolean salvageLogStarted,
        long lastSniffGameTime,
        String lastMessageKey,
        String lastMessage,
        Map<String, Boolean> dynamicFlags,
        Map<String, SalvageRecord> salvageRecords,
        boolean salvageRecordsPresent,
        boolean salvageRecordsContainerMalformed,
        UnknownTagFields malformedSalvageEntries,
        UnknownTagFields unknownFields) {
    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final PlayerNomiState EMPTY = new PlayerNomiState(
            CURRENT_SCHEMA_VERSION, false, false, false, MotionState.EMPTY, "", "",
            false, 0L, "", "", Map.of(), Map.of(), false, false,
            UnknownTagFields.empty(), UnknownTagFields.empty());
    public static final NbtAttachmentSerializer<PlayerNomiState> SERIALIZER = new NbtAttachmentSerializer<>(
            (tag, provider) -> fromTag(tag),
            (value, provider) -> value.toTag());

    private static final Set<String> FIXED_KEYS = Set.of(
            "schema_version", "met", "foreign_route", "foreign_recipe_pending",
            "motion_initialized", "anchor_x", "anchor_z", "still_since", "last_cell",
            "visited_cells", "trail_started", "loop_reentries", "lost_since",
            "recovery_stage", "lost_x", "lost_z", "entity_uuid", "custom_name",
            "salvage_log_started", "last_sniff_game_time", "last_message_key",
            "last_message", "salvage_records");

    public PlayerNomiState {
        motion = motion == null ? MotionState.EMPTY : motion;
        entityUuid = entityUuid == null ? "" : entityUuid;
        customName = customName == null ? "" : customName;
        lastMessageKey = lastMessageKey == null ? "" : lastMessageKey;
        lastMessage = lastMessage == null ? "" : lastMessage;
        dynamicFlags = orderedBooleanCopy(dynamicFlags);
        salvageRecords = orderedSalvageCopy(salvageRecords);
        malformedSalvageEntries = malformedSalvageEntries == null ? UnknownTagFields.empty() : malformedSalvageEntries;
        unknownFields = unknownFields == null ? UnknownTagFields.empty() : unknownFields;
    }

    public static PlayerNomiState fromTag(CompoundTag tag) {
        SaveSchemaSupport.VersionRead version = SaveSchemaSupport.readVersion(tag, "player_nomi", CURRENT_SCHEMA_VERSION);
        Set<String> claimed = new HashSet<>();
        for (String key : FIXED_KEYS) {
            if (validFixedType(tag, key)) {
                claimed.add(key);
            }
        }

        MotionState motion = new MotionState(
                readBoolean(tag, "motion_initialized"),
                readDouble(tag, "anchor_x"),
                readDouble(tag, "anchor_z"),
                readLong(tag, "still_since"),
                readString(tag, "last_cell"),
                tag.contains("visited_cells", Tag.TAG_STRING) ? csv(tag.getString("visited_cells")) : List.of(),
                readLong(tag, "trail_started"),
                readInt(tag, "loop_reentries"),
                readLong(tag, "lost_since"),
                readInt(tag, "recovery_stage"),
                readDouble(tag, "lost_x"),
                readDouble(tag, "lost_z"));

        Map<String, Boolean> dynamicFlags = new LinkedHashMap<>();
        for (String key : tag.getAllKeys()) {
            if (isDynamicKey(key) && tag.contains(key, 99)) {
                dynamicFlags.put(key, tag.getBoolean(key));
                claimed.add(key);
            }
        }

        boolean salvagePresent = tag.contains("salvage_records");
        boolean salvageMalformed = salvagePresent && !tag.contains("salvage_records", Tag.TAG_COMPOUND);
        Map<String, SalvageRecord> salvageRecords = new LinkedHashMap<>();
        CompoundTag malformedSalvage = new CompoundTag();
        if (salvagePresent && !salvageMalformed) {
            CompoundTag container = tag.getCompound("salvage_records");
            for (String itemId : container.getAllKeys()) {
                net.minecraft.nbt.Tag entry = container.get(itemId);
                if (entry instanceof CompoundTag entryTag && validSalvageEntry(entryTag)) {
                    salvageRecords.put(itemId, SalvageRecord.fromTag(entryTag));
                } else if (entry != null) {
                    malformedSalvage.put(itemId, entry.copy());
                }
            }
        }

        UnknownTagFields rootUnknown = UnknownTagFields.capture(tag, claimed);

        return new PlayerNomiState(
                version.storedVersion(),
                readBoolean(tag, "met"),
                readBoolean(tag, "foreign_route"),
                readBoolean(tag, "foreign_recipe_pending"),
                motion,
                readString(tag, "entity_uuid"),
                readString(tag, "custom_name"),
                readBoolean(tag, "salvage_log_started"),
                readLong(tag, "last_sniff_game_time"),
                readString(tag, "last_message_key"),
                readString(tag, "last_message"),
                dynamicFlags,
                salvageRecords,
                salvagePresent,
                salvageMalformed,
                UnknownTagFields.of(malformedSalvage),
                rootUnknown);
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        SaveSchemaSupport.writeVersion(tag, schemaVersion);
        if (met) {
            tag.putBoolean("met", true);
        }
        if (foreignRoute) {
            tag.putBoolean("foreign_route", true);
        }
        if (foreignRecipePending) {
            tag.putBoolean("foreign_recipe_pending", true);
        }
        writeMotion(tag, motion);
        if (!entityUuid.isEmpty()) {
            tag.putString("entity_uuid", entityUuid);
        }
        if (!customName.isEmpty()) {
            tag.putString("custom_name", customName);
        }
        if (salvageLogStarted) {
            tag.putBoolean("salvage_log_started", true);
        }
        if (lastSniffGameTime != 0L) {
            tag.putLong("last_sniff_game_time", lastSniffGameTime);
        }
        if (!lastMessageKey.isEmpty()) {
            tag.putString("last_message_key", lastMessageKey);
        }
        if (!lastMessage.isEmpty()) {
            tag.putString("last_message", lastMessage);
        }
        for (Map.Entry<String, Boolean> entry : dynamicFlags.entrySet()) {
            tag.putBoolean(entry.getKey(), entry.getValue());
        }
        // 同じNBTキーへcanonical containerとraw不正値を両立できない。不正containerは、
        // 有効recordが無い限りcanonical出力を抑えてraw側を優先する。
        if (!salvageRecords.isEmpty() || (salvageRecordsPresent && !salvageRecordsContainerMalformed)) {
            CompoundTag container = new CompoundTag();
            for (Map.Entry<String, SalvageRecord> entry : salvageRecords.entrySet()) {
                container.put(entry.getKey(), entry.getValue().toTag());
            }
            malformedSalvageEntries.mergeInto(container);
            tag.put("salvage_records", container);
        }
        unknownFields.mergeInto(tag);
        return tag;
    }

    public boolean said(String key) {
        return dynamicFlags.getOrDefault("said_" + key, false);
    }

    public boolean sniffed(String key) {
        return dynamicFlags.getOrDefault("sniffed_" + key, false);
    }

    public SalvageRecord salvageRecord(String itemId) {
        return salvageRecords.getOrDefault(itemId, SalvageRecord.EMPTY);
    }

    public Editor edit() {
        return new Editor(this);
    }

    private static void writeMotion(CompoundTag tag, MotionState motion) {
        if (motion.initialized()) {
            tag.putBoolean("motion_initialized", true);
        }
        if (motion.anchorX() != 0.0D) {
            tag.putDouble("anchor_x", motion.anchorX());
        }
        if (motion.anchorZ() != 0.0D) {
            tag.putDouble("anchor_z", motion.anchorZ());
        }
        if (motion.stillSince() != 0L) {
            tag.putLong("still_since", motion.stillSince());
        }
        if (!motion.lastCell().isEmpty()) {
            tag.putString("last_cell", motion.lastCell());
        }
        if (!motion.visitedCells().isEmpty()) {
            tag.putString("visited_cells", String.join(",", motion.visitedCells()));
        }
        if (motion.trailStarted() != 0L) {
            tag.putLong("trail_started", motion.trailStarted());
        }
        if (motion.loopReentries() != 0) {
            tag.putInt("loop_reentries", motion.loopReentries());
        }
        if (motion.lostSince() != 0L) {
            tag.putLong("lost_since", motion.lostSince());
        }
        if (motion.recoveryStage() != 0) {
            tag.putInt("recovery_stage", motion.recoveryStage());
        }
        if (motion.lostX() != 0.0D) {
            tag.putDouble("lost_x", motion.lostX());
        }
        if (motion.lostZ() != 0.0D) {
            tag.putDouble("lost_z", motion.lostZ());
        }
    }

    private static boolean validFixedType(CompoundTag tag, String key) {
        if (!tag.contains(key) || "schema_version".equals(key)) {
            return true;
        }
        return switch (key) {
            case "met", "foreign_route", "foreign_recipe_pending", "motion_initialized", "salvage_log_started",
                    "anchor_x", "anchor_z", "lost_x", "lost_z", "still_since", "trail_started", "lost_since",
                    "last_sniff_game_time", "loop_reentries", "recovery_stage" -> tag.contains(key, 99);
            case "last_cell", "visited_cells", "entity_uuid", "custom_name", "last_message_key", "last_message" ->
                    tag.contains(key, Tag.TAG_STRING);
            case "salvage_records" -> tag.contains(key, Tag.TAG_COMPOUND);
            default -> true;
        };
    }

    private static boolean validSalvageEntry(CompoundTag tag) {
        return validOptional(tag, "first_game_time", 99)
                && validOptional(tag, "count", 99)
                && validOptional(tag, "last_game_time", 99)
                && validOptional(tag, "last_origin_kind", Tag.TAG_STRING);
    }

    private static boolean validOptional(CompoundTag tag, String key, int type) {
        return !tag.contains(key) || tag.contains(key, type);
    }

    private static boolean readBoolean(CompoundTag tag, String key) {
        return tag.contains(key, 99) && tag.getBoolean(key);
    }

    private static long readLong(CompoundTag tag, String key) {
        return tag.contains(key, 99) ? tag.getLong(key) : 0L;
    }

    private static int readInt(CompoundTag tag, String key) {
        return tag.contains(key, 99) ? tag.getInt(key) : 0;
    }

    private static double readDouble(CompoundTag tag, String key) {
        return tag.contains(key, 99) ? tag.getDouble(key) : 0.0D;
    }

    private static String readString(CompoundTag tag, String key) {
        return tag.contains(key, Tag.TAG_STRING) ? tag.getString(key) : "";
    }

    private static boolean isDynamicKey(String key) {
        return key.startsWith("said_") || key.startsWith("sniffed_");
    }

    private static List<String> csv(String raw) {
        return List.of(raw.split(",", -1));
    }

    private static Map<String, Boolean> orderedBooleanCopy(Map<String, Boolean> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(source));
    }

    private static Map<String, SalvageRecord> orderedSalvageCopy(Map<String, SalvageRecord> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(source));
    }

    /** 迷子検知に使う移動履歴。NBT上はv1どおりrootの固定キーへ平坦に書く。 */
    public record MotionState(
            boolean initialized,
            double anchorX,
            double anchorZ,
            long stillSince,
            String lastCell,
            List<String> visitedCells,
            long trailStarted,
            int loopReentries,
            long lostSince,
            int recoveryStage,
            double lostX,
            double lostZ) {
        public static final MotionState EMPTY = new MotionState(
                false, 0.0D, 0.0D, 0L, "", List.of(), 0L, 0, 0L, 0, 0.0D, 0.0D);

        public MotionState {
            lastCell = lastCell == null ? "" : lastCell;
            visitedCells = visitedCells == null ? List.of() : List.copyOf(visitedCells);
        }

        private MotionState copy(boolean newInitialized, double newAnchorX, double newAnchorZ, long newStillSince,
                                 String newLastCell, List<String> newVisitedCells, long newTrailStarted,
                                 int newLoopReentries, long newLostSince, int newRecoveryStage,
                                 double newLostX, double newLostZ) {
            return new MotionState(newInitialized, newAnchorX, newAnchorZ, newStillSince, newLastCell,
                    newVisitedCells, newTrailStarted, newLoopReentries, newLostSince, newRecoveryStage,
                    newLostX, newLostZ);
        }

        public MotionState withInitialized(boolean value) {
            return copy(value, anchorX, anchorZ, stillSince, lastCell, visitedCells, trailStarted,
                    loopReentries, lostSince, recoveryStage, lostX, lostZ);
        }

        public MotionState withAnchor(double x, double z) {
            return copy(initialized, x, z, stillSince, lastCell, visitedCells, trailStarted,
                    loopReentries, lostSince, recoveryStage, lostX, lostZ);
        }

        public MotionState withStillSince(long value) {
            return copy(initialized, anchorX, anchorZ, value, lastCell, visitedCells, trailStarted,
                    loopReentries, lostSince, recoveryStage, lostX, lostZ);
        }

        public MotionState withLastCell(String value) {
            return copy(initialized, anchorX, anchorZ, stillSince, value, visitedCells, trailStarted,
                    loopReentries, lostSince, recoveryStage, lostX, lostZ);
        }

        public MotionState withVisitedCells(List<String> value) {
            return copy(initialized, anchorX, anchorZ, stillSince, lastCell, value, trailStarted,
                    loopReentries, lostSince, recoveryStage, lostX, lostZ);
        }

        public MotionState withTrailStarted(long value) {
            return copy(initialized, anchorX, anchorZ, stillSince, lastCell, visitedCells, value,
                    loopReentries, lostSince, recoveryStage, lostX, lostZ);
        }

        public MotionState withLoopReentries(int value) {
            return copy(initialized, anchorX, anchorZ, stillSince, lastCell, visitedCells, trailStarted,
                    value, lostSince, recoveryStage, lostX, lostZ);
        }

        public MotionState withLostSince(long value) {
            return copy(initialized, anchorX, anchorZ, stillSince, lastCell, visitedCells, trailStarted,
                    loopReentries, value, recoveryStage, lostX, lostZ);
        }

        public MotionState withRecoveryStage(int value) {
            return copy(initialized, anchorX, anchorZ, stillSince, lastCell, visitedCells, trailStarted,
                    loopReentries, lostSince, value, lostX, lostZ);
        }

        public MotionState withLostPosition(double x, double z) {
            return copy(initialized, anchorX, anchorZ, stillSince, lastCell, visitedCells, trailStarted,
                    loopReentries, lostSince, recoveryStage, x, z);
        }
    }

    /** 拾得物ごとの件数と由来区分。item idはmissing itemでも文字列キーのまま残す。 */
    public record SalvageRecord(
            long firstGameTime,
            int count,
            long lastGameTime,
            String lastOriginKind,
            UnknownTagFields unknownFields) {
        public static final SalvageRecord EMPTY = new SalvageRecord(0L, 0, 0L, "", UnknownTagFields.empty());
        private static final Set<String> KNOWN_KEYS = Set.of(
                "first_game_time", "count", "last_game_time", "last_origin_kind");

        public SalvageRecord {
            lastOriginKind = lastOriginKind == null ? "" : lastOriginKind;
            unknownFields = unknownFields == null ? UnknownTagFields.empty() : unknownFields;
        }

        public static SalvageRecord fromTag(CompoundTag tag) {
            return new SalvageRecord(
                    tag.getLong("first_game_time"),
                    tag.getInt("count"),
                    tag.getLong("last_game_time"),
                    tag.getString("last_origin_kind"),
                    UnknownTagFields.capture(tag, KNOWN_KEYS));
        }

        public CompoundTag toTag() {
            CompoundTag tag = new CompoundTag();
            if (firstGameTime != 0L) {
                tag.putLong("first_game_time", firstGameTime);
            }
            if (count != 0) {
                tag.putInt("count", count);
            }
            if (lastGameTime != 0L) {
                tag.putLong("last_game_time", lastGameTime);
            }
            if (!lastOriginKind.isEmpty()) {
                tag.putString("last_origin_kind", lastOriginKind);
            }
            unknownFields.mergeInto(tag);
            return tag;
        }

        public SalvageRecord withPickup(int amount, long gameTime, String originKind) {
            long nextCount = (long) count + amount;
            return new SalvageRecord(
                    firstGameTime,
                    (int) Math.min(Integer.MAX_VALUE, nextCount),
                    gameTime,
                    originKind == null || originKind.isEmpty() ? lastOriginKind : originKind,
                    unknownFields);
        }
    }

    /** immutable recordへの更新を1回の評価単位で集めるtyped editor。raw NBTへは触れない。 */
    public static final class Editor {
        private final int schemaVersion;
        private boolean met;
        private boolean foreignRoute;
        private boolean foreignRecipePending;
        private MotionState motion;
        private String entityUuid;
        private String customName;
        private boolean salvageLogStarted;
        private long lastSniffGameTime;
        private String lastMessageKey;
        private String lastMessage;
        private final LinkedHashMap<String, Boolean> dynamicFlags;
        private final LinkedHashMap<String, SalvageRecord> salvageRecords;
        private final boolean salvageRecordsPresent;
        private final boolean salvageRecordsContainerMalformed;
        private UnknownTagFields malformedSalvageEntries;
        private UnknownTagFields unknownFields;

        private Editor(PlayerNomiState source) {
            this.schemaVersion = source.schemaVersion;
            this.met = source.met;
            this.foreignRoute = source.foreignRoute;
            this.foreignRecipePending = source.foreignRecipePending;
            this.motion = source.motion;
            this.entityUuid = source.entityUuid;
            this.customName = source.customName;
            this.salvageLogStarted = source.salvageLogStarted;
            this.lastSniffGameTime = source.lastSniffGameTime;
            this.lastMessageKey = source.lastMessageKey;
            this.lastMessage = source.lastMessage;
            this.dynamicFlags = new LinkedHashMap<>(source.dynamicFlags);
            this.salvageRecords = new LinkedHashMap<>(source.salvageRecords);
            this.salvageRecordsPresent = source.salvageRecordsPresent;
            this.salvageRecordsContainerMalformed = source.salvageRecordsContainerMalformed;
            this.malformedSalvageEntries = source.malformedSalvageEntries;
            this.unknownFields = source.unknownFields;
        }

        public PlayerNomiState build() {
            return new PlayerNomiState(schemaVersion, met, foreignRoute, foreignRecipePending, motion,
                    entityUuid, customName, salvageLogStarted, lastSniffGameTime, lastMessageKey, lastMessage,
                    dynamicFlags, salvageRecords, salvageRecordsPresent, salvageRecordsContainerMalformed,
                    malformedSalvageEntries, unknownFields);
        }

        public boolean met() {
            return met;
        }

        public void setMet(boolean value) {
            met = value;
            touchFixed("met");
        }

        public boolean foreignRoute() {
            return foreignRoute;
        }

        public void setForeignRoute(boolean value) {
            foreignRoute = value;
            touchFixed("foreign_route");
        }

        public boolean foreignRecipePending() {
            return foreignRecipePending;
        }

        public void setForeignRecipePending(boolean value) {
            foreignRecipePending = value;
            touchFixed("foreign_recipe_pending");
        }

        public MotionState motion() {
            return motion;
        }

        public void setMotionInitialized(boolean value) {
            motion = motion.withInitialized(value);
            touchFixed("motion_initialized");
        }

        public void setAnchor(double x, double z) {
            motion = motion.withAnchor(x, z);
            touchFixed("anchor_x");
            touchFixed("anchor_z");
        }

        public void setStillSince(long value) {
            motion = motion.withStillSince(value);
            touchFixed("still_since");
        }

        public void setLastCell(String value) {
            motion = motion.withLastCell(value);
            touchFixed("last_cell");
        }

        public void setVisitedCells(List<String> value) {
            motion = motion.withVisitedCells(value);
            touchFixed("visited_cells");
        }

        public void setTrailStarted(long value) {
            motion = motion.withTrailStarted(value);
            touchFixed("trail_started");
        }

        public void setLoopReentries(int value) {
            motion = motion.withLoopReentries(value);
            touchFixed("loop_reentries");
        }

        public void incrementLoopReentries() {
            setLoopReentries(motion.loopReentries() + 1);
        }

        public void setLostSince(long value) {
            motion = motion.withLostSince(value);
            touchFixed("lost_since");
        }

        public void setRecoveryStage(int value) {
            motion = motion.withRecoveryStage(value);
            touchFixed("recovery_stage");
        }

        public void setLostPosition(double x, double z) {
            motion = motion.withLostPosition(x, z);
            touchFixed("lost_x");
            touchFixed("lost_z");
        }

        public String entityUuid() {
            return entityUuid;
        }

        public void setEntityUuid(String value) {
            entityUuid = value == null ? "" : value;
            touchFixed("entity_uuid");
        }

        public String customName() {
            return customName;
        }

        public void setCustomName(String value) {
            customName = value == null ? "" : value;
            touchFixed("custom_name");
        }

        public boolean salvageLogStarted() {
            return salvageLogStarted;
        }

        public void setSalvageLogStarted(boolean value) {
            salvageLogStarted = value;
            touchFixed("salvage_log_started");
        }

        public long lastSniffGameTime() {
            return lastSniffGameTime;
        }

        public void setLastSniffGameTime(long value) {
            lastSniffGameTime = value;
            touchFixed("last_sniff_game_time");
        }

        public String lastMessageKey() {
            return lastMessageKey;
        }

        public String lastMessage() {
            return lastMessage;
        }

        public boolean said(String key) {
            return dynamicFlags.getOrDefault("said_" + key, false);
        }

        public boolean sniffed(String key) {
            return dynamicFlags.getOrDefault("sniffed_" + key, false);
        }

        public void setSaid(String key, boolean value) {
            dynamicFlags.put("said_" + key, value);
            unknownFields = unknownFields.without("said_" + key);
        }

        public void removeSaid(String key) {
            dynamicFlags.remove("said_" + key);
            unknownFields = unknownFields.without("said_" + key);
        }

        public void setSniffed(String key, boolean value) {
            dynamicFlags.put("sniffed_" + key, value);
            unknownFields = unknownFields.without("sniffed_" + key);
        }

        public void removeSniffed(String key) {
            dynamicFlags.remove("sniffed_" + key);
            unknownFields = unknownFields.without("sniffed_" + key);
        }

        public void setLastMessage(String key, String line) {
            lastMessageKey = key == null ? "" : key;
            lastMessage = line == null ? "" : line;
            touchFixed("last_message_key");
            touchFixed("last_message");
        }

        public SalvageRecord salvageRecord(String itemId) {
            return salvageRecords.getOrDefault(itemId, SalvageRecord.EMPTY);
        }

        public Map<String, SalvageRecord> salvageRecords() {
            return Collections.unmodifiableMap(new LinkedHashMap<>(salvageRecords));
        }

        public void recordSalvage(String itemId, int amount, long gameTime, String originKind) {
            SalvageRecord existing = salvageRecords.get(itemId);
            SalvageRecord base = existing == null
                    ? new SalvageRecord(gameTime, 0, 0L, "", UnknownTagFields.empty())
                    : existing;
            salvageRecords.put(itemId, base.withPickup(amount, gameTime, originKind));
            malformedSalvageEntries = malformedSalvageEntries.without(itemId);
        }

        private void touchFixed(String key) {
            unknownFields = unknownFields.without(key);
        }
    }
}
