package com.understory.menu;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.inventory.ItemCombinerMenuSlotDefinition;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.SmithingRecipe;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.OptionalInt;

/** S2-03：拾得鍛錬台。バニラ smithing の操作体系へ、カスタム台ブロックの正当性だけを接続する。 */
public class SalvageForgeMenu extends ItemCombinerMenu {
    private final Level level;
    private RecipeHolder<com.understory.crafting.SalvageForgeRecipe> selectedRecipe;
    private final List<RecipeHolder<com.understory.crafting.SalvageForgeRecipe>> recipes;

    public SalvageForgeMenu(int containerId, Inventory playerInventory) {
        this(containerId, playerInventory, ContainerLevelAccess.NULL);
    }

    public SalvageForgeMenu(int containerId, Inventory playerInventory, ContainerLevelAccess access) {
        super(UnderstoryMenus.SALVAGE_FORGE.get(), containerId, playerInventory, access);
        this.level = playerInventory.player.level();
        this.recipes = this.level.getRecipeManager().getAllRecipesFor(com.understory.crafting.UnderstoryRecipes.SALVAGE_SMITHING_TYPE.get());
    }

    @Override
    protected ItemCombinerMenuSlotDefinition createInputSlotDefinitions() {
        return ItemCombinerMenuSlotDefinition.create()
                .withSlot(0, 8, 48, stack -> this.recipes.stream().anyMatch(recipe -> recipe.value().isTemplateIngredient(stack)))
                .withSlot(1, 26, 48, stack -> this.recipes.stream().anyMatch(recipe -> recipe.value().isBaseIngredient(stack)))
                .withSlot(2, 44, 48, stack -> this.recipes.stream().anyMatch(recipe -> recipe.value().isAdditionIngredient(stack)))
                .withResultSlot(3, 98, 48)
                .build();
    }

    @Override
    protected boolean isValidBlock(BlockState state) {
        return state.is(com.understory.block.UnderstoryBlocks.SALVAGE_FORGE.get());
    }

    @Override
    protected boolean mayPickup(Player player, boolean hasItem) {
        return this.selectedRecipe != null && this.selectedRecipe.value().matches(this.createRecipeInput(), this.level);
    }

    @Override
    protected void onTake(Player player, ItemStack stack) {
        stack.onCraftedBy(player.level(), player, stack.getCount());
        this.resultSlots.awardUsedRecipes(player, this.getRelevantItems());
        shrinkStackInSlot(0);
        shrinkStackInSlot(1);
        shrinkStackInSlot(2);
        if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
            serverPlayer.playNotifySound(com.understory.sound.UnderstorySoundEvents.WORLD_REFORGE_PICKUP.get(),
                    net.minecraft.sounds.SoundSource.PLAYERS, 0.7F, 1.0F);
        }
        this.access.execute((level, pos) -> level.levelEvent(1044, pos, 0));
    }

    private List<ItemStack> getRelevantItems() {
        return List.of(this.inputSlots.getItem(0), this.inputSlots.getItem(1), this.inputSlots.getItem(2));
    }

    private SmithingRecipeInput createRecipeInput() {
        return new SmithingRecipeInput(this.inputSlots.getItem(0), this.inputSlots.getItem(1), this.inputSlots.getItem(2));
    }

    private void shrinkStackInSlot(int slot) {
        ItemStack stack = this.inputSlots.getItem(slot);
        if (!stack.isEmpty()) {
            stack.shrink(1);
            this.inputSlots.setItem(slot, stack);
        }
    }

    @Override
    public void createResult() {
        SmithingRecipeInput input = this.createRecipeInput();
        List<RecipeHolder<com.understory.crafting.SalvageForgeRecipe>> matches = this.level.getRecipeManager().getRecipesFor(
                com.understory.crafting.UnderstoryRecipes.SALVAGE_SMITHING_TYPE.get(), input, this.level);
        if (matches.isEmpty()) {
            this.resultSlots.setItem(0, ItemStack.EMPTY);
            this.selectedRecipe = null;
            return;
        }
        RecipeHolder<com.understory.crafting.SalvageForgeRecipe> recipe = matches.getFirst();
        ItemStack result = recipe.value().assemble(input, this.level.registryAccess());
        if (result.isItemEnabled(this.level.enabledFeatures())) {
            this.selectedRecipe = recipe;
            result.remove(com.understory.item.UnderstoryDataComponents.SALVAGE_OBJECT.get());
            result.remove(com.understory.item.UnderstoryDataComponents.ORIGIN.get());
            result.remove(com.understory.item.UnderstoryDataComponents.ORIGIN_DELIVERY_STATE.get());
            this.resultSlots.setRecipeUsed(recipe);
            this.resultSlots.setItem(0, result);
        }
    }

    @Override
    public int getSlotToQuickMoveTo(ItemStack stack) {
        return this.findSlotToQuickMoveTo(stack).orElse(0);
    }

    private OptionalInt findSlotToQuickMoveTo(ItemStack stack) {
        return this.recipes.stream()
                .flatMapToInt(recipe -> findSlotsMatchingIngredient(recipe.value(), stack))
                .filter(slot -> !this.getSlot(slot).hasItem())
                .findFirst();
    }

    private static java.util.stream.IntStream findSlotsMatchingIngredient(SmithingRecipe recipe, ItemStack stack) {
        java.util.stream.IntStream.Builder matches = java.util.stream.IntStream.builder();
        if (recipe.isTemplateIngredient(stack)) {
            matches.add(0);
        }
        if (recipe.isBaseIngredient(stack)) {
            matches.add(1);
        }
        if (recipe.isAdditionIngredient(stack)) {
            matches.add(2);
        }
        return matches.build();
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack stack, net.minecraft.world.inventory.Slot slot) {
        return slot.container != this.resultSlots && super.canTakeItemForPickAll(stack, slot);
    }

    @Override
    public boolean canMoveIntoInputSlots(ItemStack stack) {
        return this.findSlotToQuickMoveTo(stack).isPresent();
    }
}
