package com.understory.transfer;

import com.understory.registry.SalvageRegistryService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.component.DataComponents;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import net.neoforged.neoforge.event.ItemStackedOnOtherEvent;
import org.apache.commons.lang3.math.Fraction;

import java.util.List;
import java.util.function.Predicate;

/** VS-05/S2-08：国にいる間の携行品クリック境界。不可品は拒否し、容量超過の未加工品は残り容量だけ部分収納する。 */
public final class CarryInteractionGuard {
    private CarryInteractionGuard() {
    }

    public enum InsertionOutcome {
        ALLOW_VANILLA,
        REJECT,
        PARTIAL
    }

    /** 正典容量の観点だけを見たクリック判定。vanilla重量側の上限は実挿入時にさらに効く。 */
    public record InsertionDecision(InsertionOutcome outcome, int maxCanonicalInsert, int additionalCapacityCount, int remainingCapacity) {
        static InsertionDecision allow(int additionalCapacityCount, int remainingCapacity) {
            return new InsertionDecision(InsertionOutcome.ALLOW_VANILLA, 0, additionalCapacityCount, remainingCapacity);
        }

        static InsertionDecision reject(int additionalCapacityCount, int remainingCapacity) {
            return new InsertionDecision(InsertionOutcome.REJECT, 0, additionalCapacityCount, remainingCapacity);
        }

        static InsertionDecision partial(int maxCanonicalInsert, int additionalCapacityCount, int remainingCapacity) {
            return new InsertionDecision(InsertionOutcome.PARTIAL, maxCanonicalInsert, additionalCapacityCount, remainingCapacity);
        }
    }

    public static void onItemStackedOnOther(ItemStackedOnOtherEvent event) {
        if (!event.getPlayer().level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return;
        }
        if (event.getClickAction() != ClickAction.SECONDARY) {
            return;
        }
        ItemStack carried = event.getCarriedItem();
        ItemStack stackedOn = event.getStackedOnItem();
        if (CarrySchema.isPortableContainer(carried) && !stackedOn.isEmpty()) {
            handleInsertion(event, carried, stackedOn, true);
            return;
        }
        if (CarrySchema.isPortableContainer(stackedOn) && !carried.isEmpty()) {
            handleInsertion(event, stackedOn, carried, false);
        }
    }

    /** 右クリックで不可区分品が携行品へ入る両方向（品→器、器→品）だけを止める。 */
    public static boolean shouldBlockPortableContainerInsertion(ItemStack carried, ItemStack stackedOn, ClickAction action) {
        return shouldBlockPortableContainerInsertion(null, carried, stackedOn, action);
    }

    public static boolean shouldBlockPortableContainerInsertion(Player player, ItemStack carried, ItemStack stackedOn, ClickAction action) {
        if (action != ClickAction.SECONDARY) {
            return false;
        }
        Predicate<ItemStack> registered = player == null
                ? stack -> false
                : stack -> SalvageRegistryService.isRegistered(player, stack);
        if (CarrySchema.isPortableContainer(carried) && !stackedOn.isEmpty()) {
            return decideInsertion(carried, stackedOn, registered).outcome() == InsertionOutcome.REJECT;
        }
        if (CarrySchema.isPortableContainer(stackedOn) && !carried.isEmpty()) {
            return decideInsertion(stackedOn, carried, registered).outcome() == InsertionOutcome.REJECT;
        }
        return false;
    }

    /** 計上対象・入れ子・器ごと拒否の境界を1箇所で決める。 */
    public static InsertionDecision decideInsertion(ItemStack container, ItemStack moving, Predicate<ItemStack> registered) {
        if (!CarrySchema.isPortableContainer(container) || moving.isEmpty()) {
            return InsertionDecision.allow(0, 0);
        }
        int remaining = remainingCapacity(container, registered);
        if (isInsertionProhibited(container, moving)) {
            return InsertionDecision.reject(0, remaining);
        }
        int additional = capacityCountIncludingContents(moving, registered);
        if (additional <= remaining) {
            return InsertionDecision.allow(additional, remaining);
        }
        if (isSimpleCapacityStack(moving, registered) && remaining > 0) {
            return InsertionDecision.partial(Math.min(moving.getCount(), remaining), additional, remaining);
        }
        return InsertionDecision.reject(additional, remaining);
    }

    /** displayと同じ深さで、容器自身のnested contentsまで未登録・未加工品を数える。 */
    public static int remainingCapacity(ItemStack container, Predicate<ItemStack> registered) {
        int capacity = CarrySchema.portableContainerCapacity(container);
        int used = CarrySchema.countUnregisteredUnprocessedContents(container, registered);
        return Math.max(0, capacity - used);
    }

    /** 追加するstack自身とnested contentsを足した容量増分。器の入れ子で容量を倍化しない。 */
    public static int capacityCountIncludingContents(ItemStack moving, Predicate<ItemStack> registered) {
        int count = CarrySchema.isUnregisteredUnprocessedSalvage(moving, registered) ? moving.getCount() : 0;
        for (ItemStack inner : CarryFilter.nestedContents(moving)) {
            if (CarrySchema.isUnregisteredUnprocessedSalvage(inner, registered)) {
                count += inner.getCount();
            }
        }
        return count;
    }

