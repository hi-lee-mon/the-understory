package com.understory.trashbin;

import com.understory.block.UnderstoryBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.Optional;
import java.util.UUID;

/**
 * VS-15：L1 ゴミ箱のポスト欄と設置者情報。
 * 投入物はここに蓄積せず、返礼・届きものだけを保持する。
 */
public class L1TrashBinBlockEntity extends RandomizableContainerBlockEntity {
    private static final int POST_SLOTS = 18;

    private NonNullList<ItemStack> items = NonNullList.withSize(POST_SLOTS, ItemStack.EMPTY);
    @Nullable
    private UUID ownerUuid;
    private String ownerName = "";
    private boolean namedDevice;

    public L1TrashBinBlockEntity(BlockPos pos, BlockState blockState) {
        super(UnderstoryBlockEntities.L1_TRASH_BIN.get(), pos, blockState);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!this.trySaveLootTable(tag)) {
            ContainerHelper.saveAllItems(tag, this.items, registries);
        }
        if (ownerUuid != null) {
            tag.putString("owner_uuid", ownerUuid.toString());
        }
        if (!ownerName.isEmpty()) {
            tag.putString("owner_name", ownerName);
        }
        tag.putBoolean("named_device", namedDevice);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.items = NonNullList.withSize(this.getContainerSize(), ItemStack.EMPTY);
        if (!this.tryLoadLootTable(tag)) {
            ContainerHelper.loadAllItems(tag, this.items, registries);
        }
        try {
            ownerUuid = tag.contains("owner_uuid") ? UUID.fromString(tag.getString("owner_uuid")) : null;
        } catch (IllegalArgumentException ignored) {
            ownerUuid = null;
        }
        ownerName = tag.getString("owner_name");
        namedDevice = tag.getBoolean("named_device");
    }

    @Override
    public int getContainerSize() {
        return POST_SLOTS;
    }

    @Override
    protected NonNullList<ItemStack> getItems() {
        return items;
    }

    @Override
    protected void setItems(NonNullList<ItemStack> items) {
        this.items = items;
    }

    @Override
    protected Component getDefaultName() {
        if (!ownerName.isEmpty()) {
            return Component.translatable("block.understory.l1_trash_bin.named", ownerName);
        }
        return Component.translatable("block.understory.l1_trash_bin");
    }

    @Override
    protected AbstractContainerMenu createMenu(int id, Inventory playerInventory) {
        return new L1TrashBinMenu(id, playerInventory, this);
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        return false;
    }

    /** 所有者専用の届きものをホッパー等の自動搬出で読み取られないようにする。GUIでの手動取出は妨げない。 */
    @Override
    public boolean canTakeItem(net.minecraft.world.Container target, int slot, ItemStack stack) {
        return false;
    }

    public void setOwner(UUID uuid, String name) {
        ownerUuid = uuid;
        ownerName = name;
        setChanged();
    }

    public Optional<UUID> ownerUuid() {
        return Optional.ofNullable(ownerUuid);
    }

    public String ownerName() {
        return ownerName;
    }

    public void setNamedDevice(boolean namedDevice) {
        this.namedDevice = namedDevice;
        setChanged();
    }

    public boolean namedDevice() {
        return namedDevice;
    }

    /** 返礼・届きものをポスト欄へ入れる。入り切った数を返す。 */
    public int addPostItem(ItemStack stack) {
        int remaining = stack.getCount();
        ItemStack probe = stack.copy();
        probe.setCount(1);
        for (int slot = 0; slot < items.size() && remaining > 0; slot++) {
            ItemStack current = items.get(slot);
            if (!current.isEmpty()
                    && ItemStack.isSameItemSameComponents(current, probe)
                    && current.getCount() < current.getMaxStackSize()) {
                int accepted = Math.min(remaining, current.getMaxStackSize() - current.getCount());
                current.grow(accepted);
                remaining -= accepted;
                setChanged();
            }
        }
        for (int slot = 0; slot < items.size() && remaining > 0; slot++) {
            if (items.get(slot).isEmpty()) {
                int accepted = Math.min(remaining, stack.getMaxStackSize());
                ItemStack inserted = stack.copy();
                inserted.setCount(accepted);
                items.set(slot, inserted);
                remaining -= accepted;
                setChanged();
            }
        }
        return stack.getCount() - remaining;
    }

    public int postItemCount() {
        int count = 0;
        for (ItemStack item : items) {
            count += item.getCount();
        }
        return count;
    }
}
