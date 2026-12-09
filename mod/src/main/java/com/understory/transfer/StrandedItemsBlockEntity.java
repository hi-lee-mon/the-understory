package com.understory.transfer;

import com.understory.block.UnderstoryBlockEntities;
import com.understory.itemcache.PersistentItemCacheBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/** VS-05：復路で弾かれ、国側口の足下に期限なく残る品。 */
public class StrandedItemsBlockEntity extends PersistentItemCacheBlockEntity {
    public StrandedItemsBlockEntity(BlockPos pos, BlockState blockState) {
        super(UnderstoryBlockEntities.STRANDED_ITEMS.get(), pos, blockState);
    }
}
