package com.understory.death;

import com.understory.block.UnderstoryBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/** VS-04：死亡時に失われた品を期限なく保持する没腐遺留物。 */
public class MolderRemainsBlockEntity extends BlockEntity implements Container {
    public static final int CONTAINER_SIZE = 108;
    private NonNullList<ItemStack> items = NonNullList.withSize(CONTAINER_SIZE, ItemStack.EMPTY);

    public MolderRemainsBlockEntity(BlockPos pos, BlockState blockState) {
        super(UnderstoryBlockEntities.MOLDER_REMAINS.get(), pos, blockState);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, items, registries);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        items = NonNullList.withSize(CONTAINER_SIZE, ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag, items, registries);
    }

    /** 収まらなかった品だけを返す。通常の携行品容量では 108 スロットを超えない。 */
    public List<ItemStack> addItems(List<ItemStack> stacks) {
        List<ItemStack> overflow = new ArrayList<>();
        for (ItemStack source : stacks) {
            ItemStack rest = source.copy();
            for (int slot = 0; slot < items.size() && !rest.isEmpty(); slot++) {
                ItemStack existing = items.get(slot);
                if (ItemStack.isSameItemSameComponents(existing, rest) && existing.getCount() < existing.getMaxStackSize()) {
                    int moved = Math.min(rest.getCount(), existing.getMaxStackSize() - existing.getCount());
                    existing.grow(moved);
                    rest.shrink(moved);
                }
            }
            for (int slot = 0; slot < items.size() && !rest.isEmpty(); slot++) {
                if (items.get(slot).isEmpty()) {
                    items.set(slot, rest.copy());
                    rest.setCount(0);
                }
            }
            if (!rest.isEmpty()) {
                overflow.add(rest);
            }
        }
        setChanged();
        return overflow;
    }

    @Override
    public int getContainerSize() {
        return items.size();
    }

    @Override
    public boolean isEmpty() {
        return items.stream().allMatch(ItemStack::isEmpty);
    }

    @Override
    public ItemStack getItem(int slot) {
        return items.get(slot);
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        ItemStack removed = ContainerHelper.removeItem(items, slot, amount);
        if (!removed.isEmpty()) {
            setChanged();
        }
        return removed;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return ContainerHelper.takeItem(items, slot);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        items.set(slot, stack);
        setChanged();
    }

    @Override
    public void setChanged() {
        super.setChanged();
    }

    @Override
    public boolean stillValid(Player player) {
        return true;
    }

    @Override
    public void clearContent() {
        items.clear();
        setChanged();
    }
}
