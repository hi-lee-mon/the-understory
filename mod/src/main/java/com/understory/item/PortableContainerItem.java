package com.understory.item;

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
        PortableContainerDisplay.appendHoverText(stack, tooltipComponents);
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return PortableContainerDisplay.isBarVisible(stack);
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        return PortableContainerDisplay.getBarWidth(stack);
    }

    @Override
    public int getBarColor(ItemStack stack) {
        return PortableContainerDisplay.getBarColor(stack);
    }
}
