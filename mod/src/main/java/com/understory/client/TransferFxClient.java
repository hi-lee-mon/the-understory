package com.understory.client;

import com.understory.network.TransferFxPayload;
import com.understory.transfer.TransferFxTimeline;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/** VS-27：ポストチェーンに依存しない転調FX。霧・FOV・粒子・音・ノイズ幕を重ねる。 */
@OnlyIn(Dist.CLIENT)
public final class TransferFxClient {
    private static long clientTick;
    private static long activeUntil = -1L;
    private static long startedAt = -1L;
    private static String direction = "";
    private static ResourceKey<Level> previousDimension;
    private static boolean soundPending;

    private TransferFxClient() {
    }

    public static void handlePayload(TransferFxPayload payload) {
        if (!TransferFxTimeline.validDirection(payload.direction())) {
            return;
        }
        start(payload.direction(), payload.durationTicks(), true);
    }

    private static void start(String nextDirection, int durationTicks, boolean playSound) {
        boolean restartingSameFx = active() && direction.equals(nextDirection);
        clientTick = clientTick < 0L ? 0L : clientTick;
        startedAt = clientTick;
        activeUntil = clientTick + durationTicks;
        direction = nextDirection;
        // 次元転移の直前に鳴らすと、Minecraftがレベル差し替え時に再生中音を止めて無音になる。
        // 目標次元のプレイヤーへ差し替わってから鳴らすため、ここでは予約だけする。
        // 次元変化フォールバックとpayloadが同じ転移へ二度発火しても音を重ねない。
        soundPending = restartingSameFx ? soundPending : playSound;
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        clientTick++;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            previousDimension = null;
            return;
        }
        ResourceKey<Level> now = minecraft.level.dimension();
        if (previousDimension != null && !previousDimension.equals(now) && !active()) {
            if (now.equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
                start(TransferFxTimeline.ENTER_UNDERSTORY, TransferFxTimeline.ENTER_DURATION_TICKS, true);
            } else if (previousDimension.equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
                start(TransferFxTimeline.RETURN_OVERWORLD, TransferFxTimeline.RETURN_DURATION_TICKS, true);
            }
        }
        previousDimension = now;
        // 着弾側の読み込みがFX時間を超えても、必須音だけは到着後に鳴らす。
        if (soundPending && minecraft.player != null && now.equals(targetDimension(direction))) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(
                    SoundEvents.PORTAL_TRAVEL,
                    TransferFxTimeline.soundPitch(direction),
                    0.65F));
            soundPending = false;
        }
        if (!active() || minecraft.player == null) {
            return;
        }
        // 擬似転調の粒子チャネル。往路は下へ落ちる、復路は上へ戻る向きを持たせる。
        for (int i = 0; i < 3; i++) {
            double x = minecraft.player.getX() + (minecraft.player.getRandom().nextDouble() - 0.5D) * 2.8D;
            double y = minecraft.player.getY() + 0.5D + minecraft.player.getRandom().nextDouble() * 1.8D;
            double z = minecraft.player.getZ() + (minecraft.player.getRandom().nextDouble() - 0.5D) * 2.8D;
            minecraft.level.addParticle(ParticleTypes.REVERSE_PORTAL, x, y, z,
                    0.0D, TransferFxTimeline.particleVelocityY(direction), 0.0D);
        }
    }

    public static void onComputeFov(ViewportEvent.ComputeFov event) {
        if (active()) {
            event.setFOV(event.getFOV() * TransferFxTimeline.fovScale(direction, intensity()));
        }
    }

    public static void onRenderFog(ViewportEvent.RenderFog event) {
        if (!active() || event.getType() != net.minecraft.world.level.material.FogType.NONE) {
            return;
        }
        float strength = intensity();
        event.scaleNearPlaneDistance(Math.max(0.05F, 1.0F - 0.9F * strength));
        event.scaleFarPlaneDistance(TransferFxTimeline.fogFarScale(strength));
        event.setCanceled(true);
    }

    public static void onRenderGui(RenderGuiEvent.Post event) {
        if (!active()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        int width = minecraft.getWindow().getGuiScaledWidth();
        int height = minecraft.getWindow().getGuiScaledHeight();
        float strength = intensity();
        event.getGuiGraphics().fill(0, 0, width, height, TransferFxTimeline.overlayColor(direction, strength));

        // ポストチェーンなしの「世界の乱れ」。色だけでなく断片化した形で転調を読ませる。
        int elapsed = elapsedTicks();
        long seed = elapsed / 8L + (TransferFxTimeline.ENTER_UNDERSTORY.equals(direction) ? 17L : 43L);
        for (int i = 0; i < 14; i++) {
            seed = seed * 1103515245L + 12345L;
            int x = (int) ((seed >>> 8) & 0x7fff) % Math.max(1, width);
            seed = seed * 1103515245L + 12345L;
            int y = (int) ((seed >>> 8) & 0x7fff) % Math.max(1, height);
            seed = seed * 1103515245L + 12345L;
            int stripWidth = 8 + (int) ((seed >>> 8) & 0x3f);
            int stripHeight = 1 + (int) ((seed >>> 16) & 0x7);
            int color = (int) (0x70 * strength) << 24
                    | (TransferFxTimeline.ENTER_UNDERSTORY.equals(direction) ? 0x7A8FC8 : 0xC89A5C);
            event.getGuiGraphics().fill(x, y, Math.min(width, x + stripWidth), Math.min(height, y + stripHeight), color);
        }
    }

    private static ResourceKey<Level> targetDimension(String fxDirection) {
        return TransferFxTimeline.ENTER_UNDERSTORY.equals(fxDirection)
                ? UnderstoryLevelStems.THE_UNDERSTORY_LEVEL
                : Level.OVERWORLD;
    }

    private static boolean active() {
        return activeUntil >= 0L && clientTick <= activeUntil;
    }

    private static int elapsedTicks() {
        return startedAt < 0L ? 0 : (int) Math.max(0L, clientTick - startedAt);
    }

    private static float intensity() {
        return TransferFxTimeline.intensity(elapsedTicks(), (int) Math.max(1L, activeUntil - startedAt));
    }

    public static void clear(ClientPlayerNetworkEvent.LoggingOut event) {
        activeUntil = -1L;
        startedAt = -1L;
        direction = "";
        previousDimension = null;
        soundPending = false;
    }
}
