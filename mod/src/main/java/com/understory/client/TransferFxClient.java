package com.understory.client;

import com.understory.network.TransferFxPayload;
import com.understory.transfer.TransferFxTimeline;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceKey;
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
    private static int soundStage = -1;
    private static long nextSoundAt = -1L;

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
        // 転移音は close→break→land→open の4連。payload が到着した時点で蓋を閉め、
        // 次元差し替え後に壊れ・着地・開放を順に鳴らす。次元差し替えで止まる既知問題を
        // 回避するため、break 以降は目標次元へ入ってから再生する。
        if (!restartingSameFx && playSound) {
            Minecraft minecraft = Minecraft.getInstance();
            boolean alreadyInTarget = minecraft.level != null && minecraft.level.dimension().equals(targetDimension(nextDirection));
            soundStage = alreadyInTarget ? 1 : 0;
            nextSoundAt = clientTick;
        }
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
        if (soundStage >= 0 && minecraft.player != null && clientTick >= nextSoundAt) {
            if (soundStage == 0) {
                playUi(com.understory.sound.UnderstorySoundEvents.EVENT_TRANSIT_CLOSE.get(), 1.0F, 0.8F);
                soundStage = 1;
                nextSoundAt = clientTick + 8L;
            } else if (soundStage == 1 && now.equals(targetDimension(direction))) {
                playUi(com.understory.sound.UnderstorySoundEvents.EVENT_TRANSIT_BREAK.get(), TransferFxTimeline.soundPitch(direction), 0.75F);
                soundStage = 2;
                nextSoundAt = clientTick + 28L;
            } else if (soundStage == 2 && now.equals(targetDimension(direction))) {
                playUi(com.understory.sound.UnderstorySoundEvents.EVENT_TRANSIT_LAND.get(), 1.0F, 0.72F);
                soundStage = 3;
                nextSoundAt = clientTick + 14L;
            } else if (soundStage == 3 && now.equals(targetDimension(direction))) {
                playUi(com.understory.sound.UnderstorySoundEvents.EVENT_TRANSIT_OPEN.get(), 1.0F, 0.72F);
                soundStage = -1;
                nextSoundAt = -1L;
            }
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

        // ポストチェーンなしの「世界の乱れ」。往路は頁が縦に裂けて下へ落ち、
        // 復路は灯り色の欠片が上へ戻る。方向差を色・形・流れの三点で読ませる。
        int elapsed = elapsedTicks();
        boolean enter = TransferFxTimeline.ENTER_UNDERSTORY.equals(direction);
        int fragmentColor = TransferFxTimeline.fragmentColor(direction, strength);
        long seed = elapsed / 8L + (enter ? 17L : 43L);
        for (int i = 0; i < 18; i++) {
            seed = seed * 1103515245L + 12345L;
            int baseX = (int) ((seed >>> 8) & 0x7fff) % Math.max(1, width);
            seed = seed * 1103515245L + 12345L;
            int baseY = (int) ((seed >>> 8) & 0x7fff) % Math.max(1, height);
            seed = seed * 1103515245L + 12345L;
            int stripWidth = enter ? 3 + (int) ((seed >>> 8) & 0xf) : 8 + (int) ((seed >>> 8) & 0x3f);
            int stripHeight = enter ? 12 + (int) ((seed >>> 16) & 0x2f) : 1 + (int) ((seed >>> 16) & 0x7);
            int travel = (int) (strength * (enter ? 30.0F : -24.0F));
            int x = baseX + (enter ? 0 : travel / 2);
            int y = baseY + travel;
            event.getGuiGraphics().fill(x, y, Math.min(width, x + stripWidth), Math.min(height, y + stripHeight), fragmentColor);
        }

        // 裂け目。往路は中央の縦裂けが開き、復路は左右の幕が閉じる。
        int center = width / 2;
        int tearHalf = enter ? (int) (width * 0.08F * strength) : (int) (width * 0.24F * (1.0F - strength));
        int seamColor = (int) (0xB0 * strength) << 24 | 0x8F7B4F;
        for (int y = 0; y < height; y += 5) {
            int jag = ((y / 5) % 3) - 1;
            if (enter) {
                event.getGuiGraphics().fill(center - tearHalf + jag, y, center - tearHalf + jag + 1, Math.min(height, y + 4), seamColor);
                event.getGuiGraphics().fill(center + tearHalf + jag, y, center + tearHalf + jag + 1, Math.min(height, y + 4), seamColor);
            } else {
                event.getGuiGraphics().fill(tearHalf + jag, y, tearHalf + jag + 1, Math.min(height, y + 4), seamColor);
                event.getGuiGraphics().fill(width - tearHalf + jag, y, width - tearHalf + jag + 1, Math.min(height, y + 4), seamColor);
            }
        }
    }

    private static void playUi(net.minecraft.sounds.SoundEvent sound, float pitch, float volume) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, volume));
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
        soundStage = -1;
        nextSoundAt = -1L;
    }
}
