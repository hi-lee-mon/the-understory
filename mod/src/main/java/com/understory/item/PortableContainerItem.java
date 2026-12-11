package com.understory.item;

import com.understory.transfer.CarryFilter;
import com.understory.transfer.CarrySchema;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/** 正典容量を持つ携行品。vanilla bundle の総量表示ではなく、器ごとの正典容量を表示する。 */
public class PortableContainerItem extends BundleItem {
    public PortableContainerItem(Item.Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltipComponents, TooltipFlag tooltipFlag) {
        int capacity = CarrySchema.portableContainerCapacity(stack);
        if (capacity > 0) {
            int used = usageCount(stack);
            tooltipComponents.add(Component.literal("拾得容量 " + used + "/" + capacity).withStyle(ChatFormatting.GRAY));
        }
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return usageCount(stack) > 0;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        int capacity = CarrySchema.portableContainerCapacity(stack);
        if (capacity <= 0) {
            return 0;
        }
        int used = usageCount(stack);
        return Math.min(1 + used * 12 / capacity, 13);
    }

    /** 摘み籠は拾得物全般、拾得の携行品は未登録・未加工の収め物だけを数える。 */
    private int usageCount(ItemStack stack) {
        if (this == UnderstoryItems.PICKING_BASKET.get()) {
            return CarrySchema.containedItems(stack).stream().mapToInt(ItemStack::getCount).sum();
        }
        int used = 0;
        for (ItemStack inner : CarryFilter.nestedContents(stack)) {
            if (CarrySchema.isUnregisteredUnprocessedSalvage(inner)) {
                used += inner.getCount();
            }
        }
        return used;
    }

}
