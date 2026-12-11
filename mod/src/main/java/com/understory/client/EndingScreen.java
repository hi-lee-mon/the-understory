package com.understory.client;

import com.understory.network.OpenEndingScreenPayload;
import com.understory.network.SelectEndingPayload;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** VS-26：自前の結末綴じ画面。正典2択だけを出し、確認ダイアログと第三項は出さない。 */
public class EndingScreen extends Screen {
    private String endingChoice;
    private String binderName;
    private int fragmentCount;
    private int fragmentTotal;
    private boolean canChoose;

    public EndingScreen(OpenEndingScreenPayload payload) {
        super(Component.literal("白紙の最終頁"));
        this.endingChoice = payload.endingChoice();
        this.binderName = payload.binderName();
        this.fragmentCount = payload.fragmentCount();
        this.fragmentTotal = payload.fragmentTotal();
        this.canChoose = payload.canChoose();
    }

    public void update(OpenEndingScreenPayload payload) {
        this.endingChoice = payload.endingChoice();
        this.binderName = payload.binderName();
        this.fragmentCount = payload.fragmentCount();
        this.fragmentTotal = payload.fragmentTotal();
        this.canChoose = payload.canChoose();
        rebuildWidgets();
    }

    @Override
    protected void init() {
        int centerX = this.width / 2;
        int y = this.height / 2 - 6;
        if (canChoose) {
            addRenderableWidget(Button.builder(Component.literal("月を満ちさせる"), button -> select("full_moon"))
                    .bounds(centerX - 110, y, 220, 20)
                    .build());
            addRenderableWidget(Button.builder(Component.literal("新月を受け入れる"), button -> select("new_moon"))
                    .bounds(centerX - 110, y + 26, 220, 20)
                    .build());
        }
    }

    private void select(String choice) {
        PacketDistributor.sendToServer(new SelectEndingPayload(choice));
        if (this.minecraft != null) {
            this.minecraft.setScreen(null);
        }
    }

    @Override
    public void render(net.minecraft.client.gui.GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics, mouseX, mouseY, partialTick);
        int centerX = this.width / 2;
        int top = this.height / 2 - 72;
        int panelLeft = centerX - 138;
        int panelTop = top - 14;
        int panelRight = centerX + 138;
        int panelBottom = this.height / 2 + 86;
        graphics.fill(panelLeft - 2, panelTop - 2, panelRight + 2, panelBottom + 2, 0xC03B2E24);
        graphics.fill(panelLeft, panelTop, panelRight, panelBottom, 0xE0182028);
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(this.font, "白紙の最終頁", centerX, top, 0xF2E7C9);
        graphics.drawCenteredString(this.font, "集めた結末の欠片 " + fragmentCount + " / " + fragmentTotal, centerX, top + 22, 0xC9D7E8);
        int pipWidth = 12;
        int pipGap = 5;
        int pipStart = centerX - (fragmentTotal * pipWidth + (fragmentTotal - 1) * pipGap) / 2;
        for (int i = 0; i < fragmentTotal; i++) {
            int x = pipStart + i * (pipWidth + pipGap);
            graphics.fill(x, top + 36, x + pipWidth, top + 42, i < fragmentCount ? 0xFFD8E6F2 : 0xFF4A5260);
        }
        if (!canChoose) {
            String result = switch (endingChoice) {
                case "full_moon" -> "綴じた結末：月を満ちさせる";
                case "new_moon" -> "綴じた結末：新月を受け入れる";
                default -> "まだ結末は綴じられていない";
            };
            graphics.drawCenteredString(this.font, result, centerX, this.height / 2 - 4, 0xF2E7C9);
            if (!binderName.isEmpty()) {
                graphics.drawCenteredString(this.font, binderName + "が綴じた結末", centerX, this.height / 2 + 18, 0xB9C9D8);
            }
        } else {
            graphics.drawCenteredString(this.font, "満月の先：一度だけ収穫が起きる", centerX, this.height / 2 + 44, 0xB9C9D8);
            graphics.drawCenteredString(this.font, "新月の先：宵の実が灯る", centerX, this.height / 2 + 56, 0xB9C9D8);
            graphics.drawCenteredString(this.font, "一度綴じた結末は、あとから変えられない", centerX, this.height / 2 + 72, 0x9EA9B8);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
