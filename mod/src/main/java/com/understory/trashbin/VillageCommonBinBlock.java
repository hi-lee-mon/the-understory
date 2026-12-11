package com.understory.trashbin;

import com.understory.transfer.TransferService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/** VS-03：村の共同箱。個別の口が不通でも残る公共の帰還経路。 */
public class VillageCommonBinBlock extends PassageBlock {
    public VillageCommonBinBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        if (state.getValue(HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER) {
            tryEnter(level, pos, entity);
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        tryEnter(level, basePos(state, pos), player);
        return InteractionResult.CONSUME;
    }

    private static void tryEnter(Level level, BlockPos pos, Entity entity) {
        if (level.isClientSide
                || !level.dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)
                || !(entity instanceof ServerPlayer player)
                || level.getServer() == null) {
            return;
        }
        TransferService.enterVillageCommonBin(player, level.getServer(), pos);
    }
}
