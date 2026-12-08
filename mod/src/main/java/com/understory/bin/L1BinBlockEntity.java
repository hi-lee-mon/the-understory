package com.understory.bin;

import com.understory.discard.DiscardProcessingService;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.items.ItemStackHandler;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * VS-15：L1 ゴミ箱の実体。
 * 投入スロットは滞留場所ではなく「転送待ちの口」として扱い、サーバーティックで消費して個別層へ記録する。
 * 返礼用ポストは通常スロットとは分離し、箱内に残る受け取り物だけを保持する。
 */
public class L1BinBlockEntity extends BlockEntity implements MenuProvider {
    public static final int INPUT_SLOTS = 9;
    public static final int POST_SLOTS = 9;

    private final ItemStackHandler input = new ItemStackHandler(INPUT_SLOTS) {
        @Override
        protected void onContentsChanged(int slot) {
            inputDirty = true;
            setChanged();
        }
    };
    private final ItemStackHandler post = new ItemStackHandler(POST_SLOTS) {
        @Override
        protected void onContentsChanged(int slot) {
            setChanged();
        }
    };
    private final List<ItemStack> pendingPost = new ArrayList<>();
    private final Map<Integer, UUID> inputInserterIds = new HashMap<>();
    private final Map<Integer, ServerPlayer> inputInserterEntities = new HashMap<>();
    private boolean inputDirty;
    @Nullable
    private UUID ownerUuid;
    private String ownerName = "";

    public L1BinBlockEntity(BlockPos pos, BlockState state) {
        super(UnderstoryBlockEntities.L1_BIN.get(), pos, state);
    }

    public ItemStackHandler inputHandler() {
        return input;
    }

    public ItemStackHandler postHandler() {
        return post;
    }

    public int pendingPostCount() {
        return pendingPost.stream().mapToInt(ItemStack::getCount).sum();
    }

    public void setOwner(UUID uuid, String name) {
        ownerUuid = uuid;
        ownerName = name == null ? "" : name;
        setChanged();
    }

    @Nullable
    public UUID ownerUuid() {
        return ownerUuid;
    }

    public String ownerName() {
        return ownerName;
    }

    /** UI の各操作者が入れた物を、その操作者の個別記憶として記録するための一時帰属。 */
    public void attributeInput(int slot, Player player) {
        if (slot < 0 || slot >= INPUT_SLOTS) {
            return;
        }
        if (input.getStackInSlot(slot).isEmpty()) {
            inputInserterIds.remove(slot);
            inputInserterEntities.remove(slot);
            return;
        }
        inputInserterIds.put(slot, player.getUUID());
        if (player instanceof FakePlayer fakePlayer) {
            inputInserterEntities.put(slot, fakePlayer);
        }
    }

    public boolean canAttributeInput(int slot, UUID playerId) {
        UUID existing = inputInserterIds.get(slot);
        return existing == null || existing.equals(playerId) || input.getStackInSlot(slot).isEmpty();
    }

    /** 転送待ちスロットに紐付く投入者。永続化・検証で帰属が失われていないかを確認する読取専用。 */
    @Nullable
    public UUID inputInserterId(int slot) {
        return inputInserterIds.get(slot);
    }

    /** 返礼・届きものを箱へ受け入れる。満杯時は失わず内部待機列へ保持する。 */
    public boolean deliverPost(ItemStack delivered) {
        if (delivered.isEmpty()) {
            return false;
        }
        ItemStack remainder = insertIntoPost(delivered.copy());
        if (!remainder.isEmpty()) {
            pendingPost.add(remainder);
        }
        setChanged();
        return true;
    }

