package com.understory.client;

import com.understory.music.MusicCatalogSyncService.ClientCatalog;
import com.understory.music.MusicDirectionService.Scene;
import com.understory.music.MusicDirectionService.Suppression;
import com.understory.music.MusicTrackCatalog;
import com.understory.network.ReadingMusicContextPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.BookEditScreen;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.minecraft.client.gui.screens.inventory.LecternScreen;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * MUS-05：docs/80 §12 のclient-local読書overlay。serverのcontext hintを20tickだけ保持し、
 * 対応するbook screenが開いている間だけreading loopを鳴らす。start/stop protocolではない——
 * book closeで再生中overlayのfade outと未消化contextの破棄を同時に行い、直後に開かれた
 * 無関係な書物へ古いcontextが適用されないようにする。
 *
 * mixing（docs/80 §12.4）：探索episodeへ乗る場合は探索側を0.35倍へ下げてreadingを前景化し、
 * boss combat/outro中はoverlay側を0.45倍へ下げてbossを残す。intermissionや探索無音待ちでは
 * 通常音量。blackout・無音区画・次元移動ではduckではなく停止する。
 */
@OnlyIn(Dist.CLIENT)
public final class ReadingMusicOverlay {
    private static final int CONTEXT_HOLD_TICKS = 20;
    private static final int FADE_TICKS = 20;
    /** 探索episodeへの乗算——reading前景化（docs/80 §12.4）。MusicDirector側から参照する。 */
    public static final float EXPLORATION_DUCK = 0.35F;
    private static final float BOSS_OVERLAY_SCALE = 0.45F;

    private static ResourceLocation pendingTrack;
    private static int pendingTicks;
    private static ReadingSoundInstance overlay;
    private static ResourceLocation overlayTrack;
    private static net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> lastDimension;

    private ReadingMusicOverlay() {
    }

    public static void handleContext(ReadingMusicContextPayload payload) {
        pendingTrack = payload.trackId();
        pendingTicks = CONTEXT_HOLD_TICKS;
    }

    /** overlayが鳴っているか——探索episodeの0.35倍mixingをMusicDirectorが参照する。 */
    public static boolean isOverlayActive() {
        return overlay != null && !overlay.isStopped() && !overlay.isFadingOut();
    }

    public static void reset() {
        stopOverlayImmediately();
        pendingTrack = null;
        pendingTicks = 0;
        overlayTrack = null;
        lastDimension = null;
    }

