package com.understory.discard;

import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import com.understory.transfer.CarrySchema;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.ShulkerBoxBlock;

/** 終章再会の正本として個別保存すべき物品かを一箇所で判定する。 */
public final class IndividualMemoryClassifier {
    public static final int MAX_CONTAINER_DEPTH = 4;
    public static final int MAX_CONTAINER_SCAN_ITEMS = 64;

    private IndividualMemoryClassifier() {
    }

    public static boolean isIndividualMemory(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        return isIndividualMemory(stack, 0, new int[]{MAX_CONTAINER_SCAN_ITEMS});
    }

    private static boolean isIndividualMemory(ItemStack stack, int depth, int[] scanBudget) {
        if (stack.has(DataComponents.CUSTOM_NAME)
                || stack.isEnchanted()
                || stack.is(Items.WRITABLE_BOOK)
                || stack.is(Items.WRITTEN_BOOK)
                || stack.is(Items.ENCHANTED_BOOK)
                || stack.has(UnderstoryDataComponents.ORIGIN.get())
                || stack.has(UnderstoryDataComponents.SALVAGE_OBJECT.get())
                || CarrySchema.isInherentSalvageItem(stack)
                || stack.has(UnderstoryDataComponents.ORIGIN_DELIVERY_STATE.get())
                || stack.has(UnderstoryDataComponents.SALVAGE_REGISTERED.get())
                || stack.has(UnderstoryDataComponents.RECLAIM_COMPLETED.get())
                || stack.has(UnderstoryDataComponents.NAMED_SALVAGE.get())
                || stack.has(UnderstoryDataComponents.JOURNAL_COPY.get())
                || stack.is(UnderstoryItems.L1_TRASH_BIN_ITEM.get())
                || stack.is(UnderstoryItems.L2_TRASH_BIN_ITEM.get())
                || (stack.getItem() instanceof BlockItem blockItem && blockItem.getBlock() instanceof ShulkerBoxBlock)
                || stack.is(CarrySchema.PORTABLE_CONTAINER)
                || stack.has(DataComponents.BUNDLE_CONTENTS)) {
            return true;
        }
        var container = stack.get(DataComponents.CONTAINER);
        if (depth >= MAX_CONTAINER_DEPTH || scanBudget[0] <= 0) {
            // 上限まで読めなかった中身だけは切り捨てず、個別正本側へ倒して終章再会の情報を失わない。
            return container != null && container.nonEmptyItems().iterator().hasNext();
        }
        if (container == null) {
            return false;
        }
        for (ItemStack content : container.nonEmptyItems()) {
            scanBudget[0]--;
            if (scanBudget[0] < 0) {
                return true;
            }
            if (isIndividualMemory(content, depth + 1, scanBudget)) {
                return true;
            }
        }
        return false;
    }
}
