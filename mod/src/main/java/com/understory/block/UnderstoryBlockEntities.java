package com.understory.block;

import com.understory.TheUnderstory;
import com.understory.trashbin.L1TrashBinBlockEntity;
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

    private UnderstoryBlockEntities() {
    }
}
