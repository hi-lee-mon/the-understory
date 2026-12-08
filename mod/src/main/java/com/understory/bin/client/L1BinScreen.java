package com.understory.bin.client;

import com.understory.bin.L1BinMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

/** VS-15 の最小 UI——装飾テクスチャではなく、投入口と返礼ポストの役割が分かることを優先する。 */
public class L1BinScreen extends AbstractContainerScreen<L1BinMenu> {
    private static final int PANEL = 0xC6171D22;
    private static final int BORDER = 0xFF6B4F2E;
    private static final int SLOT_DARK = 0xFF0B0E12;
    private static final int SLOT_LIGHT = 0xFF8A7350;
    private static final int INPUT_ACCENT = 0xFF6B8E4E;
    private static final int POST_ACCENT = 0xFF4E7E8E;

    public L1BinScreen(L1BinMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        imageWidth = 176;
        imageHeight = 166;
        inventoryLabelY = 72;
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        graphics.fill(x - 2, y - 2, x + imageWidth + 2, y + imageHeight + 2, BORDER);
        graphics.fill(x, y, x + imageWidth, y + imageHeight, PANEL);
        drawSection(graphics, x + 6, y + 16, 164, 22, INPUT_ACCENT);
        drawSection(graphics, x + 6, y + 45, 164, 22, POST_ACCENT);
    }

    private void drawSection(GuiGraphics graphics, int x, int y, int width, int height, int accent) {
        graphics.fill(x, y, x + width, y + height, SLOT_LIGHT);
        graphics.fill(x + 1, y + 1, x + width - 1, y + height - 1, SLOT_DARK);
        graphics.fill(x + 1, y + 1, x + 4, y + height - 1, accent);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, titleLabelX, titleLabelY, 0xE8D8B0, false);
        graphics.drawString(font, Component.translatable("container.understory.l1_bin.input"), 102, 6, 0xB9D69A, false);
        graphics.drawString(font, Component.translatable("container.understory.l1_bin.post"), 8, 36, 0x9AC5D6, false);
        graphics.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, 0xC8C8C8, false);
    }
}
