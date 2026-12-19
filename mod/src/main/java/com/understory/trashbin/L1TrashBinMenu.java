package com.understory.trashbin;

import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** L1 ゴミ箱の受取口——ポスト欄は取り出し専用とし、保管庫化を防ぐ。 */
public class L1TrashBinMenu extends ChestMenu {
    private final int postSlots;

    public L1TrashBinMenu(int containerId, Inventory playerInventory, Container container) {
        super(MenuType.GENERIC_9x2, containerId, playerInventory, container, 2);
        this.postSlots = container.getContainerSize();
        for (int slot = 0; slot < postSlots; slot++) {
            PostSlot replacement = new PostSlot(container, slot, 8 + (slot % 9) * 18, 18 + (slot / 9) * 18);
            replacement.index = slot;
            this.slots.set(slot, replacement);
        }
    }

    /**
     * ポスト欄からの取り出しだけを高速移動させる。
     * ChestMenu 既定は既存スタックへのマージ時に mayPlace を見ないため、
     * プレイヤー欄から同種アイテムをポスト欄へ紛れ込ませないよう逆方向を禁じる。
     */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        ItemStack extracted = ItemStack.EMPTY;
        Slot slot = this.slots.get(index);
        if (slot == null || !slot.hasItem() || index >= postSlots) {
            return ItemStack.EMPTY;
        }

        ItemStack slotStack = slot.getItem();
        extracted = slotStack.copy();
        if (!this.moveItemStackTo(slotStack, postSlots, this.slots.size(), true)) {
            return ItemStack.EMPTY;
        }
        if (slotStack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        return extracted;
    }

    private static final class PostSlot extends Slot {
        private PostSlot(Container container, int slot, int x, int y) {
            super(container, slot, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }
    }
}
