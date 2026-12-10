package com.understory.transfer;

import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Equipable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.ArrayList;
import java.util.List;

/** VS-04：国での死亡時に失う品と、死亡横断で保持する品を計算する。 */
public final class DeathLossCalculator {
    public static final int PLAYER_INVENTORY_SLOTS = 41;
    private static final int MAIN_INVENTORY_END = 36;
    private static final int ARMOR_END_EXCLUSIVE = 40;

    public record Result(NonNullList<ItemStack> retainedSlots, List<ItemStack> lostItems, int unregisteredCount, int lossCount) {
    }

    private DeathLossCalculator() {
    }

    /** 装備中の防具・オフハンドを除き、未登録拾得物の25%（切捨・最大8個）と携行品の中身を喪失対象にする。 */
    public static Result compute(Inventory inventory) {
        NonNullList<ItemStack> retained = copySlots(inventory);
        List<ItemStack> lost = new ArrayList<>();
        int unregisteredCount = 0;
        for (int slot = 0; slot < retained.size(); slot++) {
            ItemStack stack = retained.get(slot);
            if (!isProtectedEquipment(slot, stack) && isUnregisteredSalvage(stack)) {
                unregisteredCount += stack.getCount();
            }
        }

        int lossCount = Math.min(8, unregisteredCount / 4);
        int remainingLoss = lossCount;
        for (int slot = 0; slot < retained.size() && remainingLoss > 0; slot++) {
            ItemStack stack = retained.get(slot);
            if (isProtectedEquipment(slot, stack) || !isUnregisteredSalvage(stack)) {
                continue;
            }
            int taken = Math.min(stack.getCount(), remainingLoss);
            ItemStack lostStack = stack.copy();
            lostStack.setCount(taken);
            lost.add(lostStack);
            stack.shrink(taken);
            if (stack.isEmpty()) {
                retained.set(slot, ItemStack.EMPTY);
            }
            remainingLoss -= taken;
        }

        for (int slot = 0; slot < retained.size(); slot++) {
            ItemStack container = retained.get(slot);
            if (container.isEmpty() || !CarrySchema.isPortableContainer(container)) {
                continue;
            }
            for (ItemStack inner : CarrySchema.containedItems(container)) {
                lost.add(inner.copy());
            }
            stripContents(container);
        }
        return new Result(retained, List.copyOf(lost), unregisteredCount, lossCount);
    }

    public static NonNullList<ItemStack> copySlots(Inventory inventory) {
        NonNullList<ItemStack> slots = NonNullList.withSize(PLAYER_INVENTORY_SLOTS, ItemStack.EMPTY);
        int limit = Math.min(inventory.getContainerSize(), PLAYER_INVENTORY_SLOTS);
        for (int slot = 0; slot < limit; slot++) {
            slots.set(slot, inventory.getItem(slot).copy());
        }
        return slots;
    }

    public static boolean isUnregisteredSalvage(ItemStack stack) {
        return !stack.isEmpty()
                && CarrySchema.classify(stack) == CarryFilter.CarryClass.SALVAGE
                && !CarrySchema.isRegisteredSalvage(stack);
    }

    /** 防具欄は装備として守る。オフハンドは盾・装備可能物だけを装備扱いし、任意アイテムの回避抜け道にしない。 */
    private static boolean isProtectedEquipment(int slot, ItemStack stack) {
        if (slot >= MAIN_INVENTORY_END && slot < ARMOR_END_EXCLUSIVE) {
            return true;
        }
        return slot == 40 && !stack.isEmpty()
                && (stack.getItem() instanceof ShieldItem || Equipable.get(stack) != null);
    }

    private static void stripContents(ItemStack container) {
        // 「◯◯の手記の写し」だけは思い出の記録なので、器の中へ入っていても死亡で失わせない。
        List<ItemStack> retained = CarrySchema.containedItems(container).stream()
                .filter(stack -> stack.has(com.understory.item.UnderstoryDataComponents.JOURNAL_COPY.get()))
                .map(ItemStack::copy)
                .toList();
        if (container.has(DataComponents.CONTAINER)) {
            container.set(DataComponents.CONTAINER,
                    retained.isEmpty() ? ItemContainerContents.EMPTY : ItemContainerContents.fromItems(retained));
        }
        if (container.has(DataComponents.BUNDLE_CONTENTS)) {
            container.set(DataComponents.BUNDLE_CONTENTS,
                    retained.isEmpty() ? BundleContents.EMPTY : new BundleContents(retained));
        }
    }
}
