package com.understory.death;

import com.understory.block.UnderstoryBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import javax.annotation.Nullable;

/** VS-04：死亡地点に残る没腐遺留物。右クリックで中身を拾い直す。 */
public class MolderRemainsBlock extends Block implements EntityBlock {
    public MolderRemainsBlock(Properties properties) {
        super(properties);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MolderRemainsBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            collect((ServerLevel) level, pos, serverPlayer);
        }
        return InteractionResult.CONSUME;
    }

    /** インベントリへ入る分だけ返し、入らない分は遺留物へ残す。空になれば遺留物自体を消す。 */
    public static void collect(ServerLevel level, BlockPos pos, ServerPlayer player) {
        if (!(level.getBlockEntity(pos) instanceof MolderRemainsBlockEntity remains)) {
            return;
        }
        for (int slot = 0; slot < remains.getContainerSize(); slot++) {
            ItemStack stored = remains.getItem(slot);
            if (stored.isEmpty()) {
                continue;
            }
            int before = stored.getCount();
            ItemStack moving = stored.copy();
            player.getInventory().add(moving);
            if (moving.isEmpty()) {
                remains.setItem(slot, ItemStack.EMPTY);
            } else if (moving.getCount() != before) {
                remains.setItem(slot, moving);
            }
        }
        if (remains.isEmpty()) {
            level.removeBlock(pos, false);
        }
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level instanceof ServerLevel serverLevel
                && level.getBlockEntity(pos) instanceof MolderRemainsBlockEntity remains) {
            for (int slot = 0; slot < remains.getContainerSize(); slot++) {
                ItemStack stack = remains.getItem(slot);
                if (!stack.isEmpty()) {
                    ItemEntity entity = new ItemEntity(serverLevel, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, stack.copy());
                    entity.setUnlimitedLifetime();
                    serverLevel.addFreshEntity(entity);
                }
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (random.nextInt(7) == 0) {
            level.addParticle(ParticleTypes.REVERSE_PORTAL,
                    pos.getX() + 0.2 + random.nextDouble() * 0.6,
                    pos.getY() + 0.2 + random.nextDouble() * 0.9,
                    pos.getZ() + 0.2 + random.nextDouble() * 0.6,
                    0.0, 0.025, 0.0);
        }
    }

    public static boolean isRemains(BlockState state) {
        return state.is(UnderstoryBlocks.MOLDER_REMAINS.get());
    }
}
