package com.understory.village;

import com.understory.TheUnderstory;
import com.understory.discard.IndividualMemoryClassifier;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CollectionTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** VS-23/S2-02：二度棄て・特大物の座行き記録。座の実体配達はせず、終章の再会へ使う正本を共有層へ残す。 */
public class TwiceDiscardedData extends SavedData {
    public static final int CURRENT_SCHEMA_VERSION = 2;
    private static final int LEGACY_SCHEMA_VERSION = 1;

    public static final String DATA_NAME = "understory_twice_discarded";
    public static final String KIND_TWICE_DISCARDED = "twice_discarded";
    public static final String KIND_OVERSIZED = "oversized";
    private static final String DESTINATION_DRAFT_SEAT = "draft_seat";
    private static final int DEFAULT_SNAPSHOT_WARNING_BYTES = 64 * 1024;
    private static final int DEFAULT_RECORD_WARNING_COUNT = 512;

    private final List<Record> records = new ArrayList<>();
    private final Map<String, SnapshotEntry> snapshots = new HashMap<>();
    private final Map<String, Integer> aggregateCounts = new HashMap<>();
    private int schemaVersion = CURRENT_SCHEMA_VERSION;
    private int warningEventCount;

    public record Record(String itemId, UUID playerId, String playerName, String destination, long gameTime,
                         String sourceKind, CompoundTag itemTag, String snapshotHash) {
        @Override
        public CompoundTag itemTag() {
            return itemTag == null ? null : itemTag.copy();
        }

        public Optional<ItemStack> itemStack(HolderLookup.Provider registries) {
            if (itemTag == null || itemTag.isEmpty()) {
                return Optional.empty();
            }
            try {
                return ItemStack.parse(registries, itemTag.copy());
            } catch (Exception e) {
                return Optional.empty();
            }
        }
    }

    private static final class SnapshotEntry {
        private final CompoundTag itemTag;
        private int referenceCount;
        private final int serializedBytes;

        private SnapshotEntry(CompoundTag itemTag) {
            this.itemTag = itemTag;
            this.serializedBytes = itemTag.sizeInBytes();
        }
    }

