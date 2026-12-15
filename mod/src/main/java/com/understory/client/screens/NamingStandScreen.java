package com.understory.client.screens;

import com.understory.client.UnderstoryUiTokens;
import com.understory.crafting.NamingStandMenu;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.client.gui.screens.inventory.ItemCombinerScreen;

/** S2-05：命名台の入力欄。メニュー本体は命名台専用で、見た目も頁と綴じ目の専用UIへ寄せる。 */
public class NamingStandScreen extends ItemCombinerScreen<NamingStandMenu> {
    private static final ResourceLocation TEXT_FIELD_SPRITE = ResourceLocation.withDefaultNamespace("container/anvil/text_field");
    private static final ResourceLocation TEXT_FIELD_DISABLED_SPRITE = ResourceLocation.withDefaultNamespace("container/anvil/text_field_disabled");
    private static final ResourceLocation ERROR_SPRITE = ResourceLocation.withDefaultNamespace("container/anvil/error");
    private static final ResourceLocation ANVIL_LOCATION = ResourceLocation.fromNamespaceAndPath(com.understory.TheUnderstory.MODID, "textures/gui/container/naming_stand.png");
    private static final int CANDIDATE_PANEL_WIDTH = 90;
    private static final int CANDIDATE_PANEL_GAP = 6;
    private EditBox name;
    private final Player player;
    private int candidatePanelX;
    private final java.util.List<Button> candidateButtons = new java.util.ArrayList<>();
    private Button selfWriteButton;

