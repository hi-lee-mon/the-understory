package com.understory.discard;

import com.understory.salvage.ContentPlacementIds;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * VS-18：由来物スナップショットと配達状態を保持する共有層 SavedData。
 * 所有者オフラインでも実体化できるよう、ItemStack 本体は個人層でなくここへ置く。
 */
public class OriginDeliveryData extends SavedData {
    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final String DATA_NAME = "understory_origin_deliveries";

    public static final String STATUS_UNDELIVERED = "undelivered";
    public static final String STATUS_MATERIALIZED = "materialized";
    public static final String STATUS_HELD_FOR_RETURN = "held_for_return";
    public static final String STATUS_RETURNED_TO_OWNER = "returned_to_owner";
    public static final String STATUS_INVALID = "invalid";

    private int schemaVersion = CURRENT_SCHEMA_VERSION;
    private int nextSequence = 1;
    private final Map<String, DeliveryRecord> records = new HashMap<>();

    public static final class DeliveryRecord {
        public String id = "";
        public int sequence;
        public UUID ownerUuid;
        public String ownerName = "";
        public String discardedLocation = "";
        public String originType = "origin_object";
        public String flavor = "";
        public String destination = "";
        public String status = STATUS_UNDELIVERED;
        public String deviceKey = "";
        public String deviceType = "l1";
        public boolean namedDevice;
        public boolean invitationBait;
        public long gameTime;
        public int serializedBytes;
        public int memoryCount = 1;
        public CompoundTag itemTag = new CompoundTag();
        public boolean hasPosition;
        public long position;
        public UUID heldBy;

        public String placementId() {
            return ContentPlacementIds.originDelivery(id);
        }
    }

    public static OriginDeliveryData create() {
        return new OriginDeliveryData();
    }

