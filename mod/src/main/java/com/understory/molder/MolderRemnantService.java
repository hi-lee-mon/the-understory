package com.understory.molder;

import com.understory.foreign.UnderstoryEntities;
import com.understory.salvage.SalvageObjectData;
import com.understory.salvage.SalvageObjectEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import java.util.Optional;

/** S2-02：撃破=救出の残滓を、通常の拾得物と同じ接触拾得へ乗せる小さな共通部品。 */
final class MolderRemnantService {
    private MolderRemnantService() {
    }

    static SalvageObjectEntity spawn(ServerLevel level, BlockPos pos, String placementId, ItemStack stack) {
        SalvageObjectEntity remnant = new SalvageObjectEntity(UnderstoryEntities.SALVAGE_OBJECT.get(), level);
        remnant.configure(placementId, SalvageObjectData.WORLD_UNIQUE, Optional.empty(), Optional.empty(), stack);
        remnant.setPos(pos.getX() + 0.5D, pos.getY() + 0.35D, pos.getZ() + 0.5D);
        level.addFreshEntity(remnant);
        return remnant;
    }
}
