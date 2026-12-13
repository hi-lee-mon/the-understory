package com.understory.village;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** VS-23/S2-02：二度棄て・特大物の座行き記録。座の実体配達はせず、終章の再会へ使う正本を共有層へ残す。 */
public class TwiceDiscardedData extends SavedData {
    public static final int CURRENT_SCHEMA_VERSION = 1;
    private static final int UNVERSIONED_SCHEMA_VERSION = 1;

    public static final String DATA_NAME = "understory_twice_discarded";
    private static final int MAX_TWICE_DISCARDED_RECORDS = 128;
    public static final String KIND_TWICE_DISCARDED = "twice_discarded";
    public static final String KIND_OVERSIZED = "oversized";

    private final List<Record> records = new ArrayList<>();
    private int schemaVersion = CURRENT_SCHEMA_VERSION;

    public record Record(String itemId, UUID playerId, String playerName, String destination, long gameTime,
                         String sourceKind, CompoundTag itemTag) {
        public Optional<ItemStack> itemStack(HolderLookup.Provider registries) {
            return itemTag == null || itemTag.isEmpty() ? Optional.empty() : ItemStack.parse(registries, itemTag.copy());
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
        data.schemaVersion = tag.contains("schema_version") ? tag.getInt("schema_version") : UNVERSIONED_SCHEMA_VERSION;
        ListTag rows = tag.getList("records", Tag.TAG_COMPOUND);
        for (int i = 0; i < rows.size(); i++) {
            CompoundTag row = rows.getCompound(i);
            if (!row.hasUUID("player")) {
                continue;
            }
            data.records.add(new Record(
                    row.getString("item"),
                    row.getUUID("player"),
                    row.getString("player_name"),
                    row.getString("destination"),
                    row.getLong("game_time"),
                    row.getString("source_kind").isEmpty() ? KIND_TWICE_DISCARDED : row.getString("source_kind"),
                    row.getCompound("item_snapshot").copy()));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("schema_version", schemaVersion);
        ListTag rows = new ListTag();
        for (Record record : records) {
            CompoundTag row = new CompoundTag();
            row.putString("item", record.itemId());
            row.putUUID("player", record.playerId());
            row.putString("player_name", record.playerName());
            row.putString("destination", record.destination());
            row.putLong("game_time", record.gameTime());
            row.putString("source_kind", record.sourceKind());
            row.put("item_snapshot", record.itemTag() == null ? new CompoundTag() : record.itemTag().copy());
            rows.add(row);
        }
        tag.put("records", rows);
        return tag;
    }

    public void record(ItemStack stack, ServerPlayer player, long gameTime) {
        record(stack, player, gameTime, KIND_TWICE_DISCARDED);
    }

    public void record(ItemStack stack, ServerPlayer player, long gameTime, String sourceKind) {
        String itemId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        CompoundTag snapshot = new CompoundTag();
        var saved = stack.copy().save(player.serverLevel().registryAccess());
        if (saved instanceof CompoundTag itemTag) {
            snapshot = itemTag;
        }
        records.add(new Record(itemId, player.getUUID(), player.getGameProfile().getName(), "draft_seat", gameTime, sourceKind, snapshot));
        // 特大物は終章の再会正本なので件数整理で落とさない。古い二度棄て記録だけを上限内へ畳む。
        int twiceCount = 0;
        for (Record record : records) {
            if (KIND_TWICE_DISCARDED.equals(record.sourceKind())) {
                twiceCount++;
            }
        }
        while (twiceCount > MAX_TWICE_DISCARDED_RECORDS) {
            int removeIndex = -1;
            for (int i = 0; i < records.size(); i++) {
                if (KIND_TWICE_DISCARDED.equals(records.get(i).sourceKind())) {
                    removeIndex = i;
                    break;
                }
            }
            if (removeIndex < 0) {
                break;
            }
            records.remove(removeIndex);
            twiceCount--;
        }
        setDirty();
    }

    public void restoreFrom(CompoundTag tag, HolderLookup.Provider registries) {
        TwiceDiscardedData snapshot = load(tag, registries);
        schemaVersion = snapshot.schemaVersion;
        records.clear();
        records.addAll(snapshot.records);
        setDirty();
    }

    public List<Record> records() {
        return List.copyOf(records);
    }

    public void clearForVerification() {
        records.clear();
        setDirty();
    }
}
