package com.understory.crafting;

import com.understory.TheUnderstory;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

/** S2-03：拾得鍛錬台専用レシピ系統。通常のsmithing typeへ混ぜない。 */
public final class UnderstoryRecipes {
    public static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS = DeferredRegister.create(Registries.RECIPE_SERIALIZER, TheUnderstory.MODID);
    public static final DeferredRegister<RecipeType<?>> TYPES = DeferredRegister.create(Registries.RECIPE_TYPE, TheUnderstory.MODID);

    public static final Supplier<RecipeSerializer<SalvageForgeRecipe>> SALVAGE_SMITHING_TRANSFORM_SERIALIZER = SERIALIZERS.register(
            "salvage_smithing_transform", SalvageForgeRecipe.Serializer::new);

    public static final Supplier<RecipeType<SalvageForgeRecipe>> SALVAGE_SMITHING_TYPE = TYPES.register(
            "salvage_smithing",
            () -> new RecipeType<>() {
                @Override
                public String toString() {
                    return "understory:salvage_smithing";
                }
            });

    private UnderstoryRecipes() {
    }
}
