package com.understory.transfer;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * H-05/VS-05：転移持ち込み可否——インベントリ走査と持ち帰り分類フィルタ。
 *
 * 往路はフィルタなし。復路は docs/32 §1.2 の分類で仕分けし、不可品を国側へ残す。
 * 器ごと拒否せず、器の中身を品目単位で仕分ける。未登録・未加工の収め物は携行品の容量内だけ通し、
 * 容量超過分と器の外にある分は残置する。不可区分は器へ入れ直しても不可のままとする。
 */
public final class CarryFilter {

    /** 持ち帰り分類（docs/32 §1.2 の区分） */
    public enum CarryClass {
        SALVAGE,
        PORTABLE_CONTAINER,
        ORDINARY,
        BUILDING_BULK,
        CREATURE,
        MOLD_CONTAMINATED
    }

    /** インベントリ内の1アイテムの判定結果——位置と分類 */
    public record ScannedItem(int slot, ItemStack stack, CarryClass carryClass) {
    }

    /** スパイク互換の仕分け結果。VS-05 の実転移では ReturnFilterResult を使う。 */
    public record FilterResult(List<ScannedItem> passed, List<ScannedItem> rejected) {
    }

    /** 復路フィルタ適用結果——国側へ残す品。スタックは由来コンポーネントを保つ。 */
    public record ReturnFilterResult(List<ItemStack> leftovers) {
        public boolean hasLeftovers() {
            return !leftovers.isEmpty();
        }
    }

    private CarryFilter() {
    }

    /** 単一アイテムの分類（中身の再帰は行わない——器自体の区分）。 */
    public static CarryClass classify(ItemStack stack) {
        return CarrySchema.classify(stack);
    }

    /** 分類だけの概算。N-ITEM-027・浄化・容量は実転移側の動的判定で処理する。 */
    public static boolean canCarryOut(CarryClass carryClass) {
        return switch (carryClass) {
            case SALVAGE, PORTABLE_CONTAINER, ORDINARY -> true;
            case BUILDING_BULK, CREATURE, MOLD_CONTAMINATED -> false;
        };
    }

    /** 器の中身を器形式差を吸収して再帰的に返す。 */
    public static List<ItemStack> nestedContents(ItemStack stack) {
        List<ItemStack> found = new ArrayList<>();
        for (ItemStack inner : CarrySchema.containedItems(stack)) {
            found.add(inner);
            found.addAll(nestedContents(inner));
        }
        return found;
    }

    /**
     * 復路フィルタをインベントリへ適用する。通らない品は取り出して leftovers へ返す。
     * 転移が失敗した場合は呼び出し側がインベントリのスナップショットから復元する。
     */
    public static ReturnFilterResult applyReturnFilter(Container inventory) {
        return applyReturnFilter(inventory, stack -> false);
    }

