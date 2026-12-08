package com.understory.bin;

import com.understory.TheUnderstory;
import com.understory.block.UnderstoryBlocks;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

/** MOD 内 BlockEntity の登録。 */
public final class UnderstoryBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, TheUnderstory.MODID);

    public static final Supplier<BlockEntityType<L1BinBlockEntity>> L1_BIN = BLOCK_ENTITIES.register(
            "l1_bin",
            () -> BlockEntityType.Builder.of(L1BinBlockEntity::new, UnderstoryBlocks.L1_BIN.get()).build(null));

    private UnderstoryBlockEntities() {
    }
}
