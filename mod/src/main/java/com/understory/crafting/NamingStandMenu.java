package com.understory.crafting;

import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringUtil;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.inventory.ItemCombinerMenuSlotDefinition;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** S2-03：命名台専用メニュー。vanilla anvil 判定や修理動作を持たず、命名だけを扱う。 */
public class NamingStandMenu extends ItemCombinerMenu {
    private static final net.minecraft.tags.TagKey<net.minecraft.world.item.Item> MOLDER_MATERIALS_TAG = net.minecraft.tags.TagKey.create(
            net.minecraft.core.registries.Registries.ITEM,
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(com.understory.TheUnderstory.MODID, "molder_materials"));

    @Nullable
    private String namingText;

    public NamingStandMenu(int containerId, Inventory inventory) {
        this(containerId, inventory, ContainerLevelAccess.NULL);
    }

    public NamingStandMenu(int containerId, Inventory inventory, ContainerLevelAccess access) {
        super(com.understory.menu.UnderstoryMenus.NAMING_STAND.get(), containerId, inventory, access);
    }

    @Override
    protected ItemCombinerMenuSlotDefinition createInputSlotDefinitions() {
        return ItemCombinerMenuSlotDefinition.create()
                .withSlot(0, 27, 47, NamingStandMenu::isNamableMaterial)
                .withSlot(1, 76, 47, stack -> stack.is(UnderstoryItems.BLANK_NAME_TAG.get()))
                .withResultSlot(2, 134, 47)
                .build();
    }

    @Override
    protected boolean isValidBlock(BlockState state) {
        return state.is(com.understory.block.UnderstoryBlocks.NAMING_STAND.get());
    }

    @Override
    protected boolean mayPickup(Player player, boolean hasItem) {
        return hasItem;
    }

    @Override
    protected void onTake(Player player, ItemStack stack) {
        ItemStack material = this.inputSlots.getItem(0);
        ItemStack smallChoiceSource = material.copy();
        material.shrink(1);
        this.inputSlots.setItem(0, material);
        ItemStack tag = this.inputSlots.getItem(1);
        tag.shrink(1);
        this.inputSlots.setItem(1, tag);
        if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
            com.understory.registry.SalvageRegistryService.register(serverPlayer, stack);
            com.understory.discard.DiscardSiteService.DiscardObjectKind discardKind =
                    com.understory.trashbin.L1TrashBinService.classify(smallChoiceSource);
            if (discardKind == com.understory.discard.DiscardSiteService.DiscardObjectKind.MOLDER_MATERIAL
                    || discardKind == com.understory.discard.DiscardSiteService.DiscardObjectKind.UNCLASSIFIABLE
                    || discardKind == com.understory.discard.DiscardSiteService.DiscardObjectKind.L1_BIN
                    || discardKind == com.understory.discard.DiscardSiteService.DiscardObjectKind.L2_BIN) {
                com.understory.measurement.MeasurementGameplayService.recordSmallChoice(serverPlayer, "named", smallChoiceSource);
            }
            serverPlayer.playNotifySound(com.understory.sound.UnderstorySoundEvents.UI_NAMING_WRITE.get(), net.minecraft.sounds.SoundSource.PLAYERS, 0.75F, 1.0F);
        }
        this.resultSlots.setItem(0, ItemStack.EMPTY);
        this.access.execute((level, pos) -> level.levelEvent(1030, pos, 0));
    }

    @Override
    public void createResult() {
        ItemStack material = this.inputSlots.getItem(0);
        ItemStack tag = this.inputSlots.getItem(1);
        if (!isNamableMaterial(material)
                || !tag.is(UnderstoryItems.BLANK_NAME_TAG.get())
                || namingText == null
                || StringUtil.isBlank(namingText)) {
            this.resultSlots.setItem(0, ItemStack.EMPTY);
            return;
        }
        ItemStack result = material.copy();
        result.setCount(1);
        result.set(DataComponents.CUSTOM_NAME, Component.literal(namingText));
        result.set(UnderstoryDataComponents.NAMED_SALVAGE.get(), true);
        this.resultSlots.setItem(0, result);
        this.broadcastChanges();
    }

    public boolean setItemName(String name) {
        String validated = StringUtil.filterText(name);
        if (validated.length() > 50 || validated.equals(namingText)) {
            return false;
        }
        this.namingText = validated;
        this.createResult();
        return true;
    }

    public int getCost() {
        return 0;
    }

    private static boolean isNamableMaterial(ItemStack stack) {
        return !stack.isEmpty() && stack.is(MOLDER_MATERIALS_TAG);
    }
}
