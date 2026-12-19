package com.understory.letter;

import com.understory.save.UnknownTagFields;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * C2-07/R-57：返信待ち行列を保持するサーバー権威の共有SavedData。
 * 本文全体は保存せず、owner UUID・投稿時刻・題名/署名・28字以内の引用・fingerprint・配送状態だけを残す。
 */
public class LetterReplyData extends SavedData {
    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final String DATA_NAME = "understory_letter_replies";

    public static final String STATUS_WAITING_RESCUE = "waiting_rescue";
    public static final String STATUS_WAITING_DUE = "waiting_due";
    public static final String STATUS_QUEUED = "queued";
    public static final String STATUS_DELIVERED = "delivered";
    public static final String STATUS_MISDELIVERED = "misdelivered";
    public static final String STATUS_EXPIRED = "expired";

    private static final Set<String> ROOT_KEYS = Set.of(
            "schema_version", "next_record_id", "active", "terminal", "owners");
    private static final Set<String> RECORD_KEYS = Set.of(
            "id", "owner", "posted_epoch", "item_id", "title", "signature", "quote", "fingerprint",
            "status", "posted_before_rescue", "rescue_batch", "due_epoch", "schedule_day",
            "misdelivery_roll", "misdelivery_variant");
    private static final Set<String> TERMINAL_KEYS = Set.of(
            "id", "owner", "terminal_state", "terminal_epoch", "item_id", "title", "quote", "fingerprint",
            "rescue_batch", "misdelivery_variant", "reply_template");
    private static final Set<String> OWNER_KEYS = Set.of(
            "owner", "last_scheduled_day", "rescue_schedule_initialized", "rescue_batch_delivered",
            "aura_index", "normal_replies_delivered", "delivered_total", "misdelivered_total", "expired_total");

    public static final class ReplyRecord {
        public long id;
        public UUID owner;
        public long postedEpoch;
        public String itemId = "";
        public String title = "";
        public String signature = "";
        public String quote = "";
        public String fingerprint = "";
        public String status = STATUS_WAITING_RESCUE;
        public boolean postedBeforeRescue;
        public boolean rescueBatch;
        public long dueEpoch;
        public long scheduleDay = Long.MIN_VALUE;
        public int misdeliveryRoll;
        public int misdeliveryVariant = -1;
        public UnknownTagFields unknownFields = UnknownTagFields.empty();

        ReplyRecord copy() {
            ReplyRecord copy = new ReplyRecord();
            copy.id = id;
            copy.owner = owner;
            copy.postedEpoch = postedEpoch;
            copy.itemId = itemId;
            copy.title = title;
            copy.signature = signature;
            copy.quote = quote;
            copy.fingerprint = fingerprint;
            copy.status = status;
            copy.postedBeforeRescue = postedBeforeRescue;
            copy.rescueBatch = rescueBatch;
            copy.dueEpoch = dueEpoch;
            copy.scheduleDay = scheduleDay;
            copy.misdeliveryRoll = misdeliveryRoll;
            copy.misdeliveryVariant = misdeliveryVariant;
            copy.unknownFields = unknownFields;
            return copy;
        }
    }

    public static final class TerminalRecord {
        public long id;
        public UUID owner;
        public String terminalState = STATUS_DELIVERED;
        public long terminalEpoch;
        public String itemId = "";
        public String title = "";
        public String quote = "";
        public String fingerprint = "";
        public boolean rescueBatch;
        public int misdeliveryVariant = -1;
        public int replyTemplate = -1;
        public UnknownTagFields unknownFields = UnknownTagFields.empty();

        TerminalRecord copy() {
            TerminalRecord copy = new TerminalRecord();
            copy.id = id;
            copy.owner = owner;
            copy.terminalState = terminalState;
            copy.terminalEpoch = terminalEpoch;
            copy.itemId = itemId;
            copy.title = title;
            copy.quote = quote;
            copy.fingerprint = fingerprint;
            copy.rescueBatch = rescueBatch;
            copy.misdeliveryVariant = misdeliveryVariant;
            copy.replyTemplate = replyTemplate;
            copy.unknownFields = unknownFields;
            return copy;
        }
    }

    public static final class OwnerSummary {
        public UUID owner;
        public long lastScheduledDay = Long.MIN_VALUE;
        public boolean rescueScheduleInitialized;
        public int rescueBatchDelivered;
        public int auraIndex;
        public int normalRepliesDelivered;
        public int deliveredTotal;
        public int misdeliveredTotal;
        public int expiredTotal;
        public UnknownTagFields unknownFields = UnknownTagFields.empty();

        OwnerSummary copy() {
            OwnerSummary copy = new OwnerSummary();
            copy.owner = owner;
            copy.lastScheduledDay = lastScheduledDay;
            copy.rescueScheduleInitialized = rescueScheduleInitialized;
            copy.rescueBatchDelivered = rescueBatchDelivered;
            copy.auraIndex = auraIndex;
            copy.normalRepliesDelivered = normalRepliesDelivered;
            copy.deliveredTotal = deliveredTotal;
            copy.misdeliveredTotal = misdeliveredTotal;
            copy.expiredTotal = expiredTotal;
            copy.unknownFields = unknownFields;
            return copy;
        }
    }

