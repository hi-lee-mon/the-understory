package com.understory.foreign;

import com.understory.TheUnderstory;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

/** H-06：エンティティ登録 */
public final class UnderstoryEntities {
    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, TheUnderstory.MODID);

    /** 追跡範囲・更新間隔はバニラ block_display と同値 */
    public static final Supplier<EntityType<ForeignBlockDisplay>> FOREIGN_BLOCK_DISPLAY = ENTITIES.register("foreign_block_display",
            () -> EntityType.Builder.<ForeignBlockDisplay>of(ForeignBlockDisplay::new, MobCategory.MISC)
                    .sized(0.0F, 0.0F)
                    .clientTrackingRange(10)
                    .updateInterval(1)
                    .build("foreign_block_display"));

    private UnderstoryEntities() {
    }
}
