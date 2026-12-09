package com.understory.block;

import com.understory.TheUnderstory;
import com.understory.death.MolderRemainsBlockEntity;
import com.understory.trashbin.L1TrashBinBlockEntity;
import com.understory.trashbin.L2TrashBinBlockEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

/** MOD 内ブロックエンティティの登録。 */
public final class UnderstoryBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, TheUnderstory.MODID);

    public static final Supplier<BlockEntityType<L1TrashBinBlockEntity>> L1_TRASH_BIN = BLOCK_ENTITIES.register(
            "l1_trash_bin",
            () -> BlockEntityType.Builder.of(L1TrashBinBlockEntity::new, UnderstoryBlocks.L1_TRASH_BIN.get()).build(null));

    public static final Supplier<BlockEntityType<L2TrashBinBlockEntity>> L2_TRASH_BIN = BLOCK_ENTITIES.register(
            "l2_trash_bin",
            () -> BlockEntityType.Builder.of(L2TrashBinBlockEntity::new, UnderstoryBlocks.L2_TRASH_BIN.get()).build(null));

    public static final Supplier<BlockEntityType<MolderRemainsBlockEntity>> MOLDER_REMAINS = BLOCK_ENTITIES.register(
            "molder_remains",
            () -> BlockEntityType.Builder.of(MolderRemainsBlockEntity::new, UnderstoryBlocks.MOLDER_REMAINS.get()).build(null));

    public static final Supplier<BlockEntityType<com.understory.transfer.StrandedItemsBlockEntity>> STRANDED_ITEMS = BLOCK_ENTITIES.register(
            "stranded_items",
            () -> BlockEntityType.Builder.of(com.understory.transfer.StrandedItemsBlockEntity::new, UnderstoryBlocks.STRANDED_ITEMS.get()).build(null));

    private UnderstoryBlockEntities() {
    }
}