    private int schemaVersion = CURRENT_SCHEMA_VERSION;
    private long nextRecordId = 1;
    private final LinkedHashMap<Long, ReplyRecord> active = new LinkedHashMap<>();
    private final LinkedHashMap<Long, TerminalRecord> terminal = new LinkedHashMap<>();
    private final Map<UUID, OwnerSummary> owners = new HashMap<>();
    private UnknownTagFields unknownFields = UnknownTagFields.empty();

    public static LetterReplyData create() {
        return new LetterReplyData();
    }

    public static LetterReplyData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(factory(), DATA_NAME);
    }

    public static Factory<LetterReplyData> factory() {
        return new Factory<>(LetterReplyData::create, LetterReplyData::load);
    }

    public static LetterReplyData load(CompoundTag tag, HolderLookup.Provider registries) {
        LetterReplyData data = new LetterReplyData();
        int loadedVersion = tag.contains("schema_version") ? tag.getInt("schema_version") : CURRENT_SCHEMA_VERSION;
        data.schemaVersion = Math.max(loadedVersion, CURRENT_SCHEMA_VERSION);
        data.nextRecordId = Math.max(1, tag.getLong("next_record_id"));
        data.unknownFields = UnknownTagFields.capture(tag, ROOT_KEYS);

        ListTag activeRows = tag.getList("active", Tag.TAG_COMPOUND);
        for (int i = 0; i < activeRows.size(); i++) {
            CompoundTag row = activeRows.getCompound(i);
            if (!row.hasUUID("owner")) {
                continue;
            }
            ReplyRecord record = new ReplyRecord();
            record.id = row.getLong("id");
            record.owner = row.getUUID("owner");
            record.postedEpoch = row.getLong("posted_epoch");
            record.itemId = row.getString("item_id");
            record.title = row.getString("title");
            record.signature = row.getString("signature");
            record.quote = row.getString("quote");
            record.fingerprint = row.getString("fingerprint");
            record.status = row.getString("status");
            record.postedBeforeRescue = row.getBoolean("posted_before_rescue");
            record.rescueBatch = row.getBoolean("rescue_batch");
            record.dueEpoch = row.getLong("due_epoch");
            record.scheduleDay = row.contains("schedule_day") ? row.getLong("schedule_day") : Long.MIN_VALUE;
            record.misdeliveryRoll = row.getInt("misdelivery_roll");
            record.misdeliveryVariant = row.contains("misdelivery_variant") ? row.getInt("misdelivery_variant") : -1;
            record.unknownFields = UnknownTagFields.capture(row, RECORD_KEYS);
            if (record.id > 0) {
                data.active.put(record.id, record);
            }
        }

        ListTag terminalRows = tag.getList("terminal", Tag.TAG_COMPOUND);
        for (int i = 0; i < terminalRows.size(); i++) {
            CompoundTag row = terminalRows.getCompound(i);
            if (!row.hasUUID("owner")) {
                continue;
            }
            TerminalRecord record = new TerminalRecord();
            record.id = row.getLong("id");
            record.owner = row.getUUID("owner");
            record.terminalState = row.getString("terminal_state");
            record.terminalEpoch = row.getLong("terminal_epoch");
            record.itemId = row.getString("item_id");
            record.title = row.getString("title");
            record.quote = row.getString("quote");
            record.fingerprint = row.getString("fingerprint");
            record.rescueBatch = row.getBoolean("rescue_batch");
            record.misdeliveryVariant = row.contains("misdelivery_variant") ? row.getInt("misdelivery_variant") : -1;
            record.replyTemplate = row.contains("reply_template") ? row.getInt("reply_template") : -1;
            record.unknownFields = UnknownTagFields.capture(row, TERMINAL_KEYS);
            if (record.id > 0) {
                data.terminal.put(record.id, record);
            }
        }

        ListTag ownerRows = tag.getList("owners", Tag.TAG_COMPOUND);
        for (int i = 0; i < ownerRows.size(); i++) {
            CompoundTag row = ownerRows.getCompound(i);
            if (!row.hasUUID("owner")) {
                continue;
            }
            OwnerSummary summary = new OwnerSummary();
            summary.owner = row.getUUID("owner");
            summary.lastScheduledDay = row.contains("last_scheduled_day") ? row.getLong("last_scheduled_day") : Long.MIN_VALUE;
            summary.rescueScheduleInitialized = row.getBoolean("rescue_schedule_initialized");
            summary.rescueBatchDelivered = row.getInt("rescue_batch_delivered");
            summary.auraIndex = row.getInt("aura_index");
            summary.normalRepliesDelivered = row.getInt("normal_replies_delivered");
            summary.deliveredTotal = row.getInt("delivered_total");
            summary.misdeliveredTotal = row.getInt("misdelivered_total");
            summary.expiredTotal = row.getInt("expired_total");
            summary.unknownFields = UnknownTagFields.capture(row, OWNER_KEYS);
            data.owners.put(summary.owner, summary);
        }
        long highest = Math.max(data.active.keySet().stream().mapToLong(Long::longValue).max().orElse(0),
                data.terminal.keySet().stream().mapToLong(Long::longValue).max().orElse(0));
        data.nextRecordId = Math.max(data.nextRecordId, highest + 1);
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        schemaVersion = Math.max(schemaVersion, CURRENT_SCHEMA_VERSION);
        tag.putInt("schema_version", schemaVersion);
        tag.putLong("next_record_id", nextRecordId);

        ListTag activeRows = new ListTag();
        for (ReplyRecord record : active.values()) {
            CompoundTag row = new CompoundTag();
            row.putLong("id", record.id);
            row.putUUID("owner", record.owner);
            row.putLong("posted_epoch", record.postedEpoch);
            row.putString("item_id", record.itemId);
            row.putString("title", record.title);
            row.putString("signature", record.signature);
            row.putString("quote", record.quote);
            row.putString("fingerprint", record.fingerprint);
            row.putString("status", record.status);
            row.putBoolean("posted_before_rescue", record.postedBeforeRescue);
            row.putBoolean("rescue_batch", record.rescueBatch);
            row.putLong("due_epoch", record.dueEpoch);
            row.putLong("schedule_day", record.scheduleDay);
            row.putInt("misdelivery_roll", record.misdeliveryRoll);
            row.putInt("misdelivery_variant", record.misdeliveryVariant);
            record.unknownFields.mergeInto(row);
            activeRows.add(row);
        }
        tag.put("active", activeRows);

        ListTag terminalRows = new ListTag();
        for (TerminalRecord record : terminal.values()) {
            CompoundTag row = new CompoundTag();
            row.putLong("id", record.id);
            row.putUUID("owner", record.owner);
            row.putString("terminal_state", record.terminalState);
            row.putLong("terminal_epoch", record.terminalEpoch);
            row.putString("item_id", record.itemId);
            row.putString("title", record.title);
            row.putString("quote", record.quote);
            row.putString("fingerprint", record.fingerprint);
            row.putBoolean("rescue_batch", record.rescueBatch);
            row.putInt("misdelivery_variant", record.misdeliveryVariant);
            row.putInt("reply_template", record.replyTemplate);
            record.unknownFields.mergeInto(row);
            terminalRows.add(row);
        }
        tag.put("terminal", terminalRows);

        ListTag ownerRows = new ListTag();
        List<OwnerSummary> sortedOwners = new ArrayList<>(owners.values());
        sortedOwners.sort(java.util.Comparator.comparing(summary -> summary.owner.toString()));
        for (OwnerSummary summary : sortedOwners) {
            CompoundTag row = new CompoundTag();
            row.putUUID("owner", summary.owner);
            row.putLong("last_scheduled_day", summary.lastScheduledDay);
            row.putBoolean("rescue_schedule_initialized", summary.rescueScheduleInitialized);
            row.putInt("rescue_batch_delivered", summary.rescueBatchDelivered);
            row.putInt("aura_index", summary.auraIndex);
            row.putInt("normal_replies_delivered", summary.normalRepliesDelivered);
            row.putInt("delivered_total", summary.deliveredTotal);
            row.putInt("misdelivered_total", summary.misdeliveredTotal);
            row.putInt("expired_total", summary.expiredTotal);
            summary.unknownFields.mergeInto(row);
            ownerRows.add(row);
        }
        tag.put("owners", ownerRows);
        unknownFields.mergeInto(tag);
        return tag;
    }

    long allocateRecordId() {
        return nextRecordId++;
    }

    public long peekNextRecordId() {
        return nextRecordId;
    }

    OwnerSummary owner(UUID owner) {
        return owners.computeIfAbsent(owner, id -> {
            OwnerSummary summary = new OwnerSummary();
            summary.owner = id;
            return summary;
        });
    }

    void putActive(ReplyRecord record) {
        active.put(record.id, record);
    }

    ReplyRecord mutableActive(long id) {
        return active.get(id);
    }

    ReplyRecord removeActive(long id) {
        return active.remove(id);
    }

    void putTerminal(TerminalRecord record) {
        terminal.put(record.id, record);
    }

    void removeTerminal(long id) {
        terminal.remove(id);
    }

    public List<ReplyRecord> activeRecords() {
        List<ReplyRecord> copy = new ArrayList<>();
        for (ReplyRecord record : active.values()) {
            copy.add(record.copy());
        }
        return Collections.unmodifiableList(copy);
    }

    public List<TerminalRecord> terminalRecords() {
        List<TerminalRecord> copy = new ArrayList<>();
        for (TerminalRecord record : terminal.values()) {
            copy.add(record.copy());
        }
        return Collections.unmodifiableList(copy);
    }

    public OwnerSummary ownerSummary(UUID owner) {
        OwnerSummary summary = owners.get(owner);
        return summary == null ? null : summary.copy();
    }

    public int schemaVersion() {
        return schemaVersion;
    }
}