    private static boolean isSimpleCapacityStack(ItemStack moving, Predicate<ItemStack> registered) {
        return CarrySchema.isUnregisteredUnprocessedSalvage(moving, registered)
                && CarryFilter.nestedContents(moving).isEmpty();
    }

    private static boolean isInsertionProhibited(ItemStack container, ItemStack moving) {
        if (containsReturnProhibited(moving)) {
            return true;
        }
        if (container.is(com.understory.item.UnderstoryItems.PICKING_BASKET.get())) {
            return CarrySchema.classify(moving) != CarryFilter.CarryClass.SALVAGE;
        }
        return false;
    }

    /** 「不可区分は携行品にも入らない」を器の中身まで再帰的に適用する。 */
    private static boolean containsReturnProhibited(ItemStack stack) {
        if (CarrySchema.isReturnProhibited(stack)) {
            return true;
        }
        for (ItemStack inner : CarrySchema.containedItems(stack)) {
            if (containsReturnProhibited(inner)) {
                return true;
            }
        }
        return false;
    }

    private static void handleInsertion(ItemStackedOnOtherEvent event, ItemStack container, ItemStack moving, boolean movingInSlot) {
        Predicate<ItemStack> registered = stack -> SalvageRegistryService.isRegistered(event.getPlayer(), stack);
        InsertionDecision decision = decideInsertion(container, moving, registered);
        if (decision.outcome() == InsertionOutcome.ALLOW_VANILLA) {
            return;
        }
        event.setCanceled(true);
        if (decision.outcome() != InsertionOutcome.PARTIAL) {
            return;
        }
        insertPartial(event, container, moving, decision.maxCanonicalInsert(), movingInSlot);
    }

    /** 残り容量まで入れ、入らなかった分はcursor/slotへ残す。 */
    private static void insertPartial(ItemStackedOnOtherEvent event, ItemStack container, ItemStack moving, int canonicalLimit, boolean movingInSlot) {
        BundleContents contents = container.get(DataComponents.BUNDLE_CONTENTS);
        if (contents == null || !moving.canFitInsideContainerItems()) {
            return;
        }
        int weightLimit = maxAmountByBundleWeight(contents, moving);
        int amount = Math.min(Math.min(canonicalLimit, moving.getCount()), weightLimit);
        if (amount <= 0) {
            return;
        }
        BundleContents.Mutable mutable = new BundleContents.Mutable(contents);
        int inserted = movingInSlot
                ? insertFromSlot(event.getSlot(), event.getPlayer(), mutable, amount)
                : insertFromCarried(event, moving, mutable, amount);
        if (inserted <= 0) {
            return;
        }
        container.set(DataComponents.BUNDLE_CONTENTS, mutable.toImmutable());
        playInsertSound(event.getPlayer());
    }

    private static int insertFromCarried(ItemStackedOnOtherEvent event, ItemStack moving, BundleContents.Mutable mutable, int amount) {
        ItemStack limited = moving.copy();
        limited.setCount(amount);
        int inserted = mutable.tryInsert(limited);
        if (inserted > 0) {
            moving.shrink(inserted);
            if (moving.isEmpty()) {
                event.getCarriedSlotAccess().set(ItemStack.EMPTY);
            }
        }
        return inserted;
    }

    private static int insertFromSlot(Slot slot, Player player, BundleContents.Mutable mutable, int amount) {
        ItemStack slotStack = slot.getItem();
        ItemStack taken = slot.safeTake(slotStack.getCount(), amount, player);
        if (taken.isEmpty()) {
            return 0;
        }
        int inserted = mutable.tryInsert(taken);
        if (!taken.isEmpty()) {
            slot.safeInsert(taken);
        }
        return inserted;
    }

    /** vanilla BundleContents.Mutableと同じ重量上限。正典容量の方が小さくても、壊れないよう両方を満たす。 */
    private static int maxAmountByBundleWeight(BundleContents contents, ItemStack stack) {
        Fraction available = Fraction.ONE.subtract(contents.weight());
        return Math.max(available.divideBy(bundleWeight(stack)).intValue(), 0);
    }

    private static Fraction bundleWeight(ItemStack stack) {
        BundleContents nested = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (nested != null) {
            return Fraction.getFraction(1, 16).add(nested.weight());
        }
        List<BeehiveBlockEntity.Occupant> bees = stack.getOrDefault(DataComponents.BEES, List.of());
        if (!bees.isEmpty()) {
            return Fraction.ONE;
        }
        return Fraction.getFraction(1, stack.getMaxStackSize());
    }

    private static void playInsertSound(Player player) {
        player.playSound(SoundEvents.BUNDLE_INSERT, 0.8F, 0.8F + player.level().getRandom().nextFloat() * 0.4F);
    }
}
