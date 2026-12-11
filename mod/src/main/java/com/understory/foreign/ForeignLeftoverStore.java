package com.understory.foreign;

import com.understory.attachment.UnderstoryAttachments;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * S2-01：異物片道で届かなかった品の個別層レコード。
 * 正典どおりワールド共有データではなくプレイヤーデータ側へ置き、再発現実体だけを異物の個別層へ出す。
 * スロット番号は拾得後も他の品へずれないよう、詰め直さない固定キーとして扱う。
 */
final class ForeignLeftoverStore {
    private ForeignLeftoverStore() {
    }

    static void addStacks(ServerPlayer player, String siteId, List<ItemStack> stacks, net.minecraft.core.HolderLookup.Provider registries) {
        if (stacks.isEmpty()) {
            return;
        }
        CompoundTag siteTag = siteTag(player, siteId, true);
        Map<Integer, ItemStack> items = readItems(siteTag, registries);
        int nextSlot = siteTag.getInt("next_slot");
        for (ItemStack source : stacks) {
            ItemStack rest = source.copy();
            // 既存スロットへ併合すると、再発現済み実体の所持数と正本レコードがずれる。
            // 表示実体を後から更新するより、1回の残置を新しい固定スロットへ分ける方が失いにくい。
            while (!rest.isEmpty()) {
                int moved = Math.min(rest.getCount(), rest.getMaxStackSize());
                ItemStack portion = rest.copy();
                portion.setCount(moved);
                items.put(nextSlot++, portion);
                rest.shrink(moved);
            }
        }
        writeItems(siteTag, items, nextSlot, registries);
    }

    static List<Integer> occupiedSlots(ServerPlayer player, String siteId, net.minecraft.core.HolderLookup.Provider registries) {
        List<Integer> slots = new ArrayList<>(readItems(siteTag(player, siteId, false), registries).keySet());
        slots.sort(Integer::compareTo);
        return slots;
    }

    static ItemStack stackAt(ServerPlayer player, String siteId, int slot, net.minecraft.core.HolderLookup.Provider registries) {
        return readItems(siteTag(player, siteId, false), registries).getOrDefault(slot, ItemStack.EMPTY).copy();
    }

    static void removeStack(ServerPlayer player, String siteId, int slot, net.minecraft.core.HolderLookup.Provider registries) {
        CompoundTag siteTag = siteTag(player, siteId, false);
        if (siteTag.isEmpty()) {
            return;
        }
        Map<Integer, ItemStack> items = readItems(siteTag, registries);
        int nextSlot = siteTag.getInt("next_slot");
        items.remove(slot);
        writeItems(siteTag, items, nextSlot, registries);
    }

    static int countItem(ServerPlayer player, String siteId, Item item, net.minecraft.core.HolderLookup.Provider registries) {
        int count = 0;
        for (ItemStack stack : readItems(siteTag(player, siteId, false), registries).values()) {
            if (stack.is(item)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    static boolean isEmpty(ServerPlayer player, String siteId, net.minecraft.core.HolderLookup.Provider registries) {
        return readItems(siteTag(player, siteId, false), registries).values().stream().allMatch(ItemStack::isEmpty);
    }

    private static CompoundTag siteTag(ServerPlayer player, String siteId, boolean create) {
        CompoundTag root = player.getData(UnderstoryAttachments.PLAYER_FOREIGN_LEFTOVERS.get());
        if (!root.contains("schema_version")) {
            root.putInt("schema_version", 1);
        }
        CompoundTag sites = root.getCompound("sites");
        if (!root.contains("sites")) {
            root.put("sites", sites);
        }
        CompoundTag siteTag = sites.getCompound(siteId);
        if (create && !sites.contains(siteId)) {
            sites.put(siteId, siteTag);
        }
        return siteTag;
    }

    private static Map<Integer, ItemStack> readItems(CompoundTag siteTag, net.minecraft.core.HolderLookup.Provider registries) {
        Map<Integer, ItemStack> items = new LinkedHashMap<>();
        ListTag list = siteTag.getList("item_slots", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag itemTag = list.getCompound(i);
            int slot = itemTag.getInt("slot");
            ItemStack.parse(registries, itemTag).ifPresent(stack -> items.put(slot, stack));
        }
        return items;
    }

    private static void writeItems(CompoundTag siteTag, Map<Integer, ItemStack> items, int nextSlot, net.minecraft.core.HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Map.Entry<Integer, ItemStack> entry : items.entrySet()) {
            if (entry.getValue().isEmpty()) {
                continue;
            }
            CompoundTag itemTag = new CompoundTag();
            itemTag.putInt("slot", entry.getKey());
            list.add(entry.getValue().save(registries, itemTag));
        }
        siteTag.put("item_slots", list);
        siteTag.putInt("next_slot", Math.max(nextSlot, items.keySet().stream().mapToInt(Integer::intValue).max().orElse(-1) + 1));
    }
}
