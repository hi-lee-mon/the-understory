package com.understory.save;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;

import java.util.Optional;

/** ItemStackの保存NBTを、missing itemや未知componentでも失わずに運ぶ防御的な写し。 */
public final class SerializedItemStack {
    private final CompoundTag tag;

    private SerializedItemStack(CompoundTag tag) {
        this.tag = tag.copy();
    }

    public static SerializedItemStack of(CompoundTag tag) {
        return new SerializedItemStack(tag == null ? new CompoundTag() : tag);
    }

    public static SerializedItemStack fromStack(ItemStack stack, int slot, HolderLookup.Provider registries) {
        CompoundTag itemTag = new CompoundTag();
        itemTag.putInt("slot", slot);
        return new SerializedItemStack((CompoundTag) stack.save(registries, itemTag));
    }

    public Optional<ItemStack> parse(HolderLookup.Provider registries) {
        return ItemStack.parse(registries, tag.copy());
    }

    public CompoundTag tag() {
        return tag.copy();
    }

    @Override
    public boolean equals(Object object) {
        return object instanceof SerializedItemStack other && tag.equals(other.tag);
    }

    @Override
    public int hashCode() {
        return tag.hashCode();
    }
}
