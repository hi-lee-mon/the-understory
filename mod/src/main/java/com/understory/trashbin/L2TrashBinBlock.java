package com.understory.trashbin;

import com.understory.transfer.TransferService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.NeoForge;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * VS-02：デカいゴミ箱。
 * スプリント1では接触進入の簡易発火。見た目は人サイズ、当たり判定は空にして中へ入れる。
 */
public class L2TrashBinBlock extends PassageBlock implements EntityBlock {
    public L2TrashBinBlock(Properties properties) {
        super(properties);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new L2TrashBinBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        if (placer instanceof Player player && level.getBlockEntity(pos) instanceof L2TrashBinBlockEntity bin) {
            bin.setOwner(player.getUUID(), player.getGameProfile().getName());
            bin.setNamedDevice(stack.has(net.minecraft.core.component.DataComponents.CUSTOM_NAME));
        }
    }

    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        tryEnter(level, pos, entity);
    }


    @Override
    protected ItemInteractionResult useItemOn(
            ItemStack stack,
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            net.minecraft.world.InteractionHand hand,
            BlockHitResult hitResult) {
        if (level.isClientSide) {
            return ItemInteractionResult.SUCCESS;
        }
        if (!(player instanceof ServerPlayer serverPlayer)
                || !(level.getBlockEntity(pos) instanceof L2TrashBinBlockEntity bin)
                || stack.isEmpty()) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        L1TrashBinService.DiscardResult result = L1TrashBinService.discard(serverPlayer, bin, stack.copy());
        if (result.acceptedCount() <= 0) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        stack.shrink(result.acceptedCount());
        level.playSound(null, pos, SoundEvents.BARREL_CLOSE, SoundSource.BLOCKS, 0.55F, 0.8F + level.random.nextFloat() * 0.2F);
        return ItemInteractionResult.CONSUME;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        tryEnter(level, pos, player);
        return InteractionResult.CONSUME;
    }

    private static void tryEnter(Level level, BlockPos pos, Entity entity) {
        if (level.isClientSide
                || !level.dimension().equals(Level.OVERWORLD)
                || !(entity instanceof ServerPlayer player)) {
            return;
        }
        if (!(level.getBlockEntity(pos) instanceof L2TrashBinBlockEntity bin) || bin.ownerUuid().isEmpty()) {
            return;
        }
        UUID owner = bin.ownerUuid().orElseThrow();
        var mouthId = TransferService.enterBin(player, owner, pos, player.getServer());
        NeoForge.EVENT_BUS.post(new BinEntryEvent(player, owner, pos, mouthId));
    }
}
