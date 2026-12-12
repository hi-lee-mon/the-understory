package com.understory.client.screens;

import com.understory.menu.SalvageForgeMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.ItemCombinerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;

/** S2-05：拾得鍛錬台の画面。docs/18 の頁・綴じ目・欠けた形へ寄せた専用テクスチャを使う。 */
public class SalvageForgeScreen extends ItemCombinerScreen<SalvageForgeMenu> {
    private static final ResourceLocation ERROR_SPRITE = ResourceLocation.withDefaultNamespace("container/smithing/error");

    public SalvageForgeScreen(SalvageForgeMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, ResourceLocation.fromNamespaceAndPath(com.understory.TheUnderstory.MODID, "textures/gui/container/salvage_forge.png"));
        this.titleLabelX = 44;
        this.titleLabelY = 15;
    }

    @Override
    protected void renderErrorIcon(GuiGraphics graphics, int x, int y) {
        if ((this.menu.getSlot(0).hasItem() || this.menu.getSlot(1).hasItem() || this.menu.getSlot(2).hasItem())
                && !this.menu.getSlot(3).hasItem()) {
            graphics.blitSprite(ERROR_SPRITE, x + 65, y + 46, 28, 21);
        }
    }
}
