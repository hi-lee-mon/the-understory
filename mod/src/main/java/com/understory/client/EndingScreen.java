package com.understory.client;

import com.understory.font.UnderstoryFonts;
import com.understory.network.OpenEndingScreenPayload;
import com.understory.network.SelectEndingPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.function.Consumer;

/** S2-05：結末綴じ画面。白紙の最終頁を、闇ではなく「綴じられる紙」として読める密度へ上げる。 */
public class EndingScreen extends Screen {
    private static final int UI_INK = 0xFF2B2E33;
    private static final int UI_PAPER = 0xFFE6E1D3;
    private static final int UI_GROUND = 0xFF3E4A52;
    private static final int UI_GILT = 0xFF8F7B4F;
    private static final int UI_VERMILION = 0xFFB5442C;
    private static final int UI_FADED = 0xFF6A6E70;

    private String endingChoice;
    private String binderName;
    private int fragmentCount;
    private int fragmentTotal;
    private boolean canChoose;

    public EndingScreen(OpenEndingScreenPayload payload) {
        super(Component.literal("白紙の最終頁"));
        apply(payload);
    }

    public void update(OpenEndingScreenPayload payload) {
        apply(payload);
        rebuildWidgets();
    }

    private void apply(OpenEndingScreenPayload payload) {
        this.endingChoice = payload.endingChoice();
        this.binderName = payload.binderName();
        this.fragmentCount = payload.fragmentCount();
        this.fragmentTotal = payload.fragmentTotal();
        this.canChoose = payload.canChoose();
    }

    @Override
    protected void init() {
        int centerX = this.width / 2;
        int y = this.height / 2 + 4;
        if (canChoose) {
            addRenderableWidget(new EndingChoiceButton(centerX - 118, y, 236, 20,
                    Component.literal("月を満ちさせる"), button -> select("full_moon")));
            addRenderableWidget(new EndingChoiceButton(centerX - 118, y + 27, 236, 20,
                    Component.literal("新月を受け入れる"), button -> select("new_moon")));
        }
    }

