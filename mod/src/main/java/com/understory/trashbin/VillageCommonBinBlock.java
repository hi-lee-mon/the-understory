package com.understory.trashbin;

import com.understory.item.UnderstoryItems;
import com.understory.transfer.TransferService;
import com.understory.village.VillageCommonDiscardService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/** VS-03：村の共同箱。個別の口が不通でも残る公共の帰還経路で、村の共同の捨て場への投入口でもある。 */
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
    protected ItemInteractionResult useItemOn(
            ItemStack stack,
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            BlockHitResult hitResult) {
        if (level.isClientSide) {
            return ItemInteractionResult.SUCCESS;
        }
        BlockPos basePos = basePos(state, pos);
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (stack.is(UnderstoryItems.INVITATION_CARD.get())) {
            serverPlayer.sendSystemMessage(Component.literal("それは共同箱へは預けられない。"));
            return ItemInteractionResult.CONSUME;
        }
        VillageCommonDiscardService.CommonDiscardResult result = VillageCommonDiscardService.discard(serverPlayer, basePos, stack.copy());
        if (result.acceptedCount() <= 0) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        stack.shrink(result.acceptedCount());
        level.playSound(null, basePos, com.understory.sound.UnderstorySoundEvents.WORLD_BIN_INSERT.get(),
                SoundSource.BLOCKS, 0.65F, 0.9F + level.random.nextFloat() * 0.1F);
        return ItemInteractionResult.CONSUME;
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
