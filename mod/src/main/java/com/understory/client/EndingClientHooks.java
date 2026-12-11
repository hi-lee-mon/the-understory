package com.understory.client;

import com.understory.network.EndingBlackoutPayload;
import com.understory.network.EndingVisualPayload;
import com.understory.network.OpenEndingScreenPayload;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

/** VS-26：結末綴じ画面と幕切れ/幕開け擬似着色のクライアント反映。 */
@OnlyIn(Dist.CLIENT)
public final class EndingClientHooks {
    private static long blackoutEndsAt = -1L;
    private static long visualEndsAt = -1L;
    private static String visualChoice = "";

    private EndingClientHooks() {
    }

    public static void openEndingScreen(OpenEndingScreenPayload payload) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof EndingScreen endingScreen) {
            endingScreen.update(payload);
        } else {
            minecraft.setScreen(new EndingScreen(payload));
        }
    }

    public static void handleBlackout(EndingBlackoutPayload payload) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != null) {
            // 既存の環境音・音楽を一度止める。幕切れ中に新たに届く綴じ音だけが残る骨格。
            minecraft.getSoundManager().stop();
            if (minecraft.screen != null) {
                minecraft.setScreen(null);
            }
            blackoutEndsAt = minecraft.level.getGameTime() + payload.durationTicks();
        }
    }

    public static void handleVisual(EndingVisualPayload payload) {
        if (Minecraft.getInstance().level != null) {
            visualEndsAt = Minecraft.getInstance().level.getGameTime() + payload.durationTicks();
            visualChoice = payload.endingChoice();
        }
    }

    /** 幕切れ中は新規に始まる音を止め、サーバーが刻む綴じ音だけを通す。 */
    public static void onPlaySound(net.neoforged.neoforge.client.event.sound.PlaySoundEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || blackoutEndsAt < 0L || minecraft.level.getGameTime() > blackoutEndsAt) {
            return;
        }
        if (!net.minecraft.sounds.SoundEvents.BOOK_PAGE_TURN.getLocation().equals(event.getOriginalSound().getLocation())) {
            event.setSound(null);
        }
    }

    public static void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        long now = minecraft.level.getGameTime();
        int width = minecraft.getWindow().getGuiScaledWidth();
        int height = minecraft.getWindow().getGuiScaledHeight();
        if (blackoutEndsAt >= 0L) {
            long remaining = blackoutEndsAt - now;
            if (remaining >= 0L) {
                // 幕切れ中は最後まで黒を保つ。色は綴じ完了後の復帰演出側で戻す。
                event.getGuiGraphics().fill(0, 0, width, height, 0xF0000000);
            } else {
                blackoutEndsAt = -1L;
            }
        }
        if (visualEndsAt >= 0L) {
            long remaining = visualEndsAt - now;
            if (remaining >= 0L) {
                int color = "new_moon".equals(visualChoice) ? 0x40B46A32 : 0x405F7FA8;
                event.getGuiGraphics().fill(0, 0, width, height, color);
            } else {
                visualEndsAt = -1L;
                visualChoice = "";
            }
        }
    }

    public static void clear(ClientPlayerNetworkEvent.LoggingOut event) {
        blackoutEndsAt = -1L;
        visualEndsAt = -1L;
        visualChoice = "";
    }
}
