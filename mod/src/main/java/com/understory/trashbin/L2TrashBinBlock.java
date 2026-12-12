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
        if (state.getValue(HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER) {
            return null;
        }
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
            net.minecraft.world.InteractionHand hand,
            BlockHitResult hitResult) {
        if (level.isClientSide) {
            return ItemInteractionResult.SUCCESS;
        }
        BlockPos basePos = basePos(state, pos);
        if (!(player instanceof ServerPlayer serverPlayer)
                || !(level.getBlockEntity(basePos) instanceof L2TrashBinBlockEntity bin)
                || stack.isEmpty()) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        L1TrashBinService.DiscardResult result = L1TrashBinService.discard(serverPlayer, bin, stack.copy());
        if (result.acceptedCount() <= 0) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        stack.shrink(result.acceptedCount());
        level.playSound(null, basePos, com.understory.sound.UnderstorySoundEvents.WORLD_BIN_INSERT.get(), SoundSource.BLOCKS, 0.65F, 0.9F + level.random.nextFloat() * 0.1F);
        return ItemInteractionResult.CONSUME;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        tryEnter(level, basePos(state, pos), player);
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
