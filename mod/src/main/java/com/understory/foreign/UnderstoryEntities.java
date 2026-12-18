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

    /** VS-21：淀みの窪地に固定される没腐の塊。 */
    public static final Supplier<EntityType<com.understory.encounter.MolderMassEntity>> MOLDER_MASS = ENTITIES.register("molder_mass",
            () -> EntityType.Builder.<com.understory.encounter.MolderMassEntity>of(com.understory.encounter.MolderMassEntity::new, MobCategory.MONSTER)
                    .sized(1.35F, 0.75F)
                    .clientTrackingRange(10)
                    .updateInterval(2)
                    .build("molder_mass"));

    /** VS-24：月光で弱る待ちぼうけの獣。 */
    public static final Supplier<EntityType<com.understory.moonlight.WaitingBeastEntity>> WAITING_BEAST = ENTITIES.register("waiting_beast",
            () -> EntityType.Builder.<com.understory.moonlight.WaitingBeastEntity>of(com.understory.moonlight.WaitingBeastEntity::new, MobCategory.CREATURE)
                    .sized(0.7F, 0.9F)
                    .clientTrackingRange(10)
                    .updateInterval(2)
                    .build("waiting_beast"));

    /** VS-25：摘み取りの丘で月齢を読ませる月欠狼。 */
    public static final Supplier<EntityType<com.understory.encounter.MoonWolfEntity>> MOON_WOLF = ENTITIES.register("moon_wolf",
            () -> EntityType.Builder.<com.understory.encounter.MoonWolfEntity>of(com.understory.encounter.MoonWolfEntity::new, MobCategory.MONSTER)
                    .sized(1.15F, 1.45F)
                    .clientTrackingRange(10)
                    .updateInterval(2)
                    .build("moon_wolf"));

    /** C2-04：静止し、30tickの開封へ繋がる封のある手紙。 */
    public static final Supplier<EntityType<com.understory.letter.SealedLetterEntity>> SEALED_LETTER = ENTITIES.register("sealed_letter",
            () -> EntityType.Builder.<com.understory.letter.SealedLetterEntity>of(com.understory.letter.SealedLetterEntity::new, MobCategory.MISC)
                    .sized(0.55F, 0.18F)
                    .clientTrackingRange(10)
                    .updateInterval(2)
                    .build("sealed_letter"));

    /** C2-04/N-MOB-003：飛んでいる間だけ敵性を持つ読まれなかった文字。 */
    public static final Supplier<EntityType<com.understory.letter.UnreadCharacterEntity>> UNREAD_CHARACTER = ENTITIES.register("unread_character",
            () -> EntityType.Builder.<com.understory.letter.UnreadCharacterEntity>of(com.understory.letter.UnreadCharacterEntity::new, MobCategory.MONSTER)
                    .sized(0.48F, 0.48F)
                    .clientTrackingRange(10)
                    .updateInterval(2)
                    .build("unread_character"));

    /** LivingEntity属性は実体登録と対で必要。 */
    public static void registerAttributes(net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent event) {
        event.put(NOMI.get(), com.understory.nomi.NomiEntity.createAttributes().build());
        event.put(MOLDER_MASS.get(), com.understory.encounter.MolderMassEntity.createAttributes().build());
        event.put(WAITING_BEAST.get(), com.understory.moonlight.WaitingBeastEntity.createAttributes().build());
        event.put(MOON_WOLF.get(), com.understory.encounter.MoonWolfEntity.createAttributes().build());
        event.put(UNREAD_CHARACTER.get(), com.understory.letter.UnreadCharacterEntity.createAttributes().build());
    }

    private UnderstoryEntities() {
    }
}
