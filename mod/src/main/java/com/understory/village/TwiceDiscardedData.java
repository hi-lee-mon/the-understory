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
import java.util.UUID;

/** VS-23：二度棄ての物置で受理した品の座行き記録。VS-23では着点へ実体配達しない。 */
public class TwiceDiscardedData extends SavedData {
    public static final String DATA_NAME = "understory_twice_discarded";
    private static final int MAX_RECORDS = 128;

    private final List<Record> records = new ArrayList<>();

    public record Record(String itemId, UUID playerId, String playerName, String destination, long gameTime) {
    }

    public static TwiceDiscardedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(factory(), DATA_NAME);
    }

    public static SavedData.Factory<TwiceDiscardedData> factory() {
        return new SavedData.Factory<>(TwiceDiscardedData::new, TwiceDiscardedData::load, null);
    }

    public static TwiceDiscardedData load(CompoundTag tag, HolderLookup.Provider registries) {
        TwiceDiscardedData data = new TwiceDiscardedData();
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
                    row.getLong("game_time")));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag rows = new ListTag();
        for (Record record : records) {
            CompoundTag row = new CompoundTag();
            row.putString("item", record.itemId());
            row.putUUID("player", record.playerId());
            row.putString("player_name", record.playerName());
            row.putString("destination", record.destination());
            row.putLong("game_time", record.gameTime());
            rows.add(row);
        }
        tag.put("records", rows);
        return tag;
    }

    public void record(ItemStack stack, ServerPlayer player, long gameTime) {
        String itemId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        records.add(new Record(itemId, player.getUUID(), player.getGameProfile().getName(), "draft_seat", gameTime));
        while (records.size() > MAX_RECORDS) {
            records.removeFirst();
        }
        setDirty();
    }


    public void restoreFrom(CompoundTag tag, HolderLookup.Provider registries) {
        TwiceDiscardedData snapshot = load(tag, registries);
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
