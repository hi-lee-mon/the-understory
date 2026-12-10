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

    /** VS-19：プレイヤーごとに1体だけ随伴するノミ。 */
    public static final Supplier<EntityType<com.understory.nomi.NomiEntity>> NOMI = ENTITIES.register("nomi",
            () -> EntityType.Builder.<com.understory.nomi.NomiEntity>of(com.understory.nomi.NomiEntity::new, MobCategory.CREATURE)
                    .sized(0.45F, 0.55F)
                    .clientTrackingRange(10)
                    .updateInterval(2)
                    .build("nomi"));

    /** VS-19：LivingEntity属性は実体登録と対で必要。生死ルールは持たせず、追従移動だけに使う。 */
    public static void registerAttributes(net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent event) {
        event.put(NOMI.get(), com.understory.nomi.NomiEntity.createAttributes().build());
    }

    private UnderstoryEntities() {
    }
}
