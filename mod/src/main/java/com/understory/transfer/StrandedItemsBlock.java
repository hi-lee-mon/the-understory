package com.understory.transfer;

import com.understory.itemcache.PersistentItemCaches;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import javax.annotation.Nullable;

/** VS-05：復路で持ち出せなかった品を静かに留める残置物。 */
public class StrandedItemsBlock extends Block implements EntityBlock {
    public StrandedItemsBlock(Properties properties) {
        super(properties);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new StrandedItemsBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            collect((ServerLevel) level, pos, serverPlayer);
        }
        return InteractionResult.CONSUME;
    }

    public static void collect(ServerLevel level, BlockPos pos, ServerPlayer player) {
        if (level.getBlockEntity(pos) instanceof StrandedItemsBlockEntity stranded) {
            PersistentItemCaches.collect(level, pos, player, stranded);
        }
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level instanceof ServerLevel
                && level.getBlockEntity(pos) instanceof StrandedItemsBlockEntity stranded) {
            PersistentItemCaches.dropContentsForever(level, pos, stranded);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (random.nextInt(11) == 0) {
            level.addParticle(ParticleTypes.PORTAL,
                    pos.getX() + 0.25 + random.nextDouble() * 0.5,
                    pos.getY() + 0.25 + random.nextDouble() * 0.6,
                    pos.getZ() + 0.25 + random.nextDouble() * 0.5,
                    0.0, 0.018, 0.0);
        }
    }
}
