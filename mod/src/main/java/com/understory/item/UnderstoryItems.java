package com.understory.item;

import com.understory.TheUnderstory;
import com.understory.block.UnderstoryBlocks;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** MOD 内アイテムの登録。 */
public final class UnderstoryItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(TheUnderstory.MODID);

    public static final DeferredItem<BlockItem> DISCARD_SITE_CORE_ITEM = ITEMS.registerSimpleBlockItem(
            "discard_site_core", UnderstoryBlocks.DISCARD_SITE_CORE);

    /** VS-15：L1 ゴミ箱の正典素材（N-ITEM-083）。拾得・加工経路は後続チケットで育てる。 */
    public static final DeferredItem<net.minecraft.world.item.Item> FORSAKEN_PLANKS = ITEMS.registerSimpleItem("forsaken_planks");

    public static final DeferredItem<BlockItem> L1_BIN_ITEM = ITEMS.registerSimpleBlockItem(
            "l1_bin", UnderstoryBlocks.L1_BIN);

    public static void addCreative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) {
            event.accept(FORSAKEN_PLANKS.get());
        }
        if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
            event.accept(L1_BIN_ITEM.get());
        }
    }

    private UnderstoryItems() {
    }
}
