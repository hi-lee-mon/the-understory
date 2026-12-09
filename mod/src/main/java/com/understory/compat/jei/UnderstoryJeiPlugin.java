package com.understory.compat.jei;

import com.understory.TheUnderstory;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.List;

/** デカいゴミ箱のレシピを、招待状到着まで JEI で隠す。 */
@JeiPlugin
public class UnderstoryJeiPlugin implements IModPlugin {
    private static final ResourceLocation PLUGIN_ID = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "jei_plugin");
    private static final ResourceLocation L2_RECIPE_ID = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "l2_trash_bin");

    private static boolean unlocked;
    private static IJeiRuntime runtime;

    @Override
    public ResourceLocation getPluginUid() {
        return PLUGIN_ID;
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime jeiRuntime) {
        runtime = jeiRuntime;
        applyVisibility();
    }

    @Override
    public void onRuntimeRefreshed() {
        applyVisibility();
    }

    @Override
    public void onRuntimeUnavailable() {
        runtime = null;
    }

    public static void setL2RecipeUnlocked(boolean value) {
        unlocked = value;
        applyVisibility();
    }

    @SuppressWarnings("unchecked")
    private static void applyVisibility() {
        if (runtime == null) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.player.connection == null) {
            return;
        }
        minecraft.player.connection.getRecipeManager().byKey(L2_RECIPE_ID).ifPresent(holder -> {
            if (!(holder.value() instanceof CraftingRecipe)) {
                return;
            }
            RecipeHolder<CraftingRecipe> crafting = (RecipeHolder<CraftingRecipe>) (RecipeHolder<?>) holder;
            if (unlocked) {
                runtime.getRecipeManager().unhideRecipes(RecipeTypes.CRAFTING, List.of(crafting));
            } else {
                runtime.getRecipeManager().hideRecipes(RecipeTypes.CRAFTING, List.of(crafting));
            }
        });
    }
}
