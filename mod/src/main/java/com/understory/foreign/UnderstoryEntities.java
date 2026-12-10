package com.understory.foreign;

import com.understory.TheUnderstory;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

/** H-06/VS-16：エンティティ登録 */
public final class UnderstoryEntities {
    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, TheUnderstory.MODID);

    /** 追跡範囲・更新間隔はバニラ block_display と同値 */
    public static final Supplier<EntityType<ForeignBlockDisplay>> FOREIGN_BLOCK_DISPLAY = ENTITIES.register("foreign_block_display",
            () -> EntityType.Builder.<ForeignBlockDisplay>of(ForeignBlockDisplay::new, MobCategory.MISC)
                    .sized(0.0F, 0.0F)
                    .clientTrackingRange(10)
                    .updateInterval(1)
                    .build("foreign_block_display"));

    /** VS-16：拾得物の永続表示実体。ItemDisplay系なのでホッパー・自然消滅・合併の対象外。 */
    public static final Supplier<EntityType<com.understory.salvage.SalvageObjectEntity>> SALVAGE_OBJECT = ENTITIES.register("salvage_object",
            () -> EntityType.Builder.<com.understory.salvage.SalvageObjectEntity>of(com.understory.salvage.SalvageObjectEntity::new, MobCategory.MISC)
                    .sized(0.65F, 0.65F)
                    .clientTrackingRange(10)
                    .updateInterval(2)
                    .build("salvage_object"));

    private UnderstoryEntities() {
    }
}
