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
    // 色トークンは UnderstoryUiTokens が正（docs/18 §1）——画面へhexを直書きしない（HG-0109c）
    private static final int UI_INK = UnderstoryUiTokens.UI_INK;
    private static final int UI_PAPER = UnderstoryUiTokens.UI_PAPER;
    private static final int UI_GROUND = UnderstoryUiTokens.UI_GROUND;
    private static final int UI_GILT = UnderstoryUiTokens.UI_GILT;
    private static final int UI_VERMILION = UnderstoryUiTokens.UI_VERMILION;
    private static final int UI_FADED = UnderstoryUiTokens.UI_FADED;
    // ボタン20px＋直下hint10pxを収めるpitch。hintはボタンと対になって初めて意味を持つ。
    private static final int CHOICE_PITCH = 33;

    private String chapterId = "";
    private String endingChoice;
    private String binderName;
    private int fragmentCount;
    private int fragmentTotal;
    private boolean canChoose;
    private long generation;
    private java.util.List<OpenEndingScreenPayload.EndingChoice> choices = java.util.List.of();

    public EndingScreen(OpenEndingScreenPayload payload) {
        super(Component.literal("白紙の最終頁"));
        apply(payload);
    }

    public void update(OpenEndingScreenPayload payload) {
        apply(payload);
        rebuildWidgets();
    }

    private void apply(OpenEndingScreenPayload payload) {
        this.chapterId = payload.chapterId();
        this.endingChoice = payload.endingChoice();
        this.binderName = payload.binderName();
        this.fragmentCount = payload.fragmentCount();
        this.fragmentTotal = payload.fragmentTotal();
        this.canChoose = payload.canChoose();
        this.generation = payload.generation();
        this.choices = payload.choices();
    }

    @Override
    protected void init() {
        int centerX = this.width / 2;
        int y = this.height / 2 + 4;
        if (canChoose) {
            // 選択肢はpayloadのschema由来リストだけを映す。clientは数も文言も決めない。
            int index = 0;
            for (OpenEndingScreenPayload.EndingChoice choice : choices) {
                addRenderableWidget(new EndingChoiceButton(centerX - 118, y + index * CHOICE_PITCH, 236, 20,
                        Component.literal(choice.label()), button -> select(choice.id())));
                index++;
            }
        }
    }

    private void select(String choice) {
        PacketDistributor.sendToServer(new SelectEndingPayload(chapterId, choice, generation));
        if (this.minecraft != null) {
            this.minecraft.setScreen(null);
        }
    }

    /**
     * 背景blurのあと・renderables（選択肢ボタン）の前へ描くため、panelとtextはrenderBackground側へ寄せる。
     * render()で自前renderBackground→描画→super.renderすると、Screen.render内で背景が二度描かれ、
     * text全体が2回目のblurへ巻き込まれて滲む（#559の実機調査で特定）。
     */
    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        renderPanelAndText(graphics);
    }

    private void renderPanelAndText(GuiGraphics graphics) {
        int centerX = this.width / 2;
        int panelWidth = Math.min(292, this.width - 28);
        int panelHeight = Math.min(190, this.height - 28);
        int left = centerX - panelWidth / 2;
        int top = this.height / 2 - panelHeight / 2;
        int right = left + panelWidth;
        int bottom = top + panelHeight;

        // 外側は幕、内側は白紙。暗転と同じ黒へ逃がさず、頁が閉じる手前の道具として描く。
        graphics.fill(left - 8, top - 8, right + 8, bottom + 8, UnderstoryUiTokens.withAlpha(UI_GROUND, 0xF0));
        graphics.fill(left - 4, top - 4, right + 4, bottom + 4, UI_GILT);
        graphics.fill(left, top, right, bottom, UI_PAPER);
        drawTornCorners(graphics, left, top, right, bottom);
        drawBinding(graphics, left, top, bottom);
        drawIncompleteCircle(graphics, right - 34, top + 18, 14);

        int titleY = top + 16;
        graphics.drawCenteredString(this.font, Component.literal("白紙の最終頁"), centerX, titleY, UI_INK);
        graphics.drawCenteredString(this.font, Component.literal("集めた結末の欠片 " + fragmentCount + " / " + fragmentTotal), centerX, titleY + 17, UI_FADED);
        drawFragmentPips(graphics, centerX, titleY + 32);

        if (!canChoose) {
            String boundLabel = "";
            for (OpenEndingScreenPayload.EndingChoice choice : choices) {
                if (choice.id().equals(endingChoice)) {
                    boundLabel = choice.label();
                    break;
                }
            }
            String result = boundLabel.isEmpty() ? "まだ結末は綴じられていない" : "綴じた結末：" + boundLabel;
            graphics.drawCenteredString(this.font, Component.literal(result), centerX, this.height / 2 - 6, UI_INK);
            if (!binderName.isEmpty()) {
                graphics.drawCenteredString(this.font, Component.literal(binderName + "が綴じた結末"), centerX, this.height / 2 + 17, UI_FADED);
            }
            drawSeal(graphics, centerX + 88, this.height / 2 + 8);
        } else {
            // hintは対応する選択肢ボタンの直下へ置く——まとめて下へ並べると
            // どちらの選択肢の説明か読み取れない（chapter01結末の実機検証で確認）。
            int index = 0;
            for (OpenEndingScreenPayload.EndingChoice choice : choices) {
                if (!choice.hint().isEmpty()) {
                    int hintY = this.height / 2 + 4 + index * CHOICE_PITCH + 22;
                    if (hintY + 9 < bottom - 20) {
                        graphics.drawCenteredString(this.font, Component.literal(choice.hint()), centerX, hintY, UI_INK);
                    }
                }
                index++;
            }
            graphics.drawCenteredString(this.font, Component.literal("一度綴じた結末は、あとから変えられない"), centerX, bottom - 18, UI_VERMILION);
        }
    }

    private void drawFragmentPips(GuiGraphics graphics, int centerX, int y) {
        int pipWidth = 12;
        int pipGap = 5;
        int pipStart = centerX - (fragmentTotal * pipWidth + Math.max(0, fragmentTotal - 1) * pipGap) / 2;
        for (int i = 0; i < fragmentTotal; i++) {
            int x = pipStart + i * (pipWidth + pipGap);
            int fill = i < fragmentCount ? UI_GILT : UnderstoryUiTokens.UI_EMPTY_SOCKET;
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
        graphics.fill(left + 12, top + 9, left + 15, bottom - 9, UnderstoryUiTokens.withAlpha(UI_GILT, 0x66));
        for (int y = top + 18; y < bottom - 14; y += 18) {
            graphics.fill(left + 8, y, left + 18, y + 2, UI_GILT);
            graphics.fill(left + 10, y + 2, left + 11, y + 7, UnderstoryUiTokens.UI_BINDING_HOLE);
        }
    }

    private static void drawIncompleteCircle(GuiGraphics graphics, int x, int y, int radius) {
        graphics.fill(x - radius + 3, y - radius, x + radius - 2, y - radius + 1, UI_GILT);
        graphics.fill(x - radius, y - radius + 3, x - radius + 1, y + radius - 2, UI_GILT);
        graphics.fill(x + radius - 1, y - radius + 3, x + radius, y + radius - 5, UI_GILT);
        graphics.fill(x - radius + 3, y + radius - 1, x + radius - 6, y + radius, UI_GILT);
    }

    private static void drawSeal(GuiGraphics graphics, int x, int y) {
        graphics.fill(x - 5, y - 5, x + 5, y + 5, UnderstoryUiTokens.withAlpha(UI_VERMILION, 0x33));
        graphics.fill(x - 3, y - 3, x + 3, y + 3, UnderstoryUiTokens.withAlpha(UI_VERMILION, 0x66));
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
            int bg = this.isHoveredOrFocused() ? UnderstoryUiTokens.UI_BLANK : UnderstoryUiTokens.UI_PAPER_SHADOWED;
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
