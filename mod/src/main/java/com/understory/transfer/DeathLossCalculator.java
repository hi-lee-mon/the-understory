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
import java.util.function.Predicate;

/** VS-04：国での死亡時に失う品と、死亡横断で保持する品を計算する。 */
public final class DeathLossCalculator {
    public static final int PLAYER_INVENTORY_SLOTS = 41;
    private static final int MAIN_INVENTORY_END = 36;
    private static final int ARMOR_END_EXCLUSIVE = 40;

    public record Result(NonNullList<ItemStack> retainedSlots, List<ItemStack> lostItems, int unregisteredCount, int lossCount,
            List<ItemStack> retainedTransientSlots) {
    }

    private DeathLossCalculator() {
    }

    /** 装備中の防具・オフハンドを除き、未登録拾得物の25%（切捨・最大8個）と携行品の中身を喪失対象にする。 */
    public static Result compute(Inventory inventory) {
        return compute(inventory, stack -> false);
    }

    /** 死亡者本人の拾得図鑑を使う喪失計算。 */
    public static Result compute(Inventory inventory, Predicate<ItemStack> registered) {
        return compute(inventory, registered, List.of());
    }

    /** カーソルや2x2クラフト入力のような一時所持品も、同じ1回の死亡喪失へ載せる。 */
    public static Result compute(Inventory inventory, Predicate<ItemStack> registered, List<ItemStack> transientSlots) {
        NonNullList<ItemStack> retained = copySlots(inventory);
        List<ItemStack> retainedTransient = new ArrayList<>();
        for (ItemStack stack : transientSlots) {
            if (!stack.isEmpty()) {
                retainedTransient.add(stack.copy());
            }
        }
        List<ItemStack> lost = new ArrayList<>();
        int unregisteredCount = 0;
        for (int slot = 0; slot < retained.size(); slot++) {
            ItemStack stack = retained.get(slot);
            if (!isProtectedEquipment(slot, stack) && isUnregisteredSalvage(stack, registered)) {
                unregisteredCount += stack.getCount();
            }
        }
        for (ItemStack stack : retainedTransient) {
            if (isUnregisteredSalvage(stack, registered)) {
                unregisteredCount += stack.getCount();
            }
        }

        int lossCount = Math.min(8, unregisteredCount / 4);
        int remainingLoss = lossCount;
        for (int slot = 0; slot < retained.size() && remainingLoss > 0; slot++) {
            ItemStack stack = retained.get(slot);
            if (isProtectedEquipment(slot, stack) || !isUnregisteredSalvage(stack, registered)) {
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
        for (int index = 0; index < retainedTransient.size() && remainingLoss > 0; index++) {
            ItemStack stack = retainedTransient.get(index);
            if (!isUnregisteredSalvage(stack, registered)) {
                continue;
            }
            int taken = Math.min(stack.getCount(), remainingLoss);
            ItemStack lostStack = stack.copy();
            lostStack.setCount(taken);
            lost.add(lostStack);
            stack.shrink(taken);
            if (stack.isEmpty()) {
                retainedTransient.set(index, ItemStack.EMPTY);
            }
            remainingLoss -= taken;
        }

        for (int slot = 0; slot < retained.size(); slot++) {
            ItemStack container = retained.get(slot);
            if (container.isEmpty() || !CarrySchema.isPortableContainer(container)) {
                continue;
            }
            stripContents(container, registered, lost);
        }
        for (ItemStack container : retainedTransient) {
            if (!container.isEmpty() && CarrySchema.isPortableContainer(container)) {
                stripContents(container, registered, lost);
            }
        }
        List<ItemStack> compactTransient = new ArrayList<>();
        for (ItemStack stack : retainedTransient) {
            if (!stack.isEmpty()) {
                compactTransient.add(stack);
            }
        }
        return new Result(retained, List.copyOf(lost), unregisteredCount, lossCount, List.copyOf(compactTransient));
    }

    /** 返却された一時所持品を通常インベントリへ vanilla の返却順に近い形で畳み込み、入らない分を返す。 */
    public static List<ItemStack> mergeTransientSlots(NonNullList<ItemStack> retainedSlots, List<ItemStack> transientSlots, int selected) {
        List<ItemStack> overflow = new ArrayList<>();
        for (ItemStack transientStack : transientSlots) {
            ItemStack remaining = transientStack.copy();
            while (!remaining.isEmpty()) {
                int slot = findPartialMergeSlot(retainedSlots, remaining, selected);
                if (slot < 0) {
                    slot = firstEmptyMainSlot(retainedSlots);
                }
                if (slot < 0) {
                    overflow.add(remaining.copyAndClear());
                    break;
                }
                ItemStack target = retainedSlots.get(slot);
                if (target.isEmpty()) {
                    retainedSlots.set(slot, remaining.copyAndClear());
                    continue;
                }
                int moved = Math.min(remaining.getCount(), target.getMaxStackSize() - target.getCount());
                if (moved <= 0) {
                    overflow.add(remaining.copyAndClear());
                    break;
                }
                target.grow(moved);
                remaining.shrink(moved);
            }
        }
        return List.copyOf(overflow);
    }

    public static NonNullList<ItemStack> copySlots(Inventory inventory) {
        NonNullList<ItemStack> slots = NonNullList.withSize(PLAYER_INVENTORY_SLOTS, ItemStack.EMPTY);
        int limit = Math.min(inventory.getContainerSize(), PLAYER_INVENTORY_SLOTS);
        for (int slot = 0; slot < limit; slot++) {
            slots.set(slot, inventory.getItem(slot).copy());
        }
        return slots;
    }

    private static int findPartialMergeSlot(NonNullList<ItemStack> slots, ItemStack moving, int selected) {
        if (selected >= 0 && selected < MAIN_INVENTORY_END && canMergeInto(slots.get(selected), moving)) {
            return selected;
        }
        if (canMergeInto(slots.get(40), moving)) {
            return 40;
        }
        for (int slot = 0; slot < MAIN_INVENTORY_END; slot++) {
            if (canMergeInto(slots.get(slot), moving)) {
                return slot;
            }
        }
        return -1;
    }

    private static boolean canMergeInto(ItemStack target, ItemStack moving) {
        return !target.isEmpty()
                && target.getCount() < target.getMaxStackSize()
                && ItemStack.isSameItemSameComponents(target, moving);
    }

    private static int firstEmptyMainSlot(NonNullList<ItemStack> slots) {
        for (int slot = 0; slot < MAIN_INVENTORY_END; slot++) {
            if (slots.get(slot).isEmpty()) {
                return slot;
            }
        }
        return -1;
    }

    public static boolean isUnregisteredSalvage(ItemStack stack) {
        return isUnregisteredSalvage(stack, item -> false);
    }

    public static boolean isUnregisteredSalvage(ItemStack stack, Predicate<ItemStack> registered) {
        return !stack.isEmpty()
                && !stack.has(com.understory.item.UnderstoryDataComponents.JOURNAL_COPY.get())
                && CarrySchema.classify(stack) == CarryFilter.CarryClass.SALVAGE
                && !registered.test(stack);
    }

    /** 防具欄は装備として守る。オフハンドは盾・装備可能物だけを装備扱いし、任意アイテムの回避抜け道にしない。 */
    private static boolean isProtectedEquipment(int slot, ItemStack stack) {
        if (slot >= MAIN_INVENTORY_END && slot < ARMOR_END_EXCLUSIVE) {
            return true;
        }
        return slot == 40 && !stack.isEmpty()
                && (stack.getItem() instanceof ShieldItem || Equipable.get(stack) != null);
    }

    private static void stripContents(ItemStack container, Predicate<ItemStack> registered, List<ItemStack> lost) {
        // 器の中で失うのは未登録・未加工の拾得物だけ。登録済み品と通常品は死亡喪失へ混ぜない。
        ItemContainerContents itemContainer = container.get(DataComponents.CONTAINER);
        if (itemContainer != null) {
            List<ItemStack> retainedSlots = new ArrayList<>();
            itemContainer.stream().forEach(stack -> {
                ItemStack processed = processContentItem(stack.copy(), registered, lost);
                retainedSlots.add(processed);
            });
            container.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(retainedSlots));
        }

        BundleContents bundle = container.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) {
            List<ItemStack> retained = new ArrayList<>();
            for (ItemStack inner : bundle.items()) {
                ItemStack processed = processContentItem(inner.copy(), registered, lost);
                if (!processed.isEmpty()) {
                    retained.add(processed);
                }
            }
            container.set(DataComponents.BUNDLE_CONTENTS,
                    retained.isEmpty() ? BundleContents.EMPTY : new BundleContents(retained));
        }
    }

    private static ItemStack processContentItem(ItemStack copy, Predicate<ItemStack> registered, List<ItemStack> lost) {
        if (copy.isEmpty()) {
            return copy;
        }
        if (CarrySchema.isPortableContainer(copy)) {
            stripContents(copy, registered, lost);
            return copy;
        }
        if (CarrySchema.isUnregisteredUnprocessedSalvage(copy, registered)
                && !copy.has(com.understory.item.UnderstoryDataComponents.JOURNAL_COPY.get())) {
            lost.add(copy);
            return ItemStack.EMPTY;
        }
        return copy;
    }
}
