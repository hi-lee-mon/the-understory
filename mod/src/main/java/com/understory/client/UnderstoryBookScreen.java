package com.understory.client;

import com.understory.font.UnderstoryFonts;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** S2-05：自前fallback書物画面。最終器の比較はIssue #137へ残し、今ある書物を正典の紙・綴じ目・余白で読める密度へ上げる。 */
public class UnderstoryBookScreen extends Screen {
    // 色トークンは UnderstoryUiTokens が正（docs/18 §1）——画面へhexを直書きしない（HG-0109c）
    private static final int UI_INK = UnderstoryUiTokens.UI_INK;
    private static final int UI_PAPER = UnderstoryUiTokens.UI_PAPER;
    private static final int UI_GROUND = UnderstoryUiTokens.UI_GROUND;
    private static final int UI_GILT = UnderstoryUiTokens.UI_GILT;
    private static final int UI_BLANK = UnderstoryUiTokens.UI_BLANK;
    private static final int UI_FADED = UnderstoryUiTokens.UI_FADED;

    private final List<String> pages;
    private int page;
    private boolean playedOpenSound;

    public UnderstoryBookScreen(List<String> pages, int initialPage) {
        super(Component.literal("拾い人の手記"));
        this.pages = List.copyOf(pages);
        this.page = this.pages.isEmpty() ? 0 : Math.floorMod(initialPage, this.pages.size());
    }

    @Override
    protected void init() {
        if (!playedOpenSound) {
            playUi(com.understory.sound.UnderstorySoundEvents.UI_PAGE_OPEN.get(), 1.0F, 0.7F);
            playedOpenSound = true;
        }
        int centerX = this.width / 2;
        int bottom = this.height / 2 + 88;
        addRenderableWidget(new PaperButton(centerX - 116, bottom, 24, 14, Component.literal("〈"), button -> turnPage(-1)));
        addRenderableWidget(new PaperButton(centerX + 92, bottom, 24, 14, Component.literal("〉"), button -> turnPage(1)));
        addRenderableWidget(new PaperButton(centerX - 28, bottom, 56, 14, Component.literal("閉じる"), button -> onClose()));
    }

    private void turnPage(int delta) {
        if (pages.isEmpty()) {
            return;
        }
        int next = Math.floorMod(page + delta, pages.size());
        if (next != page) {
            page = next;
            playUi(com.understory.sound.UnderstorySoundEvents.UI_PAGE_TURN.get(), 1.0F + page * 0.01F, 0.72F);
        }
    }

