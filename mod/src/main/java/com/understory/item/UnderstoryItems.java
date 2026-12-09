package com.understory.item;

import com.understory.TheUnderstory;
import com.understory.block.UnderstoryBlocks;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** MOD 内アイテムの登録。 */
public final class UnderstoryItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(TheUnderstory.MODID);

    public static final DeferredItem<BlockItem> L1_TRASH_BIN_ITEM = ITEMS.registerSimpleBlockItem(
            "l1_trash_bin", UnderstoryBlocks.L1_TRASH_BIN);

    public static final DeferredItem<BlockItem> DISCARD_SITE_CORE_ITEM = ITEMS.registerSimpleBlockItem(
            "discard_site_core", UnderstoryBlocks.DISCARD_SITE_CORE);

    /** VS-02：ノミの手紙と L2 レシピ案内を兼ねた固定所持品。 */
    public static final DeferredItem<InvitationCardItem> INVITATION_CARD = ITEMS.registerItem(
            "invitation_card",
            InvitationCardItem::new,
            new Item.Properties().stacksTo(1).fireResistant().rarity(Rarity.UNCOMMON));

    public static final DeferredItem<BlockItem> L2_TRASH_BIN_ITEM = ITEMS.registerSimpleBlockItem(
            "l2_trash_bin", UnderstoryBlocks.L2_TRASH_BIN);

    /** VS-03：閉じた口の回収残滓。再設置・再転移はできない。 */
    public static final DeferredItem<Item> CLOSED_MOUTH = ITEMS.registerItem(
            "closed_mouth",
            Item::new,
            new Item.Properties().stacksTo(1));

    private UnderstoryItems() {
    }
}
