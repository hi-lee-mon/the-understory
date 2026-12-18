package com.understory.block;

import com.understory.TheUnderstory;
import com.understory.death.MolderRemainsBlock;
import com.understory.trashbin.L1TrashBinBlock;
import com.understory.trashbin.L2TrashBinBlock;
import com.understory.trashbin.ReturnMouthBlock;
import com.understory.trashbin.VillageCommonBinBlock;
import com.understory.moonlight.MoonlightStreakBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

/** MOD 内ブロックの登録。 */
public final class UnderstoryBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(TheUnderstory.MODID);

    /** VS-15：現実側で物を捨て、返礼を受け取る常用装置。 */
    public static final DeferredBlock<L1TrashBinBlock> L1_TRASH_BIN = BLOCKS.register(
            "l1_trash_bin",
            () -> new L1TrashBinBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BROWN)
                    .strength(1.5F, 6.0F)
                    .sound(SoundType.WOOD)));

    /** VS-02：現実側でプレイヤー自身が入り、国へ転移する人サイズの箱。 */
    public static final DeferredBlock<L2TrashBinBlock> L2_TRASH_BIN = BLOCKS.register(
            "l2_trash_bin",
            () -> new L2TrashBinBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BROWN)
                    .strength(2.0F, 6.0F)
                    .sound(SoundType.WOOD)
                    .noOcclusion()));

    /** VS-03：着弾点に現れ、対応する現実側の箱へ返す国側の口。 */
    public static final DeferredBlock<ReturnMouthBlock> RETURN_MOUTH = BLOCKS.register(
            "return_mouth",
            () -> new ReturnMouthBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BROWN)
                    .strength(2.0F, 6.0F)
                    .sound(SoundType.WOOD)
                    .noOcclusion()));

    /** VS-03：村の共同箱。帰れない状態を作らない公共フォールバックなので破壊不可にする。 */
    public static final DeferredBlock<VillageCommonBinBlock> VILLAGE_COMMON_BIN = BLOCKS.register(
            "village_common_bin",
            () -> new VillageCommonBinBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BROWN)
                    .strength(-1.0F, 3600000.0F)
                    .sound(SoundType.WOOD)
                    .noOcclusion()));

    /**
     * VS-12：自分の捨て場の中心に定着する箱の最小実体。
     * 転移・帰還口としての相互作用は VS-03 で結線する。
     */
    public static final DeferredBlock<Block> DISCARD_SITE_CORE = BLOCKS.registerSimpleBlock(
            "discard_site_core",
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BROWN)
                    .strength(1.5F, 6.0F)
                    .sound(SoundType.WOOD));

    /** VS-04：死亡地点に期限なく残り、失われた品を拾い直せる没腐遺留物。 */
    public static final DeferredBlock<MolderRemainsBlock> MOLDER_REMAINS = BLOCKS.register(
            "molder_remains",
            () -> new MolderRemainsBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_PURPLE)
                    .strength(1.0F, 4.0F)
                    .sound(SoundType.SCULK)
                    .noOcclusion()));

    /** VS-05：復路で持ち出せず、国側口の足下に期限なく残る品。 */
    public static final DeferredBlock<com.understory.transfer.StrandedItemsBlock> STRANDED_ITEMS = BLOCKS.register(
            "stranded_items",
            () -> new com.understory.transfer.StrandedItemsBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BROWN)
                    .strength(1.0F, 4.0F)
                    .sound(SoundType.WOOD)
                    .noOcclusion()));

    /** VS-24：月光で開くまで通行を塞ぐ、破壊で抜けられない没腐の根。 */
    public static final DeferredBlock<Block> MOLDER_ROOT = BLOCKS.registerSimpleBlock(
            "molder_root",
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BROWN)
                    .strength(-1.0F, 3600000.0F)
                    .sound(SoundType.MANGROVE_ROOTS)
                    .noOcclusion());


    /** C2-05：座礁船の貨物室をP3まで封じる、相互作用を持たない郵便貨物の山。 */
    public static final DeferredBlock<Block> SEALED_MAIL_CARGO = BLOCKS.registerSimpleBlock(
            "sealed_mail_cargo",
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.SNOW)
                    .strength(-1.0F, 3600000.0F)
                    .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)
                    .sound(SoundType.WOOL));

    /** VS-26：結末Aの農園へ植わる満月の実系作物。骨格なので成長経済は持たない。 */
    public static final DeferredBlock<ChapterCropBlock> FULL_MOON_CROP = BLOCKS.register(
            "full_moon_crop",
            () -> new ChapterCropBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_LIGHT_BLUE)
                    .strength(0.0F)
                    .sound(SoundType.CROP)
                    .noOcclusion()
                    .noCollission()
                    .lightLevel(state -> 5)));

    /** VS-26：結末Bの農園へ植わる宵の実系作物。骨格なので成長経済は持たない。 */
    public static final DeferredBlock<ChapterCropBlock> EVE_FRUIT_CROP = BLOCKS.register(
            "eve_fruit_crop",
            () -> new ChapterCropBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_ORANGE)
                    .strength(0.0F)
                    .sound(SoundType.CROP)
                    .noOcclusion()
                    .noCollission()
                    .lightLevel(state -> 4)));

    /** S2-03：没素材を本来の姿へ戻す拾得鍛錬台。 */
    public static final DeferredBlock<com.understory.crafting.SalvageForgeBlock> SALVAGE_FORGE = BLOCKS.register(
            "salvage_forge",
            () -> new com.understory.crafting.SalvageForgeBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BROWN)
                    .strength(2.5F, 6.0F)
                    .sound(SoundType.WOOD)));

    /** S2-03：白紙の名札へ没素材の名を預ける命名台。 */
    public static final DeferredBlock<com.understory.crafting.NamingStandBlock> NAMING_STAND = BLOCKS.register(
            "naming_stand",
            () -> new com.understory.crafting.NamingStandBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_PURPLE)
                    .strength(2.0F, 6.0F)
                    .sound(SoundType.STONE)));

    /** S2-11：読み物としては数えない、木へ揺れる白い手紙の葉。 */
    public static final DeferredBlock<MoonForestDecorBlock> LETTER_LEAF = BLOCKS.register(
            "letter_leaf",
            () -> new MoonForestDecorBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.SNOW)
                    .strength(0.1F)
                    .sound(SoundType.GRASS)
                    .noOcclusion()
                    .noCollission(),
                    MoonForestDecorBlock.paperShape()));

    /** S2-11：硬くて摘めない、果樹園の青い実。 */
    public static final DeferredBlock<MoonForestDecorBlock> UNRIPE_MOON_FRUIT = BLOCKS.register(
            "unripe_moon_fruit",
            () -> new MoonForestDecorBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLUE)
                    .strength(0.3F)
                    .sound(SoundType.STONE)
                    .noOcclusion()
                    .noCollission(),
                    MoonForestDecorBlock.smallCenteredShape(6.0D)));

    /** S2-11：枝路を装置でなく気配で示す弱い残光。 */
    public static final DeferredBlock<MoonForestDecorBlock> FIREFLY_GLOW = BLOCKS.register(
            "firefly_glow",
            () -> new MoonForestDecorBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_LIGHT_GREEN)
                    .strength(0.1F)
                    .sound(SoundType.GLASS)
                    .noOcclusion()
                    .noCollission()
                    .lightLevel(state -> 7),
                    MoonForestDecorBlock.smallCenteredShape(2.0D)));

    /** VS-24：シェーダーOFFでも径を示す一次導線の月光。 */
    public static final DeferredBlock<MoonlightStreakBlock> MOONLIGHT_STREAK = BLOCKS.register(
            "moonlight_streak",
            () -> new MoonlightStreakBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_LIGHT_BLUE)
                    .strength(-1.0F, 3600000.0F)
                    .sound(SoundType.GLASS)
                    .noOcclusion()
                    .noCollission()
                    .lightLevel(state -> switch (state.getValue(com.understory.moonlight.MoonlightStreakBlock.INTENSITY)) {
                        case 0 -> 8;
                        case 2 -> 15;
                        default -> 14;
                    })));

    private UnderstoryBlocks() {
    }
}
