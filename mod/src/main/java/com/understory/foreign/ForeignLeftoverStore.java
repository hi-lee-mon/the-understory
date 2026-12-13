package com.understory.foreign;

import com.understory.attachment.PlayerForeignLeftoversState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.save.SerializedItemStack;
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
        PlayerForeignLeftoversState state = player.getData(UnderstoryAttachments.PLAYER_FOREIGN_LEFTOVERS.get());
        PlayerForeignLeftoversState.SiteRecord site = state.site(siteId);
        Map<Integer, SerializedItemStack> items = new LinkedHashMap<>(site.items());
        int nextSlot = site.nextSlot();
        for (ItemStack source : stacks) {
            ItemStack rest = source.copy();
            // 既存スロットへ併合すると、再発現済み実体の所持数と正本レコードがずれる。
            // 表示実体を後から更新するより、1回の残置を新しい固定スロットへ分ける方が失いにくい。
            while (!rest.isEmpty()) {
                int moved = Math.min(rest.getCount(), rest.getMaxStackSize());
                ItemStack portion = rest.copy();
                portion.setCount(moved);
                items.put(nextSlot, SerializedItemStack.fromStack(portion, nextSlot, registries));
                nextSlot++;
                rest.shrink(moved);
            }
        }
        player.setData(UnderstoryAttachments.PLAYER_FOREIGN_LEFTOVERS.get(),
                state.withSite(siteId, site.withItems(items, nextSlot)));
    }

    static List<Integer> occupiedSlots(ServerPlayer player, String siteId, net.minecraft.core.HolderLookup.Provider registries) {
        List<Integer> slots = new ArrayList<>(readItems(siteRecord(player, siteId), registries).keySet());
        slots.sort(Integer::compareTo);
        return slots;
    }

    static ItemStack stackAt(ServerPlayer player, String siteId, int slot, net.minecraft.core.HolderLookup.Provider registries) {
        return readItems(siteRecord(player, siteId), registries).getOrDefault(slot, ItemStack.EMPTY).copy();
    }

    static void removeStack(ServerPlayer player, String siteId, int slot, net.minecraft.core.HolderLookup.Provider registries) {
        PlayerForeignLeftoversState state = player.getData(UnderstoryAttachments.PLAYER_FOREIGN_LEFTOVERS.get());
        PlayerForeignLeftoversState.SiteRecord site = state.site(siteId);
        if (!site.items().containsKey(slot)) {
            return;
        }
        player.setData(UnderstoryAttachments.PLAYER_FOREIGN_LEFTOVERS.get(),
                state.withSite(siteId, site.withoutSlot(slot)));
    }

    static int countItem(ServerPlayer player, String siteId, Item item, net.minecraft.core.HolderLookup.Provider registries) {
        int count = 0;
        for (ItemStack stack : readItems(siteRecord(player, siteId), registries).values()) {
            if (stack.is(item)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    static boolean isEmpty(ServerPlayer player, String siteId, net.minecraft.core.HolderLookup.Provider registries) {
        return readItems(siteRecord(player, siteId), registries).values().stream().allMatch(ItemStack::isEmpty);
    }

    private static PlayerForeignLeftoversState.SiteRecord siteRecord(ServerPlayer player, String siteId) {
        return player.getData(UnderstoryAttachments.PLAYER_FOREIGN_LEFTOVERS.get()).site(siteId);
    }

    private static Map<Integer, ItemStack> readItems(PlayerForeignLeftoversState.SiteRecord site, net.minecraft.core.HolderLookup.Provider registries) {
        Map<Integer, ItemStack> items = new LinkedHashMap<>();
        for (Map.Entry<Integer, SerializedItemStack> entry : site.items().entrySet()) {
            entry.getValue().parse(registries).ifPresent(stack -> items.put(entry.getKey(), stack));
        }
        return items;
    }
}
