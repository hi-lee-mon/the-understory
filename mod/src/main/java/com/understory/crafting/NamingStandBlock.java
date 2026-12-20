package com.understory.crafting;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** S2-03：白紙の名札へ没素材の名を預ける命名台。 */
public class NamingStandBlock extends Block {
    private static final Component TITLE = Component.translatable("container.understory.naming_stand");
    private static final VoxelShape COLLISION_SHAPE = Shapes.or(
            Block.box(2.0D, 0.0D, 2.0D, 14.0D, 3.0D, 14.0D),
            Block.box(1.0D, 3.0D, 1.0D, 15.0D, 6.0D, 15.0D));
    private static final VoxelShape OUTLINE_SHAPE = Shapes.or(
            COLLISION_SHAPE,
            Block.box(3.0D, 6.0D, 5.0D, 13.0D, 7.0D, 12.0D),
            Block.box(7.0D, 6.0D, 4.0D, 9.0D, 8.0D, 13.0D),
            Block.box(10.0D, 7.0D, 4.0D, 13.0D, 11.0D, 6.0D),
            Block.box(1.0D, 6.0D, 1.0D, 3.0D, 8.0D, 2.0D));

    public NamingStandBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return OUTLINE_SHAPE;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return COLLISION_SHAPE;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        player.openMenu(getMenuProvider(state, level, pos));
        return InteractionResult.CONSUME;
    }

    @Override
    protected MenuProvider getMenuProvider(BlockState state, Level level, BlockPos pos) {
        return new SimpleMenuProvider(
                (containerId, inventory, player) -> new NamingStandMenu(containerId, inventory, ContainerLevelAccess.create(level, pos)),
                TITLE);
    }
}
