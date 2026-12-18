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
 * HG-0106dでは、個別性を失って集約漂着へ移った個数を owner×item の degrade 集計として同じSavedDataへ残す。
 */
public class OriginDeliveryData extends SavedData {
    public static final int CURRENT_SCHEMA_VERSION = 3;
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
    /** keyは `<ownerUuid>|<itemId>`。heap表示側でitemIdから広い素材系へ縮約する。 */
    private final Map<String, Integer> degradedAggregateCounts = new HashMap<>();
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
        /** まだ流れの中にある個数。canonical degradationで減り、custody/closedでは0になる。 */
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
                // v3未満にはowner×item集計がない。過去にclosed化した分はどこにも表示されず物品量が無へ消えるため、
                // owner/itemIdが残るdegraded/invalid行だけ一度だけ集約へ引き継ぐ。
                if (loadedVersion < CURRENT_SCHEMA_VERSION
                        && (STATUS_DEGRADED.equals(record.status) || STATUS_INVALID.equals(record.status))
                        && record.ownerUuid != null
                        && record.itemId != null
                        && !record.itemId.isEmpty()
                        && record.degradedCount > 0) {
                    data.addDegradedAggregate(record.ownerUuid, record.itemId, record.degradedCount);
                }
                data.storeLoadedRecord(record);
                data.nextSequence = Math.max(data.nextSequence, record.sequence + 1);
            } catch (Exception ignored) {
                // 壊れた1行だけで配達台帳全体を読み落とさない。
            }
        }
        ListTag aggregateRows = tag.getList("degraded_aggregate", Tag.TAG_COMPOUND);
        for (int i = 0; i < aggregateRows.size(); i++) {
            try {
                CompoundTag row = aggregateRows.getCompound(i);
                if (!row.hasUUID("owner_uuid")) {
                    continue;
                }
                String itemId = row.getString("item_id");
                int count = row.getInt("count");
                if (!itemId.isEmpty() && count > 0) {
                    data.degradedAggregateCounts.merge(
                            degradedAggregateKey(row.getUUID("owner_uuid"), itemId),
                            Math.min(Integer.MAX_VALUE, count),
                            Math::max);
                }
            } catch (Exception ignored) {
                // 集計の壊れた1行だけで配達台帳全体を読み落とさない。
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
        ListTag aggregateRows = new ListTag();
        for (Map.Entry<String, Integer> entry : degradedAggregateCounts.entrySet()) {
            int separator = entry.getKey().indexOf('|');
            if (separator <= 0 || separator == entry.getKey().length() - 1 || entry.getValue() <= 0) {
                continue;
            }
            try {
                CompoundTag row = new CompoundTag();
                row.putUUID("owner_uuid", UUID.fromString(entry.getKey().substring(0, separator)));
                row.putString("item_id", entry.getKey().substring(separator + 1));
                row.putInt("count", entry.getValue());
                aggregateRows.add(row);
            } catch (IllegalArgumentException ignored) {
                // owner UUIDが壊れた内部keyは保存しない。正本はrecords側のdegradedCountでも不変条件を保つ。
            }
        }
        tag.put("degraded_aggregate", aggregateRows);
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
        degradedAggregateCounts.clear();
        degradedAggregateCounts.putAll(snapshot.degradedAggregateCounts);
        invalidateIndexes();
        setDirty();
    }

    /** HG-0106dの容量意味。流れの中にあるactive memoryだけを数え、custody/closedでは解放する。 */
    public int countForDevice(String deviceKey) {
        ensureIndexes();
        long count = 0;
        for (String id : idsByDevice.getOrDefault(deviceKey, Set.of())) {
            DeliveryRecord record = records.get(id);
            if (record != null && isActiveInFlow(record.status)) {
                count += Math.max(0, record.activeMemoryCount);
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

    /** degrade候補の選択用。古い流れほど先に弱まるよう、投入時刻→sequenceの順で返す。itemTagは複製しない。 */
    public List<DeliveryRecord> activeRecordsForDeviceOldest(String deviceKey) {
        ensureIndexes();
        List<DeliveryRecord> result = new ArrayList<>();
        for (String id : idsByDevice.getOrDefault(deviceKey, Set.of())) {
            DeliveryRecord record = records.get(id);
            if (record != null && isActiveInFlow(record.status) && record.activeMemoryCount > 0) {
                result.add(record.copyForIndex());
            }
        }
        result.sort((left, right) -> {
            int time = Long.compare(left.gameTime, right.gameTime);
            if (time != 0) {
                return time;
            }
            int sequence = Integer.compare(left.sequence, right.sequence);
            return sequence != 0 ? sequence : left.id.compareTo(right.id);
        });
        return result;
    }

    /** heap再同期でowner名だけが必要な経路のため、snapshotを複製せず最初の非空名を返す。 */
    public Optional<String> ownerName(UUID owner) {
        ensureIndexes();
        for (String id : idsByOwner.getOrDefault(owner, Set.of())) {
            DeliveryRecord record = records.get(id);
            if (record != null && record.ownerName != null && !record.ownerName.isEmpty()) {
                return Optional.of(record.ownerName);
            }
        }
        return Optional.empty();
    }

    /**
     * active memoryを個数単位で集約漂着へ縮退する。
     * memoryCountは初期投入個数なので変えず、degradedCountとowner×item集計を増やしてactiveを減らす。
     * 0件になったrecordだけclosed degradedへ進める。返り値は実際に縮退した個数。
     */
    public int degradeMemory(String id, int amount) {
        if (amount <= 0) {
            return 0;
        }
        DeliveryRecord record = records.get(id);
        if (record == null || !isActiveInFlow(record.status) || record.activeMemoryCount <= 0) {
            return 0;
        }
        int degraded = Math.min(amount, record.activeMemoryCount);
        record.degradedCount = saturatingAdd(record.degradedCount, degraded);
        // 状態遷移と集約は同じ操作で進める。呼び出し側が片方だけ更新して物品量を無へ消す形を防ぐ。
        if (record.ownerUuid != null && record.itemId != null && !record.itemId.isEmpty()) {
            addDegradedAggregate(record.ownerUuid, record.itemId, degraded);
        }
        record.activeMemoryCount = Math.max(0, record.activeMemoryCount - degraded);
        if (!record.itemTag.isEmpty()) {
            // active memory量が正本。snapshot側のcountが保存破損でずれていても、degrade後は同じ量へ修復する。
            record.itemTag.putInt("count", record.activeMemoryCount);
        }
        if (record.activeMemoryCount == 0) {
            record.status = STATUS_DEGRADED;
            compactSnapshot(record);
        }
        invalidateIndexes();
        setDirty();
        return degraded;
    }

    /** degradeした物品量を owner×item の集約へ飽和加算する。配達行と同じSavedDataなので状態遷移と原子性を保つ。 */
    public void addDegradedAggregate(UUID owner, String itemId, int count) {
        if (owner == null || itemId == null || itemId.isEmpty() || count <= 0) {
            return;
        }
        String key = degradedAggregateKey(owner, itemId);
        int current = degradedAggregateCounts.getOrDefault(key, 0);
        degradedAggregateCounts.put(key, saturatingAdd(current, count));
        setDirty();
    }

    /** heap表示用の itemId→degrade個数 projection。内部key形式は外へ出さない。 */
    public Map<String, Integer> degradedAggregateForOwner(UUID owner) {
        if (owner == null) {
            return Map.of();
        }
        String prefix = owner + "|";
        Map<String, Integer> result = new HashMap<>();
        for (Map.Entry<String, Integer> entry : degradedAggregateCounts.entrySet()) {
            if (entry.getKey().startsWith(prefix) && entry.getValue() > 0) {
                result.put(entry.getKey().substring(prefix.length()), entry.getValue());
            }
        }
        return Map.copyOf(result);
    }

    public int degradedAggregateCount(UUID owner) {
        long count = 0;
        for (int value : degradedAggregateForOwner(owner).values()) {
            count += value;
            if (count >= Integer.MAX_VALUE) {
                return Integer.MAX_VALUE;
            }
        }
        return (int) count;
    }

    /** 歴史上個別記憶へ入ったことがあるか。不在札のever側を明示する。 */
    public boolean everIndividualOrigin(UUID owner) {
        if (degradedAggregateCount(owner) > 0) {
            return true;
        }
        ensureIndexes();
        for (String id : idsByOwner.getOrDefault(owner, Set.of())) {
            DeliveryRecord record = records.get(id);
            if (record != null && record.memoryCount > 0) {
                return true;
            }
        }
        return false;
    }

    /** まだ流れの中に残る個別記憶の個数。custody/closedへ進んだ分は含めない。 */
    public int activeIndividualOriginCount(UUID owner) {
        ensureIndexes();
        long count = 0;
        for (String id : idsByOwner.getOrDefault(owner, Set.of())) {
            DeliveryRecord record = records.get(id);
            if (record != null && isActiveInFlow(record.status)) {
                count += Math.max(0, record.activeMemoryCount);
                if (count >= Integer.MAX_VALUE) {
                    return Integer.MAX_VALUE;
                }
            }
        }
        return (int) count;
    }

    private static String degradedAggregateKey(UUID owner, String itemId) {
        return owner + "|" + itemId;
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

    /** 配置欠損時にactiveな未着弾recordだけを従来fallback目的地へ付け替える。 */
    public void rerouteUndeliveredDestination(String id, String destination) {
        DeliveryRecord record = records.get(id);
        if (record == null || !STATUS_UNDELIVERED.equals(record.status) || destination == null || destination.isEmpty()) {
            return;
        }
        record.destination = destination;
        record.hasPosition = false;
        record.position = 0L;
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
            // itemIdとownerが分かる不正snapshotは物品喪失にせず、個別性だけ失った集約量へ返す。
            if (record.ownerUuid != null && record.itemId != null && !record.itemId.isEmpty()) {
                addDegradedAggregate(record.ownerUuid, record.itemId, record.activeMemoryCount);
            }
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
        degradedAggregateCounts.clear();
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
        String aggregatePrefix = owner + "|";
        boolean removedAggregate = degradedAggregateCounts.keySet().removeIf(key -> key.startsWith(aggregatePrefix));
        if (!keys.isEmpty() || removedAggregate) {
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