    public static OriginDeliveryData load(CompoundTag tag, HolderLookup.Provider registries) {
        OriginDeliveryData data = new OriginDeliveryData();
        data.schemaVersion = tag.contains("schema_version") ? tag.getInt("schema_version") : CURRENT_SCHEMA_VERSION;
        data.nextSequence = Math.max(1, tag.getInt("next_sequence"));
        ListTag rows = tag.getList("records", Tag.TAG_COMPOUND);
        for (int i = 0; i < rows.size(); i++) {
            try {
                CompoundTag row = rows.getCompound(i);
                DeliveryRecord record = new DeliveryRecord();
                record.id = row.getString("id");
                if (record.id.isEmpty()) {
                    continue;
                }
                record.sequence = row.getInt("sequence");
                if (row.hasUUID("owner_uuid")) {
                    record.ownerUuid = row.getUUID("owner_uuid");
                }
                record.ownerName = row.getString("owner_name");
                record.discardedLocation = row.getString("discarded_location");
                record.originType = row.getString("origin_type");
                record.flavor = row.getString("flavor");
                record.destination = row.getString("destination");
                record.status = row.getString("status");
                record.deviceKey = row.getString("device_key");
                record.deviceType = row.getString("device_type");
                record.namedDevice = row.getBoolean("named_device");
                record.invitationBait = row.getBoolean("invitation_bait");
                record.gameTime = row.getLong("game_time");
                record.serializedBytes = row.getInt("serialized_bytes");
                record.memoryCount = Math.max(1, row.getInt("memory_count"));
                record.itemTag = row.getCompound("item").copy();
                record.hasPosition = row.contains("position");
                record.position = record.hasPosition ? row.getLong("position") : 0L;
                if (row.hasUUID("held_by")) {
                    record.heldBy = row.getUUID("held_by");
                }
                data.records.put(record.id, record);
                data.nextSequence = Math.max(data.nextSequence, record.sequence + 1);
            } catch (Exception ignored) {
                // 壊れた1行だけで配達台帳全体を読み落とさない。
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("schema_version", schemaVersion);
        tag.putInt("next_sequence", nextSequence);
        ListTag rows = new ListTag();
        for (DeliveryRecord record : records.values()) {
            CompoundTag row = new CompoundTag();
            row.putString("id", record.id);
            row.putInt("sequence", record.sequence);
            if (record.ownerUuid != null) {
                row.putUUID("owner_uuid", record.ownerUuid);
            }
            row.putString("owner_name", record.ownerName);
            row.putString("discarded_location", record.discardedLocation);
            row.putString("origin_type", record.originType);
            row.putString("flavor", record.flavor);
            row.putString("destination", record.destination);
            row.putString("status", record.status);
            row.putString("device_key", record.deviceKey);
            row.putString("device_type", record.deviceType);
            row.putBoolean("named_device", record.namedDevice);
            row.putBoolean("invitation_bait", record.invitationBait);
            row.putLong("game_time", record.gameTime);
            row.putInt("serialized_bytes", record.serializedBytes);
            row.putInt("memory_count", record.memoryCount);
            row.put("item", record.itemTag.copy());
            if (record.hasPosition) {
                row.putLong("position", record.position);
            }
            if (record.heldBy != null) {
                row.putUUID("held_by", record.heldBy);
            }
            rows.add(row);
        }
        tag.put("records", rows);
        return tag;
    }

    public void restoreFrom(CompoundTag tag, HolderLookup.Provider registries) {
        OriginDeliveryData snapshot = load(tag, registries);
        schemaVersion = snapshot.schemaVersion;
        nextSequence = snapshot.nextSequence;
        records.clear();
        records.putAll(snapshot.records);
        setDirty();
    }

    public int countForDevice(String deviceKey) {
        long count = 0;
        for (DeliveryRecord record : records.values()) {
            if (deviceKey.equals(record.deviceKey) && !STATUS_INVALID.equals(record.status)) {
                count += Math.max(1, record.memoryCount);
                if (count >= Integer.MAX_VALUE) {
                    return Integer.MAX_VALUE;
                }
            }
        }
        return (int) count;
    }

    public DeliveryRecord createRecord(String ownerKey) {
        DeliveryRecord record = new DeliveryRecord();
        record.sequence = nextSequence++;
        record.id = ownerKey + ":" + record.sequence;
        setDirty();
        return record;
    }

    /** 保存済みレコードの追加。移行と検証が台帳へ直接状態を作るために使う。 */
    public void put(DeliveryRecord record) {
        records.put(record.id, record);
        nextSequence = Math.max(nextSequence, record.sequence + 1);
        setDirty();
    }

    public Optional<DeliveryRecord> record(String id) {
        return Optional.ofNullable(records.get(id));
    }

    public Map<String, DeliveryRecord> recordsView() {
        return Map.copyOf(records);
    }

    public void markMaterialized(String id, long position) {
        DeliveryRecord record = records.get(id);
        if (record == null) {
            return;
        }
        record.status = STATUS_MATERIALIZED;
        record.hasPosition = true;
        record.position = position;
        setDirty();
    }

    public void markInvalid(String id) {
        DeliveryRecord record = records.get(id);
        if (record == null) {
            return;
        }
        record.status = STATUS_INVALID;
        setDirty();
    }

    public void markPicked(String id, UUID picker, boolean ownerPicked) {
        DeliveryRecord record = records.get(id);
        if (record == null) {
            return;
        }
        record.heldBy = picker;
        record.status = ownerPicked ? STATUS_RETURNED_TO_OWNER : STATUS_HELD_FOR_RETURN;
        setDirty();
    }

    /** 検証が他プレイヤーの配達待ちに影響されないよう、保存前後で復元する前提で全行を隔離する。 */
    public void clearAllForTest() {
        records.clear();
        nextSequence = 1;
        setDirty();
    }

    /** 検証が汎用ワールドで繰り返し立つよう、対象所有者の行だけを隔離して消す。 */
    public void clearOwnerRecords(UUID owner) {
        java.util.List<String> keys = records.values().stream()
                .filter(record -> owner.equals(record.ownerUuid))
                .map(record -> record.id)
                .toList();
        for (String key : keys) {
            records.remove(key);
        }
        if (!keys.isEmpty()) {
            setDirty();
        }
    }

    public int schemaVersion() {
        return schemaVersion;
    }

    public static Factory<OriginDeliveryData> factory() {
        return new Factory<>(OriginDeliveryData::create, OriginDeliveryData::load);
    }
}
