package com.understory.item;

import com.understory.TheUnderstory;
import com.understory.block.UnderstoryBlocks;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.component.BundleContents;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** MOD 内アイテムの登録。 */
public final class UnderstoryItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(TheUnderstory.MODID);

    public static final DeferredItem<BinBlockItem> L1_TRASH_BIN_ITEM = ITEMS.register(
            "l1_trash_bin", () -> new BinBlockItem(UnderstoryBlocks.L1_TRASH_BIN.get(), new net.minecraft.world.item.Item.Properties()));

    public static final DeferredItem<BlockItem> DISCARD_SITE_CORE_ITEM = ITEMS.registerSimpleBlockItem(
            "discard_site_core", UnderstoryBlocks.DISCARD_SITE_CORE);

    public static final DeferredItem<BlockItem> STRANDED_ITEMS_ITEM = ITEMS.registerSimpleBlockItem(
            "stranded_items", UnderstoryBlocks.STRANDED_ITEMS);

    /** VS-02：ノミの手紙と L2 レシピ案内を兼ねた固定所持品。 */
    public static final DeferredItem<InvitationCardItem> INVITATION_CARD = ITEMS.registerItem(
            "invitation_card",
            InvitationCardItem::new,
            new Item.Properties().stacksTo(1).fireResistant().rarity(Rarity.UNCOMMON));

    public static final DeferredItem<BinBlockItem> L2_TRASH_BIN_ITEM = ITEMS.register(
            "l2_trash_bin", () -> new BinBlockItem(UnderstoryBlocks.L2_TRASH_BIN.get(), new net.minecraft.world.item.Item.Properties()));

    /** VS-03：閉じた口の回収残滓。再設置・再転移はできない。 */
    public static final DeferredItem<Item> CLOSED_MOUTH = ITEMS.registerItem(
            "closed_mouth",
            Item::new,
            new Item.Properties().stacksTo(1));

    /** VS-05：未登録・未加工の収め物を容量つきで持ち帰る携行品の最小実体。 */
    public static final DeferredItem<PortableContainerItem> SALVAGE_POUCH = ITEMS.registerItem(
            "salvage_pouch",
            PortableContainerItem::new,
            new Item.Properties().stacksTo(1).component(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY));

    /** VS-05：N-ITEM-027「名の残る部位」の検証用最小実体。拾い直し完了品だけが例外的に持ち帰れる。 */
    public static final DeferredItem<Item> NAMED_REMNANT = ITEMS.registerItem(
            "named_remnant",
            Item::new,
            new Item.Properties().stacksTo(1).rarity(Rarity.RARE));

    /** VS-17：没素材判定接口を通す最小の没素材。本格な材質群は後続チケットで足す。 */
    public static final DeferredItem<Item> MOLDER_PLANK = ITEMS.registerItem(
            "molder_plank",
            Item::new,
            new Item.Properties());

    /** VS-17：章アフィニティへ送らず、実物として浜へ残す不可分類品の最小実体。 */
    public static final DeferredItem<Item> UNCLASSIFIABLE_OBJECT = ITEMS.registerItem(
            "unclassifiable_object",
            Item::new,
            new Item.Properties());


    /** VS-22：村到達で拾い人の翁から渡される読み返しの器。 */
    public static final DeferredItem<VillageJournalItem> VILLAGE_JOURNAL = ITEMS.registerItem(
            "village_journal",
            VillageJournalItem::new,
            new Item.Properties().stacksTo(1).fireResistant().rarity(Rarity.RARE));


    /** VS-23：満月の夜のために編まれ、一度も使われなかった摘み籠。容量4の拾得物専用容器。 */
    public static final DeferredItem<PortableContainerItem> PICKING_BASKET = ITEMS.registerItem(
            "picking_basket",
            PortableContainerItem::new,
            new Item.Properties().stacksTo(1).component(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY));

    /** VS-23：第1章の代表素材。骨格なので本格的な用途は後続チケットで足す。 */
    public static final DeferredItem<Item> MOON_CRYSTAL_SHARD = ITEMS.registerItem(
            "moon_crystal_shard",
            Item::new,
            new Item.Properties().stacksTo(16));

    public static final DeferredItem<Item> EVE_FRUIT = ITEMS.registerItem(
            "eve_fruit",
            Item::new,
            new Item.Properties().stacksTo(16));

    public static final DeferredItem<Item> MOON_DEW = ITEMS.registerItem(
            "moon_dew",
            Item::new,
            new Item.Properties().stacksTo(16));

    public static final DeferredItem<Item> EVE_FRUIT_SEED = ITEMS.registerItem(
            "eve_fruit_seed",
            Item::new,
            new Item.Properties().stacksTo(16));

    /** VS-20：N-ITEM-090 の骨格品。本格的な武器性能は小遭遇実装で調整する。 */
    public static final DeferredItem<Item> WORN_FARM_TOOL = ITEMS.registerItem(
            "worn_farm_tool",
            Item::new,
            new Item.Properties().stacksTo(1));

    public static final DeferredItem<Item> DRIFTWOOD_CLUB = ITEMS.registerItem(
            "driftwood_club",
            Item::new,
            new Item.Properties().stacksTo(1));

    public static final DeferredItem<Item> MOLD_BLADE_SHARD = ITEMS.registerItem(
            "mold_blade_shard",
            Item::new,
            new Item.Properties().stacksTo(1));

    // TX-00-FLV01：淀みの窪地の「届かなかった物」群——正典 docs/52 の7品。
    // inertな遺物であり機能を持たない（包みは「結び目が一度も解かれていない」ので開ける手段を持たせない）。
    // 使い古した農具だけは浜の即興武器 WORN_FARM_TOOL と同一物体種として既存品を使い、インスタンスのflavorで区別する。
    /** 宛名のない包み——届け先を持たなかった小包。 */
    public static final DeferredItem<Item> UNADDRESSED_PARCEL = ITEMS.registerItem(
            "unaddressed_parcel",
            Item::new,
            new Item.Properties().stacksTo(1));

    /** 名付きの鍬——柄に「たねまき」と刻まれた鍬。 */
    public static final DeferredItem<Item> NAMED_HOE = ITEMS.registerItem(
            "named_hoe",
            Item::new,
            new Item.Properties().stacksTo(1));

    /** 手紙の束——糸で綴じられた届かなかった手紙群。 */
    public static final DeferredItem<Item> LETTER_BUNDLE = ITEMS.registerItem(
            "letter_bundle",
            Item::new,
            new Item.Properties().stacksTo(1));

    /** 片方の靴——もう片方はまだどこかを流れている。 */
    public static final DeferredItem<Item> SINGLE_SHOE = ITEMS.registerItem(
            "single_shoe",
            Item::new,
            new Item.Properties().stacksTo(1));

    /** 小箱——「大切なもの」とだけ書かれた開かずの箱。 */
    public static final DeferredItem<Item> SMALL_KEEPSAKE_BOX = ITEMS.registerItem(
            "small_keepsake_box",
            Item::new,
            new Item.Properties().stacksTo(1));

    /** 淀んだ澱——届かなかったものたちの底の色。固まった滓の塊。 */
    public static final DeferredItem<Item> STAGNANT_DREGS = ITEMS.registerItem(
            "stagnant_dregs",
            Item::new,
            new Item.Properties().stacksTo(1));

    /** VS-25：N-ITEM-088。月欠狼を翁へ返した参加者へ届く上位没素材。 */
    public static final DeferredItem<Item> MOON_FRAGMENT = ITEMS.registerItem(
            "moon_fragment",
            Item::new,
            new Item.Properties().stacksTo(16).rarity(Rarity.RARE));

    /** VS-26：撃破後に開く白紙の最終頁。閉じても再開できる結末綴じ画面の器。 */
    public static final DeferredItem<BlankFinalPageItem> BLANK_FINAL_PAGE = ITEMS.registerItem(
            "blank_final_page",
            BlankFinalPageItem::new,
            new Item.Properties().stacksTo(1).fireResistant().rarity(Rarity.RARE));

    /** VS-26：結末Aで一度だけ実る大実の骨格品。 */
    public static final DeferredItem<Item> FULL_MOON_FRUIT = ITEMS.registerItem(
            "full_moon_fruit",
            Item::new,
            new Item.Properties().stacksTo(8).rarity(Rarity.UNCOMMON));

    /** VS-20：TX-00-CIP01。 */
    public static final DeferredItem<RuneFragmentItem> RUNE_FRAGMENT = ITEMS.registerItem(
            "rune_fragment",
            RuneFragmentItem::new,
            new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON));

    /** S2-03：拾得鍛錬台。 */
    public static final DeferredItem<BlockItem> SALVAGE_FORGE_ITEM = ITEMS.registerSimpleBlockItem(
            "salvage_forge", UnderstoryBlocks.SALVAGE_FORGE);

    /** S2-03：命名台。 */
    public static final DeferredItem<BlockItem> NAMING_STAND_ITEM = ITEMS.registerSimpleBlockItem(
            "naming_stand", UnderstoryBlocks.NAMING_STAND);

    /** S2-03：携行品の成長段階。容量はJSON側の静的定義。 */
    public static final DeferredItem<PortableContainerItem> SALVAGE_POUCH_EXPANDED = ITEMS.registerItem(
            "salvage_pouch_expanded",
            PortableContainerItem::new,
            new Item.Properties().stacksTo(1).component(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY));

    public static final DeferredItem<PortableContainerItem> SALVAGE_POUCH_LARGE = ITEMS.registerItem(
            "salvage_pouch_large",
            PortableContainerItem::new,
            new Item.Properties().stacksTo(1).component(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY));

    /** S2-03：拾得鍛錬の最小素材群。 */
    public static final DeferredItem<Item> MOLDER_IRON = ITEMS.registerItem(
            "molder_iron", Item::new, new Item.Properties().stacksTo(32));

    public static final DeferredItem<Item> MOLDER_GEAR = ITEMS.registerItem(
            "molder_gear", Item::new, new Item.Properties().stacksTo(16));

    public static final DeferredItem<Item> PAPER_PIECE = ITEMS.registerItem(
            "paper_piece", Item::new, new Item.Properties().stacksTo(32));

    public static final DeferredItem<Item> BLANK_NAME_TAG = ITEMS.registerItem(
            "blank_name_tag", Item::new, new Item.Properties().stacksTo(16).rarity(Rarity.UNCOMMON));

    public static final DeferredItem<Item> FULL_MOON_CRYSTAL = ITEMS.registerItem(
            "full_moon_crystal", Item::new, new Item.Properties().stacksTo(8).rarity(Rarity.RARE));

    /** S2-03：N-GEAR-001。近接 5.5・速度1.6・耐久131 の骨格。 */
    public static final DeferredItem<ScavengerHookItem> SCAVENGER_HOOK = ITEMS.registerItem(
            "scavenger_hook",
            ScavengerHookItem::new,
            new Item.Properties().stacksTo(1).durability(131).attributes(
                    net.minecraft.world.item.component.ItemAttributeModifiers.builder()
                            .add(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE,
                                    new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                                            net.minecraft.world.item.Item.BASE_ATTACK_DAMAGE_ID,
                                            4.5D,
                                            net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE),
                                    net.minecraft.world.entity.EquipmentSlotGroup.MAINHAND)
                            .add(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED,
                                    new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                                            net.minecraft.world.item.Item.BASE_ATTACK_SPEED_ID,
                                            -2.4D,
                                            net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE),
                                    net.minecraft.world.entity.EquipmentSlotGroup.MAINHAND)
                            .build()));

    /** S2-04：N-ITEM-101。月下の小島の祠に置かれる、途中で止まったレコード。 */
    public static final DeferredItem<Item> SCRATCHED_RECORD_HARVEST = ITEMS.registerItem(
            "scratched_record_harvest",
            Item::new,
            new Item.Properties().stacksTo(1).rarity(Rarity.RARE)
                    .jukeboxPlayable(com.understory.sound.UnderstorySoundEvents.HARVEST_SONG));

    /** C2-03：第2章の手紙・記録素材。実物の用途は拾得鍛錬とboss報酬側で育てる。 */
    public static final DeferredItem<Item> UNREAD_LETTER = ITEMS.registerItem(
            "unread_letter", Item::new, new Item.Properties().stacksTo(16));

    public static final DeferredItem<Item> DELIVERED_LETTER = ITEMS.registerItem(
            "delivered_letter", Item::new, new Item.Properties().stacksTo(8).rarity(Rarity.RARE));

    public static final DeferredItem<Item> UNREAD_VOYAGE_LOG = ITEMS.registerItem(
            "unread_voyage_log", Item::new, new Item.Properties().stacksTo(16));

    public static final DeferredItem<Item> UNDELIVERED_MAIL_BUNDLE = ITEMS.registerItem(
            "undelivered_mail_bundle", Item::new, new Item.Properties().stacksTo(8));

    public static final DeferredItem<Item> UNANSWERED_LETTER = ITEMS.registerItem(
            "unanswered_letter", Item::new, new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON));

    public static final DeferredItem<Item> LIGHTHOUSE_KEEPER_KEEPSAKE = ITEMS.registerItem(
            "lighthouse_keeper_keepsake", Item::new, new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON));


    /** C2-05：P3の課題品「差出人のない手紙」の視覚モデル。通常inventoryへは配らない。 */
    public static final DeferredItem<Item> SENDERLESS_LETTER = ITEMS.registerItem(
            "senderless_letter", Item::new, new Item.Properties().stacksTo(1).rarity(Rarity.RARE));

    /** S2-01：N-GEAR-011。現実側で縁の地・異物を指す序盤の案内器。 */
    public static final DeferredItem<EdgeCompassItem> EDGE_COMPASS = ITEMS.registerItem(
            "edge_compass",
            EdgeCompassItem::new,
            new Item.Properties().stacksTo(1).durability(256).rarity(Rarity.UNCOMMON));

    private UnderstoryItems() {
    }
}
