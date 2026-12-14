package com.understory.trashbin;

import com.understory.TheUnderstory;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import javax.annotation.Nullable;

/**
 * VS-15：L1 ゴミ箱。
 * 手に物を持って使うと投入・消費し、素手で使うとポスト（届きもの）を開く。
 */
public class L1TrashBinBlock extends Block implements EntityBlock {
    public L1TrashBinBlock(Properties properties) {
        super(properties);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new L1TrashBinBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        if (placer instanceof Player player && level.getBlockEntity(pos) instanceof L1TrashBinBlockEntity bin) {
            bin.setOwner(player.getUUID(), player.getGameProfile().getName());
            bin.setNamedDevice(stack.has(net.minecraft.core.component.DataComponents.CUSTOM_NAME));
            if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
                InvitationRewardService.tryDeliverPending(serverPlayer, bin);
            }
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
        if (!(player instanceof ServerPlayer serverPlayer)
                || !(level.getBlockEntity(pos) instanceof L1TrashBinBlockEntity bin)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }

        L1TrashBinService.DiscardResult result = L1TrashBinService.discard(serverPlayer, bin, stack.copy());
        if (result.acceptedCount() <= 0) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        stack.shrink(result.acceptedCount());
        level.playSound(null, pos, com.understory.sound.UnderstorySoundEvents.WORLD_BIN_INSERT.get(), SoundSource.BLOCKS, 0.65F, 0.9F + level.random.nextFloat() * 0.1F);
        TheUnderstory.LOGGER.debug("[VS-15] L1投入: player={} item={} count={} class={} primary={} fallbackPending={} site={}",
                serverPlayer.getGameProfile().getName(),
                result.itemId(),
                result.acceptedCount(),
                result.kind(),
                result.primaryInvitationTriggered(),
                result.fallbackInvitationPending(),
                result.siteGenerationLinked());
        return ItemInteractionResult.CONSUME;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (player instanceof ServerPlayer serverPlayer
                && level.getBlockEntity(pos) instanceof L1TrashBinBlockEntity bin) {
            if (!L1TrashBinService.canOpenPost(serverPlayer, bin)) {
                serverPlayer.sendSystemMessage(Component.translatable("message.understory.l1_trash_bin.not_for_you", bin.ownerName()));
                return InteractionResult.CONSUME;
            }
            L1TrashBinService.onOpened(serverPlayer, bin);
            com.understory.measurement.MeasurementGameplayService.recordInvitationPostOpened(serverPlayer, bin);
            level.playSound(null, pos, com.understory.sound.UnderstorySoundEvents.WORLD_BIN_LID.get(), SoundSource.BLOCKS, 0.55F, 0.95F + level.random.nextFloat() * 0.1F);
            serverPlayer.openMenu(bin);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock())
                && level instanceof ServerLevel serverLevel
                && level.getBlockEntity(pos) instanceof L1TrashBinBlockEntity bin) {
            L1TrashBinService.transferPostContentsToCountry(serverLevel, bin);
        }
        // 所有者不明・次元未登録など転送できなかった残りだけを失わないよう落とす。
        // 正常系では transferPostContentsToCountry がスロットを空にするため現実側へは出ない。
        Containers.dropContentsOnDestroy(state, newState, level, pos);
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
