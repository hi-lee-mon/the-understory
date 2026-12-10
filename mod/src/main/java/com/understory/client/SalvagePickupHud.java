package com.understory.client;

import com.understory.salvage.SalvageObjectEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

/** VS-16：照準時アクション表示「拾う」。入力説明は出さず、動詞1語だけを出す。 */
public final class SalvagePickupHud {
    private static final int VERMILION = 0xB5442C;

    private SalvagePickupHud() {
    }

    public static void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!(minecraft.crosshairPickEntity instanceof SalvageObjectEntity salvage) || !salvage.isAlive()) {
            return;
        }
        Font font = minecraft.font;
        String verb = "拾う";
        int x = (minecraft.getWindow().getGuiScaledWidth() - font.width(verb)) / 2;
        int y = minecraft.getWindow().getGuiScaledHeight() / 2 + 10;
        event.getGuiGraphics().drawString(font, verb, x, y, VERMILION, true);
    }
}