    public static TwiceDiscardedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(factory(), DATA_NAME);
    }

    public static SavedData.Factory<TwiceDiscardedData> factory() {
        return new SavedData.Factory<>(TwiceDiscardedData::new, TwiceDiscardedData::load, null);
    }

    public static TwiceDiscardedData load(CompoundTag tag, HolderLookup.Provider registries) {
        TwiceDiscardedData data = new TwiceDiscardedData();
        int loadedVersion = tag.contains("schema_version") ? tag.getInt("schema_version") : LEGACY_SCHEMA_VERSION;
        data.schemaVersion = Math.max(loadedVersion, CURRENT_SCHEMA_VERSION);
        if (loadedVersion > CURRENT_SCHEMA_VERSION) {
            TheUnderstory.LOGGER.warn("TwiceDiscardedData schema {} is newer than supported {}; readable v2 fields are kept and the future version is preserved",
                    loadedVersion, CURRENT_SCHEMA_VERSION);
        }
        if (loadedVersion < CURRENT_SCHEMA_VERSION) {
            data.loadLegacyRecords(tag.getList("records", Tag.TAG_COMPOUND), registries);
            return data;
        }
        data.loadSnapshots(tag.getList("snapshots", Tag.TAG_COMPOUND));
        data.loadRecords(tag.getList("records", Tag.TAG_COMPOUND));
        data.loadAggregates(tag.getList("aggregate_counts", Tag.TAG_COMPOUND));
        data.rebuildReferenceCounts();
        return data;
    }

    private void loadLegacyRecords(ListTag rows, HolderLookup.Provider registries) {
        for (int i = 0; i < rows.size(); i++) {
            CompoundTag row = rows.getCompound(i);
            if (!row.hasUUID("player")) {
                continue;
            }
            String itemId = row.getString("item");
            UUID player = row.getUUID("player");
            String sourceKind = row.getString("source_kind").isEmpty() ? KIND_TWICE_DISCARDED : row.getString("source_kind");
            CompoundTag itemTag = row.getCompound("item_snapshot").copy();
            Optional<ItemStack> parsed = itemTag.isEmpty() ? fallbackStack(itemId) : parseItemStack(registries, itemTag);
            boolean individual = KIND_OVERSIZED.equals(sourceKind)
                    || parsed.map(IndividualMemoryClassifier::isIndividualMemory).orElse(!itemTag.isEmpty());
            if (!individual) {
                if (parsed.isPresent()) {
                    addAggregateStack(player, itemId, parsed.orElseThrow(), 0, new int[]{IndividualMemoryClassifier.MAX_CONTAINER_SCAN_ITEMS});
                } else {
                    addAggregate(player, itemId, Math.max(1, itemTag.getInt("count")));
                }
                continue;
            }
            CompoundTag canonicalTag = itemTag;
            if (canonicalTag.isEmpty()) {
                if (parsed.isPresent()) {
                    var saved = parsed.orElseThrow().save(registries);
                    if (saved instanceof CompoundTag savedTag) {
                        canonicalTag = savedTag;
                    }
                }
            }
            addIndividual(itemId, player, row.getString("player_name"), row.getString("destination"), row.getLong("game_time"),
                    sourceKind, canonicalTag);
        }
    }

    private static Optional<ItemStack> parseItemStack(HolderLookup.Provider registries, CompoundTag itemTag) {
        try {
            return ItemStack.parse(registries, itemTag.copy());
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    private static Optional<ItemStack> fallbackStack(String itemId) {
        ResourceLocation id = ResourceLocation.tryParse(itemId);
        if (id == null) {
            return Optional.empty();
        }
        Item item = BuiltInRegistries.ITEM.get(id);
        return item == null || item == net.minecraft.world.item.Items.AIR ? Optional.empty() : Optional.of(new ItemStack(item, 1));
    }

    private void loadSnapshots(ListTag rows) {
        for (int i = 0; i < rows.size(); i++) {
            CompoundTag row = rows.getCompound(i);
            String hash = row.getString("hash");
            if (hash.isEmpty()) {
                continue;
            }
            snapshots.put(hash, new SnapshotEntry(row.getCompound("item_snapshot").copy()));
        }
    }

    private void loadRecords(ListTag rows) {
        for (int i = 0; i < rows.size(); i++) {
            CompoundTag row = rows.getCompound(i);
            if (!row.hasUUID("player")) {
                continue;
            }
            String hash = row.getString("snapshot_hash");
            SnapshotEntry snapshot = snapshots.get(hash);
            CompoundTag itemTag = snapshot == null ? row.getCompound("item_snapshot").copy() : snapshot.itemTag;
            if (snapshot == null && !itemTag.isEmpty()) {
                hash = canonicalHash(itemTag);
                snapshot = new SnapshotEntry(itemTag);
                snapshots.put(hash, snapshot);
            }
            records.add(new Record(
                    row.getString("item"),
                    row.getUUID("player"),
                    row.getString("player_name"),
                    row.getString("destination"),
                    row.getLong("game_time"),
                    row.getString("source_kind").isEmpty() ? KIND_TWICE_DISCARDED : row.getString("source_kind"),
                    itemTag,
                    hash));
        }
    }

    private void loadAggregates(ListTag rows) {
        for (int i = 0; i < rows.size(); i++) {
            CompoundTag row = rows.getCompound(i);
            if (!row.hasUUID("owner")) {
                continue;
            }
            addAggregate(row.getUUID("owner"), row.getString("item"), row.getInt("count"));
        }
    }

    private void rebuildReferenceCounts() {
        for (SnapshotEntry entry : snapshots.values()) {
            entry.referenceCount = 0;
        }
        for (Record record : records) {
            SnapshotEntry entry = snapshots.get(record.snapshotHash());
            if (entry != null) {
                entry.referenceCount++;
            }
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("schema_version", schemaVersion);
        ListTag snapshotRows = new ListTag();
        for (Map.Entry<String, SnapshotEntry> entry : snapshots.entrySet()) {
            if (entry.getValue().referenceCount <= 0) {
                continue;
            }
            CompoundTag row = new CompoundTag();
            row.putString("hash", entry.getKey());
            row.putInt("reference_count", entry.getValue().referenceCount);
            row.putInt("serialized_bytes", entry.getValue().serializedBytes);
            row.put("item_snapshot", entry.getValue().itemTag.copy());
            snapshotRows.add(row);
        }
        tag.put("snapshots", snapshotRows);

        ListTag rows = new ListTag();
        for (Record record : records) {
            CompoundTag row = new CompoundTag();
            row.putString("item", record.itemId());
            row.putUUID("player", record.playerId());
            row.putString("player_name", record.playerName());
            row.putString("destination", record.destination());
            row.putLong("game_time", record.gameTime());
            row.putString("source_kind", record.sourceKind());
            row.putString("snapshot_hash", record.snapshotHash());
            rows.add(row);
        }
        tag.put("records", rows);

        ListTag aggregateRows = new ListTag();
        for (Map.Entry<String, Integer> entry : aggregateCounts.entrySet()) {
            String[] parts = entry.getKey().split("\\|", 2);
            if (parts.length != 2) {
                continue;
            }
            CompoundTag row = new CompoundTag();
            row.putUUID("owner", UUID.fromString(parts[0]));
            row.putString("item", parts[1]);
            row.putInt("count", entry.getValue());
            aggregateRows.add(row);
        }
        tag.put("aggregate_counts", aggregateRows);
        return tag;
    }

    public void record(ItemStack stack, ServerPlayer player, long gameTime) {
        record(stack, player, gameTime, KIND_TWICE_DISCARDED);
    }

    public void record(ItemStack stack, ServerPlayer player, long gameTime, String sourceKind) {
        String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        boolean individual = KIND_OVERSIZED.equals(sourceKind) || IndividualMemoryClassifier.isIndividualMemory(stack);
        if (!individual) {
            addAggregateStack(player.getUUID(), itemId, stack, 0, new int[]{IndividualMemoryClassifier.MAX_CONTAINER_SCAN_ITEMS});
            setDirty();
            return;
        }
        CompoundTag snapshot = serializeStack(player, stack);
        int recordsBefore = records.size();
        addIndividual(itemId, player.getUUID(), player.getGameProfile().getName(), DESTINATION_DRAFT_SEAT, gameTime, sourceKind, snapshot);
        int threshold = recordWarningThreshold();
        if (records.size() >= threshold && recordsBefore / threshold != records.size() / threshold) {
            warningEventCount++;
            TheUnderstory.LOGGER.warn("Twice-discarded individual memory count reached {} (threshold={}); data is kept without truncation",
                    records.size(), threshold);
        }
        setDirty();
    }

    private CompoundTag serializeStack(ServerPlayer player, ItemStack stack) {
        try {
            var saved = stack.copy().save(player.serverLevel().registryAccess());
            if (saved instanceof CompoundTag itemTag) {
                int bytes = itemTag.sizeInBytes();
                int threshold = snapshotWarningThresholdBytes();
                if (bytes > threshold) {
                    warningEventCount++;
                    TheUnderstory.LOGGER.warn("Oversized twice-discarded snapshot kept without truncation: owner={} item={} bytes={} threshold={}",
                            player.getGameProfile().getName(), BuiltInRegistries.ITEM.getKey(stack.getItem()), bytes, threshold);
                }
                return itemTag;
            }
        } catch (Exception e) {
            TheUnderstory.LOGGER.warn("Failed to serialize twice-discarded item for {}", player.getGameProfile().getName(), e);
        }
        return new CompoundTag();
    }

    private void addIndividual(String itemId, UUID playerId, String playerName, String destination, long gameTime,
                               String sourceKind, CompoundTag itemTag) {
        CompoundTag canonicalTag = itemTag == null ? new CompoundTag() : itemTag.copy();
        String hash = canonicalHash(canonicalTag);
        SnapshotEntry entry = snapshots.get(hash);
        if (entry == null) {
            entry = new SnapshotEntry(canonicalTag);
            snapshots.put(hash, entry);
        }
        entry.referenceCount++;
        records.add(new Record(itemId, playerId, playerName,
                destination == null || destination.isEmpty() ? DESTINATION_DRAFT_SEAT : destination,
                gameTime, sourceKind, entry.itemTag, hash));
    }

    private void addAggregateStack(UUID owner, String itemId, ItemStack stack, int depth, int[] scanBudget) {
        addAggregateStack(owner, itemId, stack, 1, depth, scanBudget);
    }

    private void addAggregateStack(UUID owner, String itemId, ItemStack stack, int multiplier, int depth, int[] scanBudget) {
        addAggregate(owner, itemId, saturatedMultiply(stack.getCount(), multiplier));
        if (depth >= IndividualMemoryClassifier.MAX_CONTAINER_DEPTH || scanBudget[0] <= 0) {
            return;
        }
        var container = stack.get(net.minecraft.core.component.DataComponents.CONTAINER);
        if (container == null) {
            return;
        }
        int contentMultiplier = saturatedMultiply(multiplier, stack.getCount());
        for (ItemStack content : container.nonEmptyItems()) {
            scanBudget[0]--;
            if (scanBudget[0] < 0) {
                return;
            }
            String contentId = BuiltInRegistries.ITEM.getKey(content.getItem()).toString();
            addAggregateStack(owner, contentId, content, contentMultiplier, depth + 1, scanBudget);
        }
    }

    private static int saturatedMultiply(int left, int right) {
        return (int) Math.min(Integer.MAX_VALUE, (long) left * right);
    }

    private void addAggregate(UUID owner, String itemId, int count) {
        if (owner == null || itemId == null || itemId.isEmpty() || count <= 0) {
            return;
        }
        String key = aggregateKey(owner, itemId);
        int current = aggregateCounts.getOrDefault(key, 0);
        aggregateCounts.put(key, (int) Math.min(Integer.MAX_VALUE, (long) current + count));
    }

    private static String aggregateKey(UUID owner, String itemId) {
        return owner + "|" + itemId;
    }

    private static String canonicalHash(CompoundTag tag) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            hashTag(tag, digest);
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void hashTag(Tag tag, MessageDigest digest) {
        digest.update((byte) tag.getId());
        if (tag instanceof CompoundTag compound) {
            List<String> keys = new ArrayList<>(compound.getAllKeys());
            keys.sort(String::compareTo);
            hashInt(digest, keys.size());
            for (String key : keys) {
                byte[] keyBytes = key.getBytes(StandardCharsets.UTF_8);
                hashInt(digest, keyBytes.length);
                digest.update(keyBytes, 0, keyBytes.length);
                hashTag(compound.get(key), digest);
            }
            return;
        }
        if (tag instanceof CollectionTag<?> collection) {
            hashInt(digest, collection.size());
            for (int i = 0; i < collection.size(); i++) {
                hashTag(collection.get(i), digest);
            }
            return;
        }
        byte[] value = tag.getAsString().getBytes(StandardCharsets.UTF_8);
        hashInt(digest, value.length);
        digest.update(value, 0, value.length);
    }

    private static void hashInt(MessageDigest digest, int value) {
        digest.update((byte) (value >>> 24));
        digest.update((byte) (value >>> 16));
        digest.update((byte) (value >>> 8));
        digest.update((byte) value);
    }

    private static int snapshotWarningThresholdBytes() {
        return positiveIntProperty("understory.twiceDiscardedSnapshotWarnBytes", DEFAULT_SNAPSHOT_WARNING_BYTES);
    }

    private static int recordWarningThreshold() {
        return positiveIntProperty("understory.twiceDiscardedRecordWarnCount", DEFAULT_RECORD_WARNING_COUNT);
    }

    private static int positiveIntProperty(String key, int fallback) {
        try {
            return Math.max(1, Integer.parseInt(System.getProperty(key, String.valueOf(fallback))));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public void restoreFrom(CompoundTag tag, HolderLookup.Provider registries) {
        TwiceDiscardedData snapshot = load(tag, registries);
        schemaVersion = snapshot.schemaVersion;
        records.clear();
        records.addAll(snapshot.records);
        snapshots.clear();
        snapshots.putAll(snapshot.snapshots);
        aggregateCounts.clear();
        aggregateCounts.putAll(snapshot.aggregateCounts);
        setDirty();
    }

    public List<Record> records() {
        return List.copyOf(records);
    }

    public int aggregateCount(UUID owner, String itemId) {
        return aggregateCounts.getOrDefault(aggregateKey(owner, itemId), 0);
    }

    public Map<String, Integer> aggregateCounts() {
        return Map.copyOf(aggregateCounts);
    }

    public Map<UUID, Map<String, Integer>> aggregateCountsByOwner() {
        Map<UUID, Map<String, Integer>> mutable = new HashMap<>();
        for (Map.Entry<String, Integer> entry : aggregateCounts.entrySet()) {
            String[] parts = entry.getKey().split("\\|", 2);
            if (parts.length != 2) {
                continue;
            }
            try {
                UUID owner = UUID.fromString(parts[0]);
                mutable.computeIfAbsent(owner, key -> new HashMap<>()).put(parts[1], entry.getValue());
            } catch (IllegalArgumentException e) {
                // 内部keyは常にUUID由来。壊れたkeyはprojectionからだけ外す。
            }
        }
        Map<UUID, Map<String, Integer>> result = new HashMap<>();
        for (Map.Entry<UUID, Map<String, Integer>> entry : mutable.entrySet()) {
            result.put(entry.getKey(), Map.copyOf(entry.getValue()));
        }
        return Map.copyOf(result);
    }

    public int individualRecordCount() {
        return records.size();
    }

    public int deduplicatedSnapshotCount() {
        return snapshots.size();
    }

    public int aggregateEntryCount() {
        return aggregateCounts.size();
    }

    public int snapshotStorageBytes() {
        int total = 0;
        for (SnapshotEntry entry : snapshots.values()) {
            total = (int) Math.min(Integer.MAX_VALUE, (long) total + entry.serializedBytes);
        }
        return total;
    }

    public int warningEventCount() {
        return warningEventCount;
    }

    public int schemaVersion() {
        return schemaVersion;
    }

    public void clearForVerification() {
        records.clear();
        snapshots.clear();
        aggregateCounts.clear();
        setDirty();
    }
}
