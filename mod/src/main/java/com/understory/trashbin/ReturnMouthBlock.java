package com.understory.trashbin;

import com.understory.transfer.BinBindingsData;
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

/**
 * VS-03：着弾点に現れる国側の口。
 * 見た目は人サイズだが当たり判定は空にし、接触または素手使用で帰還する。
 * 台帳は位置で引くためブロックエンティティを持たず、ピストン移動も「持ち去り」として検出できる。
 */
public class ReturnMouthBlock extends PassageBlock {
    public ReturnMouthBlock(Properties properties) {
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

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && !level.isClientSide) {
            BinBindingsData bindings = level.getServer().overworld().getDataStorage()
                    .computeIfAbsent(BinBindingsData.factory(), "understory_bin_bindings");
            bindings.closeMouthAt(basePos(state, pos).asLong());
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    private static void tryEnter(Level level, BlockPos pos, Entity entity) {
        if (level.isClientSide
                || !level.dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)
                || !(entity instanceof ServerPlayer player)
                || level.getServer() == null) {
            return;
        }
        BinBindingsData bindings = level.getServer().overworld().getDataStorage()
                .computeIfAbsent(BinBindingsData.factory(), "understory_bin_bindings");
        bindings.findByMouthPos(pos.asLong())
                .ifPresent(binding -> TransferService.enterMouth(player, binding.id(), level.getServer()));
    }
}