    public static void onClientTick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            return;
        }

        // 次元移動では止める（docs/80 §12.4）
        net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension = minecraft.player.level().dimension();
        if (lastDimension != null && !lastDimension.equals(dimension)) {
            reset();
            return;
        }
        lastDimension = dimension;

        // blackout・無音区画ではduckではなく停止（docs/80 §12.4/§13）
        Suppression suppression = MusicDirector.currentSuppression();
        if (suppression == Suppression.ENDING_BLACKOUT || suppression == Suppression.SILENCE_ZONE) {
            if (overlay != null) {
                stopOverlayImmediately();
            }
            pendingTrack = null;
            pendingTicks = 0;
            return;
        }

        if (pendingTicks > 0 && --pendingTicks <= 0) {
            // 20tickでcontextが消える——他modキャンセル等で開かれなかった場合（docs/80 §12.2）
            pendingTrack = null;
        }

        boolean bookOpen = isBookScreen(minecraft.screen);
        SoundManager soundManager = minecraft.getSoundManager();
        if (!bookOpen) {
            if (overlay != null && !overlay.isFadingOut()) {
                overlay.beginFadeOut(FADE_TICKS);
            }
            // book closeで未消化contextも破棄する——無関係な書物へ古いcontextを適用しない
            pendingTrack = null;
            pendingTicks = 0;
        } else if (overlay == null && pendingTrack != null) {
            startOverlay(soundManager, pendingTrack);
            pendingTrack = null;
            pendingTicks = 0;
        }

        // fade完了したoverlayの掃除
        if (overlay != null && !soundManager.isActive(overlay)) {
            overlay = null;
            overlayTrack = null;
        }
    }

    private static void startOverlay(SoundManager soundManager, ResourceLocation trackId) {
        ClientCatalog.ClientTrack track = ClientCatalog.track(trackId);
        if (track == null) {
            return;
        }
        ClientCatalog.ClientSegment loop = track.segments().get(MusicTrackCatalog.SegmentKey.LOOP);
        if (loop == null) {
            return;
        }
        overlay = new ReadingSoundInstance(loop.sound(), track.volume());
        overlayTrack = trackId;
        soundManager.play(overlay);
    }

    private static void stopOverlayImmediately() {
        if (overlay != null) {
            Minecraft.getInstance().getSoundManager().stop(overlay);
            overlay = null;
            overlayTrack = null;
        }
    }

    /** BookReadingClientHooksと同じ判定＋讲台。guidebook（Patchouli）も開封自体は拾う——
     * 鳴らすかどうかはserver contextの有無だけで決まる設計のため、ここで除外しない。 */
    private static boolean isBookScreen(Screen screen) {
        if (screen == null) {
            return false;
        }
        if (screen instanceof UnderstoryBookScreen || screen instanceof BookViewScreen
                || screen instanceof BookEditScreen || screen instanceof LecternScreen) {
            return true;
        }
        String className = screen.getClass().getName();
        return className.startsWith("vazkii.patchouli.") && className.contains("Book");
    }

    /** reading loopのtickable instance。boss combat/outro中は0.45倍へ下げ、duckingを乗算で掛ける。 */
    static final class ReadingSoundInstance extends net.minecraft.client.resources.sounds.SimpleSoundInstance
            implements TickableSoundInstance {
        private final float baseVolume;
        private int fadeInRemaining;
        private int fadeOutRemaining = -1;
        private int fadeOutTotal;
        private boolean stopped;

        ReadingSoundInstance(ResourceLocation sound, float volume) {
            super(sound, SoundSource.MUSIC, volume, 1.0F, SoundInstance.createUnseededRandom(),
                    true, 0, SoundInstance.Attenuation.NONE, 0.0D, 0.0D, 0.0D, true);
            this.baseVolume = volume;
            this.fadeInRemaining = FADE_TICKS;
            this.volume = 0.001F;
        }

        boolean isFadingOut() {
            return fadeOutRemaining >= 0;
        }

        void beginFadeOut(int ticks) {
            if (fadeOutRemaining < 0) {
                this.fadeOutTotal = ticks;
                this.fadeOutRemaining = ticks;
            }
        }

        @Override
        public void tick() {
            if (stopped) {
                return;
            }
            float duckGain = DuckingController.currentGain();
            // boss combat/outro中はoverlay側を0.45倍へ下げてboss loop/outroを残す（docs/80 §12.4）
            Scene scene = MusicDirector.currentScene();
            float sceneScale = (scene == Scene.BOSS_COMBAT || scene == Scene.BOSS_OUTRO) ? BOSS_OVERLAY_SCALE : 1.0F;
            if (fadeOutRemaining >= 0) {
                if (fadeOutRemaining == 0) {
                    this.volume = 0.0F;
                    stop();
                    return;
                }
                this.volume = baseVolume * sceneScale * duckGain
                        * Math.max(0.0F, (float) fadeOutRemaining / (float) fadeOutTotal);
                fadeOutRemaining--;
                return;
            }
            if (fadeInRemaining > 0) {
                fadeInRemaining--;
                this.volume = baseVolume * sceneScale * duckGain
                        * (float) (FADE_TICKS - fadeInRemaining) / (float) FADE_TICKS;
                return;
            }
            this.volume = baseVolume * sceneScale * duckGain;
        }

        @Override
        public boolean isStopped() {
            return stopped;
        }

        private void stop() {
            this.stopped = true;
        }
    }
}