    public NamingStandScreen(NamingStandMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, ANVIL_LOCATION);
        this.player = inventory.player;
        this.titleLabelX = 60;
    }

    @Override
    protected void subInit() {
        int i = (this.width - this.imageWidth) / 2;
        int j = (this.height - this.imageHeight) / 2;
        this.name = new EditBox(this.font, i + 62, j + 24, 103, 12, Component.translatable("container.repair"));
        this.name.setCanLoseFocus(false);
        this.name.setTextColor(-1);
        this.name.setTextColorUneditable(-1);
        this.name.setBordered(false);
        this.name.setMaxLength(50);
        this.name.setResponder(this::onNameChanged);
        this.name.setValue("");
        this.addWidget(this.name);
        this.name.setEditable(this.menu.getSlot(0).hasItem());

        int panelX = Math.max(4, i - CANDIDATE_PANEL_WIDTH - CANDIDATE_PANEL_GAP);
        int panelY = j + 68;
        this.candidatePanelX = panelX;
        this.candidateButtons.clear();
        for (int index = 0; index < 4; index++) {
            Button button = Button.builder(Component.empty(), pressed -> this.selectCandidate(pressed.getMessage().getString()))
                    .bounds(panelX, panelY + index * 18, CANDIDATE_PANEL_WIDTH, 16)
                    .build();
            this.candidateButtons.add(this.addRenderableWidget(button));
        }
        this.selfWriteButton = this.addRenderableWidget(Button.builder(
                        Component.literal(com.understory.crafting.NamingCandidates.SELF_WRITE),
                        pressed -> this.focusFreeText())
                .bounds(panelX, panelY + 4 * 18, CANDIDATE_PANEL_WIDTH, 16)
                .build());
        updateCandidateButtons();
    }

    @Override
    protected void setInitialFocus() {
        this.setInitialFocus(this.name);
    }

    @Override
    public void resize(Minecraft minecraft, int width, int height) {
        String value = this.name.getValue();
        this.init(minecraft, width, height);
        this.name.setValue(value);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 256) {
            this.minecraft.player.closeContainer();
        }
        return !this.name.keyPressed(keyCode, scanCode, modifiers) && !this.name.canConsumeInput()
                ? super.keyPressed(keyCode, scanCode, modifiers)
                : true;
    }

    private void selectCandidate(String candidate) {
        if (!this.menu.getSlot(0).hasItem() || candidate.isEmpty()) {
            return;
        }
        this.name.setValue(candidate);
        focusFreeText();
    }

    private void focusFreeText() {
        this.name.setFocused(true);
        this.setFocused(this.name);
    }

    private void updateCandidateButtons() {
        java.util.List<String> candidates = com.understory.crafting.NamingCandidates.forMaterial(this.menu.getSlot(0).getItem());
        boolean enabled = this.menu.getSlot(0).hasItem();
        for (int index = 0; index < this.candidateButtons.size(); index++) {
            Button button = this.candidateButtons.get(index);
            button.setMessage(Component.literal(candidates.get(index)));
            button.active = enabled;
        }
        if (this.selfWriteButton != null) {
            this.selfWriteButton.active = enabled;
        }
    }

    private void onNameChanged(String value) {
        Slot slot = this.menu.getSlot(0);
        if (slot.hasItem()) {
            String sent = value;
            if (!slot.getItem().has(DataComponents.CUSTOM_NAME) && value.equals(slot.getItem().getHoverName().getString())) {
                sent = "";
            }
            if (this.menu.setItemName(sent)) {
                net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                        new com.understory.network.RenameNamingStandPayload(sent));
            }
        }
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        super.renderLabels(graphics, mouseX, mouseY);
        int candidatePanelRelativeX = this.candidatePanelX - this.leftPos;
        graphics.drawString(this.font, "名を選んでやる。", candidatePanelRelativeX, 2, 14606046, false);
        graphics.drawString(this.font, "——", candidatePanelRelativeX, 12, 14606046, false);
        graphics.drawString(this.font, "名を持たないものに、", candidatePanelRelativeX, 22, 14606046, false);
        graphics.drawString(this.font, "名を与える。", candidatePanelRelativeX, 32, 14606046, false);
        graphics.drawString(this.font, "この素材には、", candidatePanelRelativeX, 44, 8453920, false);
        graphics.drawString(this.font, "こんな名が似合う。", candidatePanelRelativeX, 54, 8453920, false);
        int cost = this.menu.getCost();
        if (cost > 0) {
            int color = 8453920;
            Component component = null;
            if (this.menu.getSlot(2).hasItem()) {
                component = Component.translatable("container.repair.cost", cost);
                if (!this.menu.getSlot(2).mayPickup(this.player)) {
                    color = 16736352;
                }
            }
            if (component != null) {
                int x = this.imageWidth - 8 - this.font.width(component) - 2;
                graphics.fill(x - 2, 67, this.imageWidth - 8, 79, 1325400064);
                graphics.drawString(this.font, component, x, 69, color);
            }
        }
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        super.renderBg(graphics, partialTick, mouseX, mouseY);
        graphics.blitSprite(this.menu.getSlot(0).hasItem() ? TEXT_FIELD_SPRITE : TEXT_FIELD_DISABLED_SPRITE,
                this.leftPos + 59, this.topPos + 20, 110, 16);
        // 左の候補帯も器の一部にする。vanillaボタンだけが浮いて見えないよう、頁・綴じ目・余白を先に敷く。
        int panelY = this.topPos + 62;
        int panelBottom = panelY + 96;
        // 色トークンは UnderstoryUiTokens が正（docs/18 §1）——画面へhexを直書きしない（HG-0109c）
        graphics.fill(this.candidatePanelX - 5, panelY - 6, this.candidatePanelX + CANDIDATE_PANEL_WIDTH + 5, panelBottom, UnderstoryUiTokens.withAlpha(UnderstoryUiTokens.UI_GROUND, 0xE0));
        graphics.fill(this.candidatePanelX - 3, panelY - 4, this.candidatePanelX + CANDIDATE_PANEL_WIDTH + 3, panelBottom - 2, UnderstoryUiTokens.UI_PAPER);
        graphics.fill(this.candidatePanelX - 3, panelY - 4, this.candidatePanelX - 1, panelBottom - 2, UnderstoryUiTokens.UI_GILT);
        for (int y = panelY + 4; y < panelBottom - 8; y += 18) {
            graphics.fill(this.candidatePanelX - 3, y, this.candidatePanelX + 1, y + 1, UnderstoryUiTokens.UI_GILT);
        }
    }

    @Override
    public void renderFg(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.name.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    protected void renderErrorIcon(GuiGraphics graphics, int x, int y) {
        if ((this.menu.getSlot(0).hasItem() || this.menu.getSlot(1).hasItem()) && !this.menu.getSlot(this.menu.getResultSlot()).hasItem()) {
            graphics.blitSprite(ERROR_SPRITE, x + 99, y + 45, 28, 21);
        }
    }

    @Override
    public void slotChanged(AbstractContainerMenu menu, int slotId, ItemStack stack) {
        if (slotId == 0) {
            this.name.setValue(stack.isEmpty() ? "" : stack.getHoverName().getString());
            this.name.setEditable(!stack.isEmpty());
            this.setFocused(this.name);
            updateCandidateButtons();
        }
    }
}
