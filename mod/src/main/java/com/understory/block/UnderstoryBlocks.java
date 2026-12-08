package com.understory.block;

import com.understory.TheUnderstory;
import com.understory.bin.L1BinBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

/** MOD 内ブロックの登録。 */
public final class UnderstoryBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(TheUnderstory.MODID);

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

    /** VS-15：現実側で常用する L1 ゴミ箱。人は入れず、投入物と返礼だけが通る。 */
    public static final DeferredBlock<L1BinBlock> L1_BIN = BLOCKS.register(
            "l1_bin",
            () -> new L1BinBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BROWN)
                    .strength(2.0F, 6.0F)
                    .sound(SoundType.WOOD)));

    private UnderstoryBlocks() {
    }
}
