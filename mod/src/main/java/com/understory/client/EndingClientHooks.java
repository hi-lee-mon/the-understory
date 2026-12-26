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
    private static long blackoutStartedAt = -1L;
    private static int blackoutDurationTicks = 1;
    private static long visualEndsAt = -1L;
    private static String visualPalette = "";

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
        MusicDirector.notifyBlackout();
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != null) {
            // 既存の環境音・音楽を一度止める。幕切れ中に新たに届く綴じ音だけが残る骨格。
            minecraft.getSoundManager().stop();
            if (minecraft.screen != null) {
                minecraft.setScreen(null);
            }
            blackoutStartedAt = minecraft.level.getGameTime();
            // docs/63 #7：配信モードshortenedは暗転のみx0.6へ短縮する（多重化は削らない）。
            // 世界時間やeffectの進行は変えず、クライアントの見えだけを圧縮する。
            int compressed = Math.max(1, (int) Math.round(payload.durationTicks() * com.understory.config.UnderstoryConfig.blackoutCompressionFactor()));
            blackoutDurationTicks = compressed;
            blackoutEndsAt = minecraft.level.getGameTime() + compressed;
        }
    }

    public static void handleVisual(EndingVisualPayload payload) {
        if (Minecraft.getInstance().level != null) {
            visualEndsAt = Minecraft.getInstance().level.getGameTime() + payload.durationTicks();
            visualPalette = payload.palette();
        }
    }

    /** 幕切れ中は新規に始まる音を止め、サーバーが刻む綴じ音だけを通す。 */
    public static void onPlaySound(net.neoforged.neoforge.client.event.sound.PlaySoundEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || blackoutEndsAt < 0L || minecraft.level.getGameTime() > blackoutEndsAt) {
            return;
        }
        if (!com.understory.sound.UnderstorySoundEvents.UI_PAGE_BIND.get().getLocation().equals(event.getOriginalSound().getLocation())) {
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
                // 幕切れ中は最後まで黒を保つが、全面一色へ逃がさない。
                // 両端の厚い幕が中央へ閉じ、最後に古金の綴じ目だけが残る。
                event.getGuiGraphics().fill(0, 0, width, height, UnderstoryUiTokens.BLACKOUT_VEIL);
                float progress = Math.min(1.0F, Math.max(0.0F, (float) (minecraft.level.getGameTime() - blackoutStartedAt) / blackoutDurationTicks));
                float eased = 1.0F - (1.0F - progress) * (1.0F - progress);
                int curtainWidth = (int) (width * 0.5F * eased);
                int curtainColor = UnderstoryUiTokens.CURTAIN_FABRIC;
                event.getGuiGraphics().fill(0, 0, curtainWidth, height, curtainColor);
                event.getGuiGraphics().fill(width - curtainWidth, 0, width, height, curtainColor);
                if (progress < 0.96F) {
                    int seamColor = UnderstoryUiTokens.withAlpha(UnderstoryUiTokens.UI_GILT, 0xD0);
                    for (int y = 0; y < height; y += 6) {
                        int jag = ((y / 6) % 3) - 1;
                        event.getGuiGraphics().fill(curtainWidth + jag, y, curtainWidth + jag + 1, Math.min(height, y + 4), seamColor);
                        event.getGuiGraphics().fill(width - curtainWidth + jag, y, width - curtainWidth + jag + 1, Math.min(height, y + 4), seamColor);
                    }
                }
            } else {
                blackoutEndsAt = -1L;
                blackoutStartedAt = -1L;
            }
        }
        if (visualEndsAt >= 0L) {
            long remaining = visualEndsAt - now;
            if (remaining >= 0L) {
                event.getGuiGraphics().fill(0, 0, width, height, paletteColor(visualPalette));
            } else {
                visualEndsAt = -1L;
                visualPalette = "";
            }
        }
    }

    /** paletteキーから色への解決だけを持つ。結末IDや章IDへは依存しない。 */
    private static int paletteColor(String palette) {
        return switch (palette == null ? "" : palette) {
            case "amber" -> UnderstoryUiTokens.ENDING_OVERLAY_AMBER;
            case "moonlight" -> UnderstoryUiTokens.ENDING_OVERLAY_MOONLIGHT;
            default -> UnderstoryUiTokens.ENDING_OVERLAY_DEFAULT;
        };
    }

    public static void clear(ClientPlayerNetworkEvent.LoggingOut event) {
        blackoutEndsAt = -1L;
        blackoutStartedAt = -1L;
        visualEndsAt = -1L;
        visualPalette = "";
    }
}