    private void playUi(net.minecraft.sounds.SoundEvent sound, float pitch, float volume) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, volume));
    }

    @Override
    public void onClose() {
        playUi(com.understory.sound.UnderstorySoundEvents.UI_PAGE_CLOSE.get(), 1.0F, 0.65F);
        super.onClose();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 263) { // left
            turnPage(-1);
            return true;
        }
        if (keyCode == 262) { // right
            turnPage(1);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    
    /**
     * EndingScreenと同じく、panelと本文は背景blurのあと・renderablesの前へ描く必要がある。
     * render()で自前renderBackground→描画→super.renderすると背景が二度描かれ本文がblurへ滲む（#559）。
     */
    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        renderPanelAndText(graphics);
    }

    private void renderPanelAndText(GuiGraphics graphics) {
        int panelWidth = Math.min(292, this.width - 28);
        int panelHeight = Math.min(184, this.height - 28);
        int left = (this.width - panelWidth) / 2;
        int top = (this.height - panelHeight) / 2;
        int right = left + panelWidth;
        int bottom = top + panelHeight;

        // 灰青の器の外縁、欠けた角、月白の頁。
        graphics.fill(left - 5, top - 5, right + 5, bottom + 5, UnderstoryUiTokens.withAlpha(UnderstoryUiTokens.UI_GROUND, 0xE0));
        graphics.fill(left - 2, top - 2, right + 2, bottom + 2, UI_GILT);
        graphics.fill(left, top, right, bottom, UI_PAPER);
        drawCornerNotches(graphics, left, top, right, bottom);
        drawBinding(graphics, left, top, bottom);
        drawIncompleteCircle(graphics, right - 34, top + 12, 15);

        int textLeft = left + 28;
        int textTop = top + 18;
        int textWidth = panelWidth - 48;
        String body = pages.isEmpty() ? "まだ頁はない。" : pages.get(page);
        List<String> lines = wrap(body, textWidth);
        int maxLines = Math.max(6, (panelHeight - 55) / 10);
        for (int i = 0; i < Math.min(maxLines, lines.size()); i++) {
            Component line = UnderstoryFonts.body(lines.get(i));
            graphics.drawString(this.font, line, textLeft, textTop + i * 10, UI_INK, false);
        }
        if (lines.size() > maxLines) {
            graphics.drawString(this.font, UnderstoryFonts.faded("……つづきは、あとで綴じられる。"), textLeft, bottom - 34, UI_FADED, false);
        }

        // 頁番号と栞。数字だけでなく綴じ目の位置にも帰属を残す。
        String pageText = (pages.isEmpty() ? 0 : page + 1) + " / " + pages.size();
        graphics.drawCenteredString(this.font, UnderstoryFonts.body(pageText), left + panelWidth / 2, bottom - 20, UI_GILT);
        graphics.fill(left + panelWidth / 2 - 18, bottom - 10, left + panelWidth / 2 + 18, bottom - 8, UI_GILT);
    }

    private static void drawCornerNotches(GuiGraphics graphics, int left, int top, int right, int bottom) {
        graphics.fill(left, top, left + 8, top + 3, UI_GROUND);
        graphics.fill(left, top, left + 3, top + 8, UI_GROUND);
        graphics.fill(right - 8, bottom - 3, right, bottom, UI_GROUND);
        graphics.fill(right - 3, bottom - 8, right, bottom, UI_GROUND);
        graphics.fill(right - 8, top, right, top + 2, UI_BLANK);
        graphics.fill(right - 2, top, right, top + 8, UI_BLANK);
    }

    private static void drawBinding(GuiGraphics graphics, int left, int top, int bottom) {
        graphics.fill(left + 12, top + 8, left + 15, bottom - 8, UnderstoryUiTokens.withAlpha(UI_GILT, 0x55));
        for (int y = top + 16; y < bottom - 14; y += 18) {
            graphics.fill(left + 8, y, left + 18, y + 2, UI_GILT);
            graphics.fill(left + 10, y + 2, left + 11, y + 7, UnderstoryUiTokens.UI_BINDING_HOLE);
        }
    }

    private static void drawIncompleteCircle(GuiGraphics graphics, int x, int y, int radius) {
        // 完全な円は「確定済み」なので、結末・書物の気配には一部を欠いた矩形円を使う。
        graphics.fill(x - radius + 3, y - radius, x + radius - 2, y - radius + 1, UI_GILT);
        graphics.fill(x - radius, y - radius + 3, x - radius + 1, y + radius - 2, UI_GILT);
        graphics.fill(x + radius - 1, y - radius + 3, x + radius, y + radius - 5, UI_GILT);
        graphics.fill(x - radius + 3, y + radius - 1, x + radius - 6, y + radius, UI_GILT);
    }

    private List<String> wrap(String text, int maxWidth) {
        List<String> lines = new ArrayList<>();
        for (String paragraph : text.split("\\n", -1)) {
            if (paragraph.isEmpty()) {
                lines.add("");
                continue;
            }
            StringBuilder line = new StringBuilder();
            for (int i = 0; i < paragraph.length(); i++) {
                char c = paragraph.charAt(i);
                if (this.font.width(line.toString() + c) > maxWidth && line.length() > 0) {
                    lines.add(line.toString());
                    line.setLength(0);
                }
                line.append(c);
            }
            lines.add(line.toString());
        }
        return lines;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private class PaperButton extends AbstractWidget {
        private final Consumer<PaperButton> onPress;

        PaperButton(int x, int y, int width, int height, Component message, Consumer<PaperButton> onPress) {
            super(x, y, width, height, message);
            this.onPress = onPress;
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            onPress.accept(this);
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            int bg = this.isHoveredOrFocused() ? UI_BLANK : UnderstoryUiTokens.UI_PAPER_SHADOWED;
            graphics.fill(getX(), getY(), getX() + width, getY() + height, UI_GILT);
            graphics.fill(getX() + 1, getY() + 1, getX() + width - 1, getY() + height - 1, bg);
            graphics.drawCenteredString(font, getMessage(), getX() + width / 2, getY() + 3, UI_INK);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }
}
