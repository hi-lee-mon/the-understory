package com.understory.transfer;

import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.ItemStackedOnOtherEvent;

/** VS-05：国にいる間、不可区分品を携行品へ事前に入れられないようにする GUI クリック境界。 */
public final class CarryInteractionGuard {
    private CarryInteractionGuard() {
    }

    public static void onItemStackedOnOther(ItemStackedOnOtherEvent event) {
        if (!event.getPlayer().level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return;
        }
        if (shouldBlockPortableContainerInsertion(event.getPlayer(), event.getCarriedItem(), event.getStackedOnItem(), event.getClickAction())) {
            event.setCanceled(true);
        }
    }

    /** 右クリックで不可区分品が携行品へ入る両方向（品→器、器→品）だけを止める。 */
    public static boolean shouldBlockPortableContainerInsertion(ItemStack carried, ItemStack stackedOn, ClickAction action) {
        if (action != ClickAction.SECONDARY) {
            return false;
        }
        return movesIntoPortableContainer(carried, stackedOn, stack -> false) || movesIntoPortableContainer(stackedOn, carried, stack -> false);
    }

    public static boolean shouldBlockPortableContainerInsertion(net.minecraft.world.entity.player.Player player, ItemStack carried, ItemStack stackedOn, ClickAction action) {
        if (action != ClickAction.SECONDARY) {
            return false;
        }
        java.util.function.Predicate<ItemStack> registered = stack ->
                com.understory.registry.SalvageRegistryService.isRegistered(player, stack);
        return movesIntoPortableContainer(carried, stackedOn, registered) || movesIntoPortableContainer(stackedOn, carried, registered);
    }

    private static boolean movesIntoPortableContainer(ItemStack moving, ItemStack possibleContainer, java.util.function.Predicate<ItemStack> registered) {
        if (moving.isEmpty() || !CarrySchema.isPortableContainer(possibleContainer)) {
            return false;
        }
        if (possibleContainer.is(com.understory.item.UnderstoryItems.PICKING_BASKET.get())) {
            return CarrySchema.classify(moving) != CarryFilter.CarryClass.SALVAGE
                    || exceedsUnprocessedCapacity(moving, possibleContainer, registered);
        }
        return CarrySchema.isReturnProhibited(moving) || exceedsUnprocessedCapacity(moving, possibleContainer, registered);
    }


    /** 容量超過の操作は最小実装では部分収納を作らず、操作ごと止める。 */
    private static boolean exceedsUnprocessedCapacity(ItemStack moving, ItemStack container, java.util.function.Predicate<ItemStack> registered) {
        if (!CarrySchema.isUnregisteredUnprocessedSalvage(moving, registered)) {
            return false;
        }
        int capacity = CarrySchema.portableContainerCapacity(container);
        int current = 0;
        for (ItemStack inner : CarryFilter.nestedContents(container)) {
            if (CarrySchema.isUnregisteredUnprocessedSalvage(inner, registered)) {
                current += inner.getCount();
            }
        }
        return current + moving.getCount() > capacity;
    }
}
