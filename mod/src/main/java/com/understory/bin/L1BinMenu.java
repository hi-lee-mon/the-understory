package com.understory.bin;

import com.understory.block.UnderstoryBlocks;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.items.SlotItemHandler;

import javax.annotation.Nullable;

/** VS-15：L1 ゴミ箱 UI。上段は投入口、中段は返礼ポスト、下段はプレイヤーインベントリ。 */
public class L1BinMenu extends AbstractContainerMenu {
    private static final int INPUT_SLOTS = L1BinBlockEntity.INPUT_SLOTS;
    private static final int POST_SLOTS = L1BinBlockEntity.POST_SLOTS;
    private static final int BIN_SLOTS = INPUT_SLOTS + POST_SLOTS;
    private static final int PLAYER_INVENTORY_Y = 84;
    private static final int HOTBAR_Y = 142;

    @Nullable
    private final L1BinBlockEntity bin;
    @Nullable
    private final Player interactionPlayer;
    private final ItemStackHandler input;
    private final ItemStackHandler post;

    /** クライアント側生成用。内容はサーバー同期で埋まる。 */
    public L1BinMenu(int containerId, Inventory inventory) {
        this(containerId, inventory, new ItemStackHandler(INPUT_SLOTS), new ItemStackHandler(POST_SLOTS), null, null);
    }

    public L1BinMenu(int containerId, Inventory inventory, L1BinBlockEntity bin, Player player) {
        this(containerId, inventory, bin.inputHandler(), bin.postHandler(), bin, player);
    }

    private L1BinMenu(
            int containerId,
            Inventory inventory,
            ItemStackHandler input,
            ItemStackHandler post,
            @Nullable L1BinBlockEntity bin,
            @Nullable Player player) {
        super(UnderstoryMenus.L1_BIN.get(), containerId);
        this.input = input;
        this.post = post;
        this.bin = bin;
        this.interactionPlayer = player;

        for (int column = 0; column < INPUT_SLOTS; column++) {
            addSlot(new InputSlot(input, column, 8 + column * 18, 18, bin, player));
        }
        for (int column = 0; column < POST_SLOTS; column++) {
            addSlot(new PostSlot(post, column, 8 + column * 18, 47, bin, player));
        }
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(inventory, column + row * 9 + 9, 8 + column * 18, PLAYER_INVENTORY_Y + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(inventory, column, 8 + column * 18, HOTBAR_Y));
        }
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        ItemStack result = ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        result = stack.copy();
        if (index < BIN_SLOTS) {
            if (!moveItemStackTo(stack, BIN_SLOTS, slots.size(), true)) {
                return ItemStack.EMPTY;
            }
        } else {
            if (!movePlayerStackToInput(stack, player)) {
                return ItemStack.EMPTY;
            }
        }

        if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        return result;
    }

    /** 投入物は操作者ごとに帰属させる。他人の未転送分へ混ざるのを避けて個別記憶の主語を守る。 */
    private boolean movePlayerStackToInput(ItemStack stack, Player player) {
        if (bin == null || interactionPlayer == null || !interactionPlayer.getUUID().equals(player.getUUID())) {
            return moveItemStackTo(stack, 0, INPUT_SLOTS, false);
        }
        boolean moved = false;
        for (int slotIndex = 0; slotIndex < INPUT_SLOTS && !stack.isEmpty(); slotIndex++) {
            ItemStack existing = input.getStackInSlot(slotIndex);
            boolean compatible = existing.isEmpty() || ItemStack.isSameItemSameComponents(existing, stack);
            if (!compatible || !bin.canAttributeInput(slotIndex, player.getUUID())) {
                continue;
            }
            int before = stack.getCount();
            ItemStack remainder = input.insertItem(slotIndex, stack.copy(), false);
            int inserted = before - remainder.getCount();
            if (inserted > 0) {
                stack.shrink(inserted);
                bin.attributeInput(slotIndex, player);
                moved = true;
            }
        }
        return moved;
    }

    @Override
    public boolean stillValid(Player player) {
        if (bin == null || bin.getLevel() == null) {
            return true;
        }
        return bin.getLevel().getBlockState(bin.getBlockPos()).is(UnderstoryBlocks.L1_BIN.get())
                && player.canInteractWithBlock(bin.getBlockPos(), 4.0);
    }

    private static class InputSlot extends SlotItemHandler {
        @Nullable
        private final L1BinBlockEntity bin;
        @Nullable
        private final Player player;

        InputSlot(ItemStackHandler handler, int index, int x, int y, @Nullable L1BinBlockEntity bin, @Nullable Player player) {
            super(handler, index, x, y);
            this.bin = bin;
            this.player = player;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            if (!super.mayPlace(stack)) {
                return false;
            }
            return bin == null || player == null || bin.canAttributeInput(index, player.getUUID());
        }

        @Override
        public boolean mayPickup(Player player) {
            // 投入口は一時保管場所ではない。入れた時点で転送へ委ね、取り返し・帰属すり替えを許さない。
            return false;
        }

        @Override
        public void setByPlayer(ItemStack newStack, ItemStack oldStack) {
            super.setByPlayer(newStack, oldStack);
            if (bin != null && player != null) {
                bin.attributeInput(index, player);
            }
        }
    }

    private static class PostSlot extends SlotItemHandler {
        @Nullable
        private final L1BinBlockEntity bin;
        @Nullable
        private final Player menuPlayer;

        PostSlot(ItemStackHandler handler, int index, int x, int y, @Nullable L1BinBlockEntity bin, @Nullable Player menuPlayer) {
            super(handler, index, x, y);
            this.bin = bin;
            this.menuPlayer = menuPlayer;
        }

        @Override
        public ItemStack getItem() {
            ItemStack item = super.getItem();
            if (bin != null
                    && bin.ownerUuid() != null
                    && menuPlayer != null
                    && !bin.ownerUuid().equals(menuPlayer.getUUID())) {
                // サーバー側スロットから空に見せることで、同期データでも所有者以外へ返礼を見せない。
                return ItemStack.EMPTY;
            }
            return item;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }

        @Override
        public boolean mayPickup(Player player) {
            if (!super.mayPickup(player)) {
                return false;
            }
            if (bin == null || bin.ownerUuid() == null) {
                return true;
            }
            // 返礼は宛名つきのポストであり、他人の箱から所有者宛の物を抜き取らせない。
            return bin.ownerUuid().equals(player.getUUID());
        }
    }

}
