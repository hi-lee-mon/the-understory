package com.understory.death;

import com.understory.block.UnderstoryBlockEntities;
import com.understory.itemcache.PersistentItemCacheBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/** VS-04：死亡時に失われた品を期限なく保持する没腐遺留物。 */
public class MolderRemainsBlockEntity extends PersistentItemCacheBlockEntity {
    public MolderRemainsBlockEntity(BlockPos pos, BlockState blockState) {
        super(UnderstoryBlockEntities.MOLDER_REMAINS.get(), pos, blockState);
    }
}
