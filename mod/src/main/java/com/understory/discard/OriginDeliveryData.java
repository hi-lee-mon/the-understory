package com.understory.discard;

import com.understory.salvage.ContentPlacementIds;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * VS-18/HG-0106a：由来物スナップショットと配達状態を保持する共有層 SavedData。
 *
 * active-in-flow（undelivered/materialized）だけが ItemStack snapshot を持つ。
 * item-custody（held_for_return/returned_to_owner）と closed（degraded/invalid）は、
 * hidden重複取得防止と将来の返却導線に必要な compact metadata だけを残す。
 * 個数の不変条件は memoryCount = activeMemoryCount + degradedCount + custodyCount。
 */
public class OriginDeliveryData extends SavedData {
    public static final int CURRENT_SCHEMA_VERSION = 2;
    private static final int UNVERSIONED_SCHEMA_VERSION = 1;
    public static final String DATA_NAME = "understory_origin_deliveries";

    public static final String STATUS_UNDELIVERED = "undelivered";
    public static final String STATUS_MATERIALIZED = "materialized";
    public static final String STATUS_HELD_FOR_RETURN = "held_for_return";
    public static final String STATUS_RETURNED_TO_OWNER = "returned_to_owner";
    public static final String STATUS_INVALID = "invalid";
    public static final String STATUS_DEGRADED = "degraded";

    private int schemaVersion = CURRENT_SCHEMA_VERSION;
    private int nextSequence = 1;
    private final Map<String, DeliveryRecord> records = new HashMap<>();
    private final Map<String, Set<String>> idsByStatus = new HashMap<>();
    private final Map<String, Set<String>> idsByDevice = new HashMap<>();
    private final Map<UUID, Set<String>> idsByOwner = new HashMap<>();
    private boolean indexesValid;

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
        /** 初期に個別記憶へ入った個数。容量計算の後方互換のため v2 でも不変の正本として残す。 */
        public int memoryCount = 1;
        /** まだ流れの中にある個数。HG-0106aでは投入数と同じに保ち、HG-0106dで縮退する。 */
        public int activeMemoryCount = 1;
        public int degradedCount;
        public int custodyCount;
        public String itemId = "";
        public String customName = "";
        public CompoundTag itemTag = new CompoundTag();
        public boolean hasPosition;
        public long position;
        public UUID heldBy;

        public String placementId() {
            return ContentPlacementIds.originDelivery(id);
        }

        private DeliveryRecord copy() {
            return copy(true);
        }

        private DeliveryRecord copyForIndex() {
            DeliveryRecord copy = copy(false);
            // 巡回用projectionはsnapshotを複製も共有もしない。実物品が必要な経路だけrecord(id)を使う。
            copy.itemTag = new CompoundTag();
            return copy;
        }