    /** 転移者本人の拾得図鑑を使う復路フィルタ。 */
    public static ReturnFilterResult applyReturnFilter(Container inventory, Predicate<ItemStack> registered) {
        List<ItemStack> leftovers = new ArrayList<>();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack original = inventory.getItem(slot);
            if (original.isEmpty()) {
                continue;
            }
            ItemStack filtered = filterTopLevel(original.copy(), leftovers, registered);
            inventory.setItem(slot, filtered);
        }
        return new ReturnFilterResult(List.copyOf(leftovers));
    }

    /** スパイク互換の非破壊仕分け。細かい残置位置より、通過/拒否の観測を優先する。 */
    public static FilterResult filterReturn(Inventory inventory) {
        return filterReturn(inventory, stack -> false);
    }

    /** スパイク互換の非破壊仕分け。登録状態を判定する場合に使う。 */
    public static FilterResult filterReturn(Inventory inventory, Predicate<ItemStack> registered) {
        Inventory copy = new Inventory(null);
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            copy.setItem(slot, inventory.getItem(slot).copy());
        }
        ReturnFilterResult result = applyReturnFilter(copy, registered);
        List<ScannedItem> passed = new ArrayList<>();
        List<ScannedItem> rejected = new ArrayList<>();
        for (int slot = 0; slot < copy.getContainerSize(); slot++) {
            ItemStack stack = copy.getItem(slot);
            if (!stack.isEmpty()) {
                passed.add(new ScannedItem(slot, stack, classify(stack)));
            }
        }
        for (ItemStack stack : result.leftovers()) {
            rejected.add(new ScannedItem(-1, stack, classify(stack)));
        }
        return new FilterResult(passed, rejected);
    }

    private static ItemStack filterTopLevel(ItemStack stack, List<ItemStack> leftovers, Predicate<ItemStack> registered) {
        if (mustLeaveWhole(stack) || CarrySchema.isUnregisteredUnprocessedSalvage(stack, registered)) {
            leftovers.add(stack.copy());
            return ItemStack.EMPTY;
        }
        if (!CarrySchema.containedItems(stack).isEmpty()) {
            CapacityTracker budget = new CapacityTracker(
                    CarrySchema.isPortableContainer(stack) ? CarrySchema.portableContainerCapacity(stack) : 0,
                    CarrySchema.isPortableContainer(stack));
            filterContainerContentsInPlace(stack, budget, leftovers, registered);
        }
        return stack;
    }

    private static void filterContainerContentsInPlace(ItemStack container, CapacityTracker budget, List<ItemStack> leftovers, Predicate<ItemStack> registered) {
        ItemContainerContents itemContainer = container.get(DataComponents.CONTAINER);
        if (itemContainer != null) {
            List<ItemStack> direct = new ArrayList<>();
            itemContainer.stream().forEach(stack -> direct.add(stack.copy()));
            container.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(filterContentList(direct, budget, leftovers, registered)));
        }

        BundleContents bundle = container.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) {
            List<ItemStack> direct = new ArrayList<>();
            bundle.items().forEach(stack -> direct.add(stack.copy()));
            List<ItemStack> filtered = filterContentList(direct, budget, leftovers, registered).stream()
                    .filter(stack -> !stack.isEmpty())
                    .toList();
            container.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(filtered));
        }
    }

    private static List<ItemStack> filterContentList(List<ItemStack> contents, CapacityTracker budget, List<ItemStack> leftovers, Predicate<ItemStack> registered) {
        List<ItemStack> kept = new ArrayList<>();
        for (ItemStack original : contents) {
            ItemStack inner = original.copy();
            if (inner.isEmpty()) {
                kept.add(ItemStack.EMPTY);
                continue;
            }
            if (mustLeaveWhole(inner)) {
                leftovers.add(inner.copy());
                kept.add(ItemStack.EMPTY);
                continue;
            }
            if (CarrySchema.isUnregisteredUnprocessedSalvage(inner, registered)) {
                int allowed = Math.min(inner.getCount(), budget.remaining());
                int excess = inner.getCount() - allowed;
                if (allowed > 0) {
                    ItemStack passing = inner.copy();
                    passing.setCount(allowed);
                    kept.add(passing);
                    budget.consume(allowed);
                } else {
                    kept.add(ItemStack.EMPTY);
                }
                if (excess > 0) {
                    ItemStack leaving = inner.copy();
                    leaving.setCount(excess);
                    leftovers.add(leaving);
                }
                continue;
            }
            if (!CarrySchema.containedItems(inner).isEmpty()) {
                CapacityTracker nestedBudget = CarrySchema.isPortableContainer(inner) && !budget.inPortableContainer()
                        ? new CapacityTracker(CarrySchema.portableContainerCapacity(inner), true)
                        : budget;
                filterContainerContentsInPlace(inner, nestedBudget, leftovers, registered);
            }
            kept.add(inner);
        }
        return kept;
    }

    /** 入れ直しで変わらない不可区分。浄化・拾い直し完了だけが正典の例外。 */
    private static boolean mustLeaveWhole(ItemStack stack) {
        return CarrySchema.isReturnProhibited(stack);
    }

    private static final class CapacityTracker {
        private int remaining;
        private final boolean inPortableContainer;

        private CapacityTracker(int capacity, boolean inPortableContainer) {
            this.remaining = Math.max(0, capacity);
            this.inPortableContainer = inPortableContainer;
        }

        private boolean inPortableContainer() {
            return inPortableContainer;
        }

        private int remaining() {
            return remaining;
        }

        private void consume(int count) {
            remaining = Math.max(0, remaining - count);
        }
    }

    /** VS-04 互換の死亡時喪失計算。本処理は DeathLossCalculator 側。 */
    public static List<ItemStack> computeDeathLoss(Inventory inventory) {
        return DeathLossCalculator.compute(inventory).lostItems();
    }
}