    private ItemStack insertIntoPost(ItemStack stack) {
        ItemStack remainder = stack;
        for (int slot = 0; slot < POST_SLOTS && !remainder.isEmpty(); slot++) {
            remainder = post.insertItem(slot, remainder, false);
        }
        return remainder;
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, L1BinBlockEntity bin) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        bin.flushPendingPost();
        if (bin.inputDirty) {
            bin.processInput(serverLevel);
        }
    }

    private void flushPendingPost() {
        if (pendingPost.isEmpty()) {
            return;
        }
        Iterator<ItemStack> iterator = pendingPost.iterator();
        boolean changed = false;
        while (iterator.hasNext()) {
            ItemStack stack = iterator.next();
            ItemStack remainder = insertIntoPost(stack);
            if (remainder.isEmpty()) {
                iterator.remove();
                changed = true;
            } else if (remainder.getCount() != stack.getCount()) {
                stack.setCount(remainder.getCount());
                changed = true;
            }
        }
        if (changed) {
            setChanged();
        }
    }

    private void processInput(ServerLevel level) {
        inputDirty = false;
        MinecraftServer server = level.getServer();
        for (int slot = 0; slot < INPUT_SLOTS; slot++) {
            ItemStack stack = input.getStackInSlot(slot);
            if (stack.isEmpty()) {
                inputInserterIds.remove(slot);
                inputInserterEntities.remove(slot);
                continue;
            }
            UUID inserterId = inputInserterIds.getOrDefault(slot, ownerUuid);
            if (inserterId == null) {
                continue;
            }
            ServerPlayer inserter = server.getPlayerList().getPlayer(inserterId);
            ServerPlayer transientInserter = inputInserterEntities.get(slot);
            if (inserter == null
                    && transientInserter instanceof FakePlayer
                    && transientInserter.getUUID().equals(inserterId)) {
                // FakePlayer は検証でのみ許可する。実プレイヤーをオフライン参照で処理すると、
                // ログアウト保存の後で個別層だけが失われるため。
                inserter = transientInserter;
            }
            if (inserter == null) {
                // 投入者がオフラインでは正しい個別層へ書けないため、物を消さず次回へ保留する。
                inputDirty = true;
                continue;
            }
            DiscardProcessingService.processInsertion(server, inserter, stack, worldPosition, ownerUuid);
            input.setStackInSlot(slot, ItemStack.EMPTY);
            inputInserterIds.remove(slot);
            inputInserterEntities.remove(slot);
        }
    }

    /** 検証区画の復元用に内容物だけを消す。プレイヤー操作からは到達できない。 */
    public void clearContents() {
        for (int slot = 0; slot < INPUT_SLOTS; slot++) {
            input.setStackInSlot(slot, ItemStack.EMPTY);
        }
        for (int slot = 0; slot < POST_SLOTS; slot++) {
            post.setStackInSlot(slot, ItemStack.EMPTY);
        }
        pendingPost.clear();
        inputInserterIds.clear();
        inputInserterEntities.clear();
        inputDirty = false;
        setChanged();
    }

    /** 破壊時は転送待ちの物だけ処理を試し、返礼受取物は喪失させずドロップする。 */
    public void processAndDropOnRemove(ServerLevel level) {
        inputDirty = true;
        processInput(level);
        for (int slot = 0; slot < INPUT_SLOTS; slot++) {
            ItemStack stack = input.getStackInSlot(slot);
            if (!stack.isEmpty()) {
                Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5, stack.copy());
                input.setStackInSlot(slot, ItemStack.EMPTY);
            }
        }
        for (int slot = 0; slot < POST_SLOTS; slot++) {
            ItemStack stack = post.getStackInSlot(slot);
            if (!stack.isEmpty()) {
                Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5, stack.copy());
                post.setStackInSlot(slot, ItemStack.EMPTY);
            }
        }
        for (ItemStack stack : pendingPost) {
            Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5, stack.copy());
        }
        pendingPost.clear();
    }

    @Override
    public Component getDisplayName() {
        if (!ownerName.isEmpty()) {
            return Component.translatable("container.understory.l1_bin.named", ownerName);
        }
        return Component.translatable("container.understory.l1_bin");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
        return new L1BinMenu(containerId, inventory, this, player);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("input", input.serializeNBT(registries));
        tag.put("post", post.serializeNBT(registries));
        if (ownerUuid != null) {
            tag.putUUID("owner_uuid", ownerUuid);
        }
        tag.putString("owner_name", ownerName);
        CompoundTag attribution = new CompoundTag();
        for (Map.Entry<Integer, UUID> entry : inputInserterIds.entrySet()) {
            attribution.putUUID(Integer.toString(entry.getKey()), entry.getValue());
        }
        tag.put("input_attribution", attribution);
        ListTag pending = new ListTag();
        for (ItemStack stack : pendingPost) {
            if (!stack.isEmpty()) {
                pending.add(stack.save(registries));
            }
        }
        tag.put("pending_post", pending);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        input.deserializeNBT(registries, tag.getCompound("input"));
        post.deserializeNBT(registries, tag.getCompound("post"));
        ownerUuid = tag.hasUUID("owner_uuid") ? tag.getUUID("owner_uuid") : null;
        ownerName = tag.getString("owner_name");
        inputInserterIds.clear();
        inputInserterEntities.clear();
        CompoundTag attribution = tag.getCompound("input_attribution");
        for (String key : attribution.getAllKeys()) {
            if (!attribution.hasUUID(key)) {
                continue;
            }
            try {
                int slot = Integer.parseInt(key);
                if (slot >= 0 && slot < INPUT_SLOTS) {
                    inputInserterIds.put(slot, attribution.getUUID(key));
                }
            } catch (NumberFormatException ignored) {
                // 破損した帰属だけ落とし、箱そのものは読み込む。
            }
        }
        pendingPost.clear();
        ListTag pending = tag.getList("pending_post", Tag.TAG_COMPOUND);
        for (int i = 0; i < pending.size(); i++) {
            ItemStack.parse(registries, pending.getCompound(i)).ifPresent(pendingPost::add);
        }
        inputDirty = true;
    }
}
