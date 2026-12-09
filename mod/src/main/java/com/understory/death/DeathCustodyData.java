package com.understory.death;

import com.understory.transfer.DeathLossCalculator;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** VS-04：死亡からリスポーンまで一時預かりする保持品。サーバー再起動をまたいでも喪失/重複しないように永続化する。 */
public class DeathCustodyData extends SavedData {
    public static final String DATA_NAME = "understory_death_custody";
    public static final int CURRENT_SCHEMA_VERSION = 1;

    private int schemaVersion = CURRENT_SCHEMA_VERSION;

    public record Entry(NonNullList<ItemStack> slots, int selected) {
        public Entry copy() {
            NonNullList<ItemStack> copied = NonNullList.withSize(slots.size(), ItemStack.EMPTY);
            for (int i = 0; i < slots.size(); i++) {
                copied.set(i, slots.get(i).copy());
            }
            return new Entry(copied, selected);
        }
    }

    private final Map<UUID, Entry> entries = new HashMap<>();

    public static DeathCustodyData create() {
        return new DeathCustodyData();
    }

    public static DeathCustodyData load(CompoundTag tag, HolderLookup.Provider registries) {
        DeathCustodyData data = new DeathCustodyData();
        data.schemaVersion = tag.contains("schema_version") ? tag.getInt("schema_version") : CURRENT_SCHEMA_VERSION;
        ListTag players = tag.getList("players", Tag.TAG_COMPOUND);
        for (int i = 0; i < players.size(); i++) {
            CompoundTag row = players.getCompound(i);
            try {
                UUID uuid = UUID.fromString(row.getString("uuid"));
                NonNullList<ItemStack> slots = NonNullList.withSize(DeathLossCalculator.PLAYER_INVENTORY_SLOTS, ItemStack.EMPTY);
                ContainerHelper.loadAllItems(row.getCompound("inventory"), slots, registries);
                data.entries.put(uuid, new Entry(slots, row.getInt("selected")));
            } catch (IllegalArgumentException ignored) {
                // 壊れた1人分で全体を落とさない。
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag players = new ListTag();
        for (Map.Entry<UUID, Entry> row : entries.entrySet()) {
            CompoundTag entryTag = new CompoundTag();
            entryTag.putString("uuid", row.getKey().toString());
            entryTag.putInt("selected", row.getValue().selected());
            CompoundTag inventory = new CompoundTag();
            ContainerHelper.saveAllItems(inventory, row.getValue().slots(), registries);
            entryTag.put("inventory", inventory);
            players.add(entryTag);
        }
        tag.putInt("schema_version", schemaVersion);
        tag.put("players", players);
        return tag;
    }

    public void put(UUID uuid, NonNullList<ItemStack> slots, int selected) {
        entries.put(uuid, new Entry(copy(slots), selected));
        setDirty();
    }

    public boolean contains(UUID uuid) {
        return entries.containsKey(uuid);
    }

    public Entry take(UUID uuid) {
        Entry removed = entries.remove(uuid);
        if (removed != null) {
            setDirty();
            return removed.copy();
        }
        return null;
    }

    public int size() {
        return entries.size();
    }

    private static NonNullList<ItemStack> copy(NonNullList<ItemStack> slots) {
        NonNullList<ItemStack> copied = NonNullList.withSize(slots.size(), ItemStack.EMPTY);
        for (int i = 0; i < slots.size(); i++) {
            copied.set(i, slots.get(i).copy());
        }
        return copied;
    }

    public static Factory<DeathCustodyData> factory() {
        return new Factory<>(DeathCustodyData::create, DeathCustodyData::load);
    }
}
