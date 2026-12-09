package com.understory.item;

import com.understory.TheUnderstory;
import com.understory.block.UnderstoryBlocks;
import net.minecraft.world.item.BlockItem;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** MOD 内アイテムの登録。 */
public final class UnderstoryItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(TheUnderstory.MODID);

    public static final DeferredItem<BlockItem> L1_TRASH_BIN_ITEM = ITEMS.registerSimpleBlockItem(
            "l1_trash_bin", UnderstoryBlocks.L1_TRASH_BIN);

    public static final DeferredItem<BlockItem> DISCARD_SITE_CORE_ITEM = ITEMS.registerSimpleBlockItem(
            "discard_site_core", UnderstoryBlocks.DISCARD_SITE_CORE);

    private UnderstoryItems() {
    }
}