        private DeliveryRecord copy(boolean deepItemTag) {
            DeliveryRecord copy = new DeliveryRecord();
            copy.id = id;
            copy.sequence = sequence;
            copy.ownerUuid = ownerUuid;
            copy.ownerName = ownerName;
            copy.discardedLocation = discardedLocation;
            copy.originType = originType;
            copy.flavor = flavor;
            copy.destination = destination;
            copy.status = status;
            copy.deviceKey = deviceKey;
            copy.deviceType = deviceType;
            copy.namedDevice = namedDevice;
            copy.invitationBait = invitationBait;
            copy.gameTime = gameTime;
            copy.serializedBytes = serializedBytes;
            copy.memoryCount = memoryCount;
            copy.activeMemoryCount = activeMemoryCount;
            copy.degradedCount = degradedCount;
            copy.custodyCount = custodyCount;
            copy.itemId = itemId;
            copy.customName = customName;
            copy.itemTag = deepItemTag ? itemTag.copy() : itemTag;
            copy.hasPosition = hasPosition;
            copy.position = position;
            copy.heldBy = heldBy;
            return copy;
        }
    }

    public static boolean isActiveInFlow(String status) {
        return STATUS_UNDELIVERED.equals(status) || STATUS_MATERIALIZED.equals(status);
    }

    public static boolean isItemCustody(String status) {
        return STATUS_HELD_FOR_RETURN.equals(status) || STATUS_RETURNED_TO_OWNER.equals(status);
    }

    public static boolean isClosed(String status) {
        return STATUS_DEGRADED.equals(status) || STATUS_INVALID.equals(status);
    }

    public static OriginDeliveryData create() {
        return new OriginDeliveryData();
    }

    public static OriginDeliveryData load(CompoundTag tag, HolderLookup.Provider registries) {
        OriginDeliveryData data = new OriginDeliveryData();
        int loadedVersion = tag.contains("schema_version") ? tag.getInt("schema_version") : UNVERSIONED_SCHEMA_VERSION;
        data.schemaVersion = Math.max(loadedVersion, CURRENT_SCHEMA_VERSION);
        boolean legacyV1 = loadedVersion < 2;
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
                record.activeMemoryCount = row.contains("active_memory_count") ? row.getInt("active_memory_count") : -1;
                record.degradedCount = row.getInt("degraded_count");
                record.custodyCount = row.getInt("custody_count");
                record.itemId = row.getString("item_id");
                record.customName = row.getString("custom_name");
                record.itemTag = row.getCompound("item").copy();
                record.hasPosition = row.contains("position");
                record.position = record.hasPosition ? row.getLong("position") : 0L;
                if (row.hasUUID("held_by")) {
                    record.heldBy = row.getUUID("held_by");
                }
                if (legacyV1 || record.itemId.isEmpty()) {
                    fillItemMetadata(record, registries);
                }
                normalizeRecord(record);
                data.storeLoadedRecord(record);
                data.nextSequence = Math.max(data.nextSequence, record.sequence + 1);
            } catch (Exception ignored) {
                // 壊れた1行だけで配達台帳全体を読み落とさない。
            }
        }
        data.invalidateIndexes();
        return data;
    }

    private static void fillItemMetadata(DeliveryRecord record, HolderLookup.Provider registries) {
        if (record.itemId.isEmpty()) {
            record.itemId = record.itemTag.getString("id");
        }
        if (!record.itemTag.isEmpty() && (record.itemId.isEmpty() || record.customName.isEmpty())) {
            ItemStack.parse(registries, record.itemTag.copy()).ifPresent(stack -> {
                if (record.itemId.isEmpty()) {
                    record.itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
                }
                if (record.customName.isEmpty() && stack.has(DataComponents.CUSTOM_NAME)) {
                    record.customName = stack.get(DataComponents.CUSTOM_NAME).getString();
                }
            });
        }
    }

    private void storeLoadedRecord(DeliveryRecord record) {
        records.put(record.id, record.copy());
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
            row.putInt("active_memory_count", Math.max(0, record.activeMemoryCount));
            row.putInt("degraded_count", Math.max(0, record.degradedCount));
            row.putInt("custody_count", Math.max(0, record.custodyCount));
            row.putString("item_id", record.itemId);
            row.putString("custom_name", record.customName);
            if (isActiveInFlow(record.status)) {
                row.put("item", record.itemTag.copy());
            }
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
        for (DeliveryRecord record : snapshot.records.values()) {
            records.put(record.id, record.copy());
        }
        invalidateIndexes();
        setDirty();
    }

    /** 現行の累積capacity意味を保つ。compact化後も memoryCount は初期投入個数なので、terminal行も従来どおり数える。 */
    public int countForDevice(String deviceKey) {
        ensureIndexes();
        long count = 0;
        for (String id : idsByDevice.getOrDefault(deviceKey, Set.of())) {
            DeliveryRecord record = records.get(id);
            if (record != null && !STATUS_INVALID.equals(record.status)) {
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

    /** 保存済みレコードの追加。createRecordで作った下書きはここで正本へコピーする。 */
    public void put(DeliveryRecord record) {
        DeliveryRecord stored = record.copy();
        normalizeRecord(stored);
        records.put(stored.id, stored);
        nextSequence = Math.max(nextSequence, stored.sequence + 1);
        invalidateIndexes();
        setDirty();
    }

    /** snapshot込みの読み出しはコピーを返す。状態遷移はmark系メソッドだけが正本へ行う。 */
    public Optional<DeliveryRecord> record(String id) {
        DeliveryRecord record = records.get(id);
        return record == null ? Optional.empty() : Optional.of(record.copy());
    }

    /** status/owner/device/destinationだけを見るホットパス用の軽量projection。itemTagは空になる。 */
    public Optional<DeliveryRecord> recordMetadata(String id) {
        DeliveryRecord record = records.get(id);
        return record == null ? Optional.empty() : Optional.of(record.copyForIndex());
    }

    /** 検証用の全件読み出し。ホットパスではstatus/device/owner別の索引APIを使う。 */
    public Map<String, DeliveryRecord> recordsView() {
        Map<String, DeliveryRecord> copy = new HashMap<>();
        for (Map.Entry<String, DeliveryRecord> entry : records.entrySet()) {
            copy.put(entry.getKey(), entry.getValue().copy());
        }
        return Map.copyOf(copy);
    }

    public List<DeliveryRecord> activeRecords() {
        ensureIndexes();
        List<DeliveryRecord> result = new ArrayList<>();
        addCopies(result, idsByStatus.getOrDefault(STATUS_UNDELIVERED, Set.of()));
        addCopies(result, idsByStatus.getOrDefault(STATUS_MATERIALIZED, Set.of()));
        return result;
    }

    public List<DeliveryRecord> recordsForOwner(UUID owner) {
        ensureIndexes();
        List<DeliveryRecord> result = new ArrayList<>();
        addCopies(result, idsByOwner.getOrDefault(owner, Set.of()));
        return result;
    }

    public List<DeliveryRecord> recordsForDevice(String deviceKey) {
        ensureIndexes();
        List<DeliveryRecord> result = new ArrayList<>();
        addCopies(result, idsByDevice.getOrDefault(deviceKey, Set.of()));
        return result;
    }

    private void addCopies(List<DeliveryRecord> result, Set<String> ids) {
        for (String id : ids) {
            DeliveryRecord record = records.get(id);
            if (record != null) {
                result.add(record.copyForIndex());
            }
        }
    }

    public void markMaterialized(String id, long position) {
        DeliveryRecord record = records.get(id);
        if (record == null) {
            return;
        }
        record.status = STATUS_MATERIALIZED;
        record.hasPosition = true;
        record.position = position;
        invalidateIndexes();
        setDirty();
    }

    public void markInvalid(String id) {
        DeliveryRecord record = records.get(id);
        if (record == null || STATUS_INVALID.equals(record.status)) {
            return;
        }
        if (record.activeMemoryCount > 0) {
            record.degradedCount = saturatingAdd(record.degradedCount, record.activeMemoryCount);
            record.activeMemoryCount = 0;
        }
        record.status = STATUS_INVALID;
        compactSnapshot(record);
        invalidateIndexes();
        setDirty();
    }

    /** 拾得をcompact archiveへ確定する。既にterminalなら重複防止は成立済みなのでtrueを返す。 */
    public boolean markPicked(String id, UUID picker, boolean ownerPicked) {
        DeliveryRecord record = records.get(id);
        if (record == null) {
            return false;
        }
        if (isItemCustody(record.status) || isClosed(record.status)) {
            return true;
        }
        if (record.activeMemoryCount > 0) {
            record.custodyCount = saturatingAdd(record.custodyCount, record.activeMemoryCount);
            record.activeMemoryCount = 0;
        }
        record.heldBy = picker;
        record.status = ownerPicked ? STATUS_RETURNED_TO_OWNER : STATUS_HELD_FOR_RETURN;
        compactSnapshot(record);
        invalidateIndexes();
        setDirty();
        return true;
    }

    private static void compactSnapshot(DeliveryRecord record) {
        if (!isActiveInFlow(record.status)) {
            record.itemTag = new CompoundTag();
        }
    }

    private static void normalizeRecord(DeliveryRecord record) {
        record.memoryCount = Math.max(1, record.memoryCount);
        record.degradedCount = Math.max(0, Math.min(record.degradedCount, record.memoryCount));
        if (isActiveInFlow(record.status)) {
            // 部分degrade済みのactive行だけ degraded を残し、残りは流れの中の個数へ戻す。
            record.activeMemoryCount = record.memoryCount - record.degradedCount;
            record.custodyCount = 0;
        } else if (isItemCustody(record.status)) {
            // 拾得後は active を残さず、degrade済みでない分を物品側のcustodyとみなす。
            record.activeMemoryCount = 0;
            record.custodyCount = record.memoryCount - record.degradedCount;
        } else {
            // degraded/invalid/unknownはclosedとして扱い、初期個数をactive/custodyへ残さない。
            record.activeMemoryCount = 0;
            record.custodyCount = 0;
            record.degradedCount = record.memoryCount;
        }
        if (!isActiveInFlow(record.status)) {
            compactSnapshot(record);
        }
    }

    private static int saturatingAdd(int left, int right) {
        long sum = (long) left + (long) Math.max(0, right);
        return sum >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) sum;
    }

    /** 検証が他プレイヤーの配達待ちに影響されないよう、保存前後で復元する前提で全行を隔離する。 */
    public void clearAllForTest() {
        records.clear();
        nextSequence = 1;
        invalidateIndexes();
        setDirty();
    }

    /** 検証が汎用ワールドで繰り返し立つよう、対象所有者の行だけを隔離して消す。 */
    public void clearOwnerRecords(UUID owner) {
        List<String> keys = new ArrayList<>();
        for (DeliveryRecord record : records.values()) {
            if (owner.equals(record.ownerUuid)) {
                keys.add(record.id);
            }
        }
        for (String key : keys) {
            records.remove(key);
        }
        if (!keys.isEmpty()) {
            invalidateIndexes();
            setDirty();
        }
    }

    public int schemaVersion() {
        return schemaVersion;
    }

    private void invalidateIndexes() {
        indexesValid = false;
    }

    private void ensureIndexes() {
        if (!indexesValid) {
            rebuildIndexes();
        }
    }

    private void rebuildIndexes() {
        idsByStatus.clear();
        idsByDevice.clear();
        idsByOwner.clear();
        for (DeliveryRecord record : records.values()) {
            idsByStatus.computeIfAbsent(record.status, key -> new HashSet<>()).add(record.id);
            idsByDevice.computeIfAbsent(record.deviceKey, key -> new HashSet<>()).add(record.id);
            if (record.ownerUuid != null) {
                idsByOwner.computeIfAbsent(record.ownerUuid, key -> new HashSet<>()).add(record.id);
            }
        }
        indexesValid = true;
    }

    public static Factory<OriginDeliveryData> factory() {
        return new Factory<>(OriginDeliveryData::create, OriginDeliveryData::load);
    }
}