    private void select(String choice) {
        PacketDistributor.sendToServer(new SelectEndingPayload(choice));
        if (this.minecraft != null) {
            this.minecraft.setScreen(null);
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics, mouseX, mouseY, partialTick);
        int centerX = this.width / 2;
        int panelWidth = Math.min(292, this.width - 28);
        int panelHeight = Math.min(190, this.height - 28);
        int left = centerX - panelWidth / 2;
        int top = this.height / 2 - panelHeight / 2;
        int right = left + panelWidth;
        int bottom = top + panelHeight;

        // 外側は幕、内側は白紙。暗転と同じ黒へ逃がさず、頁が閉じる手前の道具として描く。
        graphics.fill(left - 8, top - 8, right + 8, bottom + 8, 0xF03E4A52);
        graphics.fill(left - 4, top - 4, right + 4, bottom + 4, UI_GILT);
        graphics.fill(left, top, right, bottom, UI_PAPER);
        drawTornCorners(graphics, left, top, right, bottom);
        drawBinding(graphics, left, top, bottom);
        drawIncompleteCircle(graphics, right - 34, top + 18, 14);

        int titleY = top + 16;
        graphics.drawCenteredString(this.font, UnderstoryFonts.body("白紙の最終頁"), centerX, titleY, UI_INK);
        graphics.drawCenteredString(this.font, UnderstoryFonts.faded("集めた結末の欠片 " + fragmentCount + " / " + fragmentTotal), centerX, titleY + 17, UI_FADED);
        drawFragmentPips(graphics, centerX, titleY + 32);

        if (!canChoose) {
            String result = switch (endingChoice) {
                case "full_moon" -> "綴じた結末：月を満ちさせる";
                case "new_moon" -> "綴じた結末：新月を受け入れる";
                default -> "まだ結末は綴じられていない";
            };
            graphics.drawCenteredString(this.font, UnderstoryFonts.body(result), centerX, this.height / 2 - 6, UI_INK);
            if (!binderName.isEmpty()) {
                graphics.drawCenteredString(this.font, UnderstoryFonts.faded(binderName + "が綴じた結末"), centerX, this.height / 2 + 17, UI_FADED);
            }
            drawSeal(graphics, centerX + 88, this.height / 2 + 8);
        } else {
            graphics.drawCenteredString(this.font, UnderstoryFonts.faded("満月の先：一度だけ収穫が起きる"), centerX, bottom - 45, UI_FADED);
            graphics.drawCenteredString(this.font, UnderstoryFonts.faded("新月の先：宵の実が灯る"), centerX, bottom - 34, UI_FADED);
            graphics.drawCenteredString(this.font, UnderstoryFonts.faded("一度綴じた結末は、あとから変えられない"), centerX, bottom - 18, UI_VERMILION);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void drawFragmentPips(GuiGraphics graphics, int centerX, int y) {
        int pipWidth = 12;
        int pipGap = 5;
        int pipStart = centerX - (fragmentTotal * pipWidth + Math.max(0, fragmentTotal - 1) * pipGap) / 2;
        for (int i = 0; i < fragmentTotal; i++) {
            int x = pipStart + i * (pipWidth + pipGap);
            int fill = i < fragmentCount ? 0xFF8F7B4F : 0xFFACA694;
            graphics.fill(x, y, x + pipWidth, y + 5, fill);
            graphics.fill(x, y + 5, x + pipWidth, y + 6, UI_GROUND);
        }
    }

    private static void drawTornCorners(GuiGraphics graphics, int left, int top, int right, int bottom) {
        graphics.fill(left, top, left + 9, top + 3, UI_GROUND);
        graphics.fill(left, top, left + 3, top + 9, UI_GROUND);
        graphics.fill(right - 9, bottom - 3, right, bottom, UI_GROUND);
        graphics.fill(right - 3, bottom - 9, right, bottom, UI_GROUND);
    }

    private static void drawBinding(GuiGraphics graphics, int left, int top, int bottom) {
        graphics.fill(left + 12, top + 9, left + 15, bottom - 9, 0x668F7B4F);
        for (int y = top + 18; y < bottom - 14; y += 18) {
            graphics.fill(left + 8, y, left + 18, y + 2, UI_GILT);
            graphics.fill(left + 10, y + 2, left + 11, y + 7, 0xAA6B5A38);
        }
    }

    private static void drawIncompleteCircle(GuiGraphics graphics, int x, int y, int radius) {
        graphics.fill(x - radius + 3, y - radius, x + radius - 2, y - radius + 1, UI_GILT);
        graphics.fill(x - radius, y - radius + 3, x - radius + 1, y + radius - 2, UI_GILT);
        graphics.fill(x + radius - 1, y - radius + 3, x + radius, y + radius - 5, UI_GILT);
        graphics.fill(x - radius + 3, y + radius - 1, x + radius - 6, y + radius, UI_GILT);
    }

    private static void drawSeal(GuiGraphics graphics, int x, int y) {
        graphics.fill(x - 5, y - 5, x + 5, y + 5, 0x33B5442C);
        graphics.fill(x - 3, y - 3, x + 3, y + 3, 0x66B5442C);
        graphics.fill(x - 1, y - 1, x + 1, y + 1, UI_VERMILION);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private class EndingChoiceButton extends AbstractWidget {
        private final Consumer<EndingChoiceButton> onPress;

        EndingChoiceButton(int x, int y, int width, int height, Component message, Consumer<EndingChoiceButton> onPress) {
            super(x, y, width, height, message);
            this.onPress = onPress;
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            onPress.accept(this);
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            int bg = this.isHoveredOrFocused() ? 0xFFEFE9DC : 0xFFD8D0BA;
            graphics.fill(getX(), getY(), getX() + width, getY() + height, UI_GILT);
            graphics.fill(getX() + 1, getY() + 1, getX() + width - 1, getY() + height - 1, bg);
            graphics.fill(getX() + 5, getY() + 5, getX() + 9, getY() + height - 5, UI_VERMILION);
            graphics.drawCenteredString(font, UnderstoryFonts.body(getMessage().getString()), getX() + width / 2, getY() + 6, UI_INK);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }
}
