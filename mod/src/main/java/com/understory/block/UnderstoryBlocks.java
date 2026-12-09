package com.understory.block;

import com.understory.TheUnderstory;
import com.understory.trashbin.L1TrashBinBlock;
import com.understory.trashbin.L2TrashBinBlock;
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

    private UnderstoryBlocks() {
    }
}
