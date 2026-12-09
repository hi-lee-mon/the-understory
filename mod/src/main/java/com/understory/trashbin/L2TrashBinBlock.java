package com.understory.trashbin;

import com.understory.transfer.TransferService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.NeoForge;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * VS-02：デカいゴミ箱。
 * スプリント1では接触進入の簡易発火。見た目は人サイズ、当たり判定は空にして中へ入れる。
 */
public class L2TrashBinBlock extends Block implements EntityBlock {
    private static final VoxelShape OUTLINE = Shapes.create(0.0, 0.0, 0.0, 1.0, 2.0, 1.0);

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
        }
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return OUTLINE;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.empty();
    }

    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        tryEnter(level, pos, entity);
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
        UUID owner = player.getUUID();
        if (level.getBlockEntity(pos) instanceof L2TrashBinBlockEntity bin) {
            owner = bin.ownerUuid().orElse(player.getUUID());
        }
        var mouthId = TransferService.enterBin(player, owner, pos, player.getServer());
        NeoForge.EVENT_BUS.post(new BinEntryEvent(player, owner, pos, mouthId));
    }
}
