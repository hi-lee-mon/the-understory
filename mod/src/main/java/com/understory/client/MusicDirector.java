package com.understory.client;

import com.understory.music.MusicCatalogSyncService.ClientCatalog;
import com.understory.music.MusicDirectionService.EntryMode;
import com.understory.music.MusicDirectionService.Scene;
import com.understory.music.MusicDirectionService.Suppression;
import com.understory.music.MusicTrackCatalog;
import com.understory.network.MusicCatalogSyncPayload;
import com.understory.network.MusicDirectionSyncPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

/**
 * MUS-01：docs/80 §9 のclient再生ミキシング。serverのdirectionから非定位MUSICのtickable sound
 * instanceを組み立てる。冪等適用——同じ(scene, track, serial, suppression)のheartbeatで
 * 有限episodeを鳴り直さない。crossfadeはclient側の固定規則表（docs/80 §9.3）。
 */
@OnlyIn(Dist.CLIENT)
public final class MusicDirector {
    private static final int ELAPSED_START_GRACE_TICKS = 10;
    private static final int EXPLORATION_TO_BOSS_FADE_OUT = 20;
    private static final int BOSS_LOOP_FADE_OUT = 30;
    private static final int BOSS_LOOP_RESUME_FADE_IN = 10;
    private static final int BOSS_INTRO_ATTACK = 2;
    private static final int BOSS_OUTRO_ATTACK = 2;
    private static final int BOSS_OUTRO_LOOP_FADE_OUT = 10;
    private static final int UNSCORED_FADE_OUT = 10;

    private static MusicDirectionSyncPayload latest;

    private static final Set<Integer> finishedFiniteSerials = new HashSet<>();
    private static final Set<Integer> startedFiniteSerials = new HashSet<>();
    private static final java.util.Map<Integer, Integer> firstSeenElapsed = new java.util.HashMap<>();

    private static DirectedMusicSoundInstance primary;
    private static int primarySerial = -1;
    private static Scene primaryScene = Scene.NONE;
    private static boolean primaryIsBossLoop;
    private static Integer introFollowupSerial;

    private MusicDirector() {
    }

    // ===== payload入口 =====

    public static void handleDirection(MusicDirectionSyncPayload payload) {
        latest = payload;
    }

    public static void handleCatalog(MusicCatalogSyncPayload payload) {
        ClientCatalog.install(payload);
    }

    /** world unload/logoutで再生追跡をすべて破棄する。 */
    public static void reset() {
        stopPrimaryImmediately();
        latest = null;
        finishedFiniteSerials.clear();
        startedFiniteSerials.clear();
        firstSeenElapsed.clear();
        primarySerial = -1;
        primaryScene = Scene.NONE;
        primaryIsBossLoop = false;
        introFollowupSerial = null;
    }

    /** blackout payloadを受けた時点での即時停止ヒント。再開権威ではない（docs/80 §8.7）。 */
    public static void notifyBlackout() {
        stopPrimaryImmediately();
    }

    /** MUS-05：reading overlayのmixing判断が現在の意味状態を読むための参照口。payloadなし時はNONE。 */
    public static Scene currentScene() {
        return latest == null ? Scene.NONE : Scene.values()[latest.sceneOrdinal()];
    }

    public static Suppression currentSuppression() {
        return latest == null ? Suppression.NONE : Suppression.values()[latest.suppressionOrdinal()];
    }

    // ===== tick =====

    public static void onClientTick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            return;
        }
        SoundManager soundManager = minecraft.getSoundManager();

        // intro終了→loop接続（client内のtickカウント、docs/80 §9.2）
        if (introFollowupSerial != null && primary != null && !primaryIsBossLoop && !soundManager.isActive(primary)) {
            startBossLoop(soundManager, introFollowupSerial, BOSS_LOOP_RESUME_FADE_IN);
            introFollowupSerial = null;
        }
        // 有限episodeの自然終了検出
        if (primary != null && !primaryIsBossLoop && introFollowupSerial == null
                && (primaryScene == Scene.EXPLORATION || primaryScene == Scene.BOSS_OUTRO)
                && !soundManager.isActive(primary)) {
            int serial = primarySerial;
            startedFiniteSerials.remove(serial);
            finishedFiniteSerials.add(serial);
            primary = null;
            primarySerial = -1;
            primaryScene = Scene.NONE;
        }

        if (latest == null) {
            return;
        }

        Scene scene = Scene.values()[latest.sceneOrdinal()];
        Suppression suppression = Suppression.values()[latest.suppressionOrdinal()];

        if (suppression == Suppression.ENDING_BLACKOUT || suppression == Suppression.SILENCE_ZONE) {
            introFollowupSerial = null;
            forgetFiniteIfInterrupted();
            stopPrimaryImmediately();
            return;
        }
        if (suppression == Suppression.UNSCORED_BOSS) {
            introFollowupSerial = null;
            forgetFiniteIfInterrupted();
            fadeOutPrimary(UNSCORED_FADE_OUT);
            return;
        }

        switch (scene) {
            case NONE -> {
                introFollowupSerial = null;
                fadeOutPrimary(BOSS_LOOP_FADE_OUT);
            }
            case BOSS_INTERMISSION -> {
                // loopをfade outする。episodeは未完として保持し、復帰でloopへ戻る。
                // introの再生中にintermissionへ入った場合、fade完了時に縫合が発火してloopが
                // 一瞬鳴るのを防ぐため予約は破棄する——復帰時はRESUMEでloopへ直接入る
                introFollowupSerial = null;
                fadeOutPrimary(BOSS_LOOP_FADE_OUT);
            }
            case BOSS_COMBAT -> tickBossCombat(soundManager);
            case EXPLORATION -> tickExploration(soundManager);
            case BOSS_OUTRO -> tickBossOutro(soundManager);
        }
    }

    private static void tickBossCombat(SoundManager soundManager) {
        Optional<ResourceLocation> trackId = latest.trackId();
        if (trackId.isEmpty()) {
            // Chapter 2空track移行形——港テーマ抑制だけ維持し音楽は鳴らさない
            fadeOutPrimary(EXPLORATION_TO_BOSS_FADE_OUT);
            return;
        }
        if (primaryIsBossLoop && primarySerial == latest.episodeSerial()
                && primary != null && soundManager.isActive(primary)) {
            return;
        }
        if (introFollowupSerial != null && introFollowupSerial == latest.episodeSerial()
                && primary != null && soundManager.isActive(primary)) {
            // intro再生中——終了をtick topの縫合が検出してloopへ入る。ここで毎tick再startさせない
            return;
        }
        ClientCatalog.ClientTrack track = ClientCatalog.track(trackId.get());
        if (track == null) {
            return;
        }
        ClientCatalog.ClientSegment loop = track.segments().get(MusicTrackCatalog.SegmentKey.LOOP);
        if (loop == null) {
            return;
        }
        ClientCatalog.ClientSegment intro = track.segments().get(MusicTrackCatalog.SegmentKey.INTRO);
        EntryMode entry = EntryMode.values()[latest.entryModeOrdinal()];
        int serial = latest.episodeSerial();
        if (intro != null && entry == EntryMode.START) {
            // introを2tickで立ち上げ、終了でloopへ入る（docs/80 §9.2/§9.3）
            fadeOutPrimary(EXPLORATION_TO_BOSS_FADE_OUT);
            startPrimary(soundManager, intro.sound(), track.volume(), false, BOSS_INTRO_ATTACK);
            primaryScene = Scene.BOSS_COMBAT;
            primarySerial = serial;
            primaryIsBossLoop = false;
            introFollowupSerial = serial;
        } else {
            startBossLoop(soundManager, serial, BOSS_LOOP_RESUME_FADE_IN);
        }
    }

    private static void startBossLoop(SoundManager soundManager, int serial, int fadeInTicks) {
        if (latest == null || latest.trackId().isEmpty()) {
            return;
        }
        ClientCatalog.ClientTrack track = ClientCatalog.track(latest.trackId().get());
        if (track == null) {
            return;
        }
        ClientCatalog.ClientSegment loop = track.segments().get(MusicTrackCatalog.SegmentKey.LOOP);
        if (loop == null) {
            return;
        }
        fadeOutPrimary(EXPLORATION_TO_BOSS_FADE_OUT);
        startPrimary(soundManager, loop.sound(), track.volume(), true, fadeInTicks);
        primaryScene = Scene.BOSS_COMBAT;
        primarySerial = serial;
        primaryIsBossLoop = true;
    }

    /** loopを10tickでfade outしつつoutroを2tickで立ち上げる（docs/80 §9.3）。有限episodeの冪等規則は探索と同じ。 */
    private static void tickBossOutro(SoundManager soundManager) {
        Optional<ResourceLocation> trackId = latest.trackId();
        if (trackId.isEmpty()) {
            // catalogにoutroを持たないbossの移行形——serverはruntimeを作らないはずだが、来た場合はloopだけ畳む
            fadeOutPrimary(BOSS_OUTRO_LOOP_FADE_OUT);
            return;
        }
        int serial = latest.episodeSerial();
        if (finishedFiniteSerials.contains(serial) || startedFiniteSerials.contains(serial)) {
            // 終了済みまたは再生中の自分のepisode——heartbeat冪等（docs/80 §9.1）
            return;
        }
        firstSeenElapsed.putIfAbsent(serial, latest.episodeElapsedTicks());
        if (firstSeenElapsed.get(serial) > ELAPSED_START_GRACE_TICKS) {
            // 後から入ったplayerはelapsed<=10のときだけ最初から聞く（docs/80 §8.4）。
            // 見送る場合でも再生中の探索曲やboss loopはboss終幕へ入った時点で畳む——
            // sceneが探索へ戻らない限り自然終了まで鳴り続けるのを防ぐ
            finishedFiniteSerials.add(serial);
            fadeOutPrimary(BOSS_OUTRO_LOOP_FADE_OUT);
            return;
        }
        ClientCatalog.ClientTrack track = ClientCatalog.track(trackId.get());
        if (track == null) {
            return;
        }
        ClientCatalog.ClientSegment outro = track.segments().get(MusicTrackCatalog.SegmentKey.OUTRO);
        if (outro == null) {
            return;
        }
        introFollowupSerial = null;
        fadeOutPrimary(BOSS_OUTRO_LOOP_FADE_OUT);
        startPrimary(soundManager, outro.sound(), track.volume(), false, BOSS_OUTRO_ATTACK);
        startedFiniteSerials.add(serial);
        primaryScene = Scene.BOSS_OUTRO;
        primarySerial = serial;
        primaryIsBossLoop = false;
    }

    private static void tickExploration(SoundManager soundManager) {
        Optional<ResourceLocation> trackId = latest.trackId();
        if (trackId.isEmpty()) {
            // 無音待ち——有限episodeは自然終了へ委ねるが、boss loopは終わらないので明示的にfade outする
            if (primaryIsBossLoop) {
                fadeOutPrimary(BOSS_LOOP_FADE_OUT);
                primaryIsBossLoop = false;
                primaryScene = Scene.NONE;
            }
            return;
        }
        int serial = latest.episodeSerial();
        if (finishedFiniteSerials.contains(serial)) {
            return;
        }
        if (startedFiniteSerials.contains(serial)) {
            // 再生中の自分のepisode——heartbeat冪等（docs/80 §9.1）
            return;
        }
        firstSeenElapsed.putIfAbsent(serial, latest.episodeElapsedTicks());
        if (firstSeenElapsed.get(serial) > ELAPSED_START_GRACE_TICKS) {
            // seekできない有限曲を中途から鳴らさない（docs/80 §7.4/§9.1）
            finishedFiniteSerials.add(serial);
            return;
        }
        ClientCatalog.ClientTrack track = ClientCatalog.track(trackId.get());
        if (track == null) {
            // catalog未到着——次のheartbeatで再判断するためfinishedへは入れない
            return;
        }
        ClientCatalog.ClientSegment body = track.segments().get(MusicTrackCatalog.SegmentKey.BODY);
        if (body == null) {
            return;
        }
        if (primary != null && soundManager.isActive(primary)) {
            return;
        }
        startPrimary(soundManager, body.sound(), track.volume(), false, 0);
        startedFiniteSerials.add(serial);
        primaryScene = Scene.EXPLORATION;
        primarySerial = serial;
        primaryIsBossLoop = false;
    }

    /** suppressionで中断された有限episodeは終了扱い——解除後に再送されても鳴らさない（docs/80 §8.8）。 */
    private static void forgetFiniteIfInterrupted() {
        if ((primaryScene == Scene.EXPLORATION || primaryScene == Scene.BOSS_OUTRO) && primarySerial >= 0) {
            startedFiniteSerials.remove(primarySerial);
            finishedFiniteSerials.add(primarySerial);
            primarySerial = -1;
            primaryScene = Scene.NONE;
        }
    }

    // ===== sound instance管理 =====

    private static void startPrimary(SoundManager soundManager, ResourceLocation sound, float volume, boolean looping, int fadeInTicks) {
        // crossfadeを重ねる——fade out中の旧instanceは参照を外すだけで止めず、自分のenvelopeで終わらせる。
        // fadeしていない残りは即時に止める（探索episode同時再生は呼び出し側で防いでいる）
        if (primary != null && !primary.isFadingOut()) {
            soundManager.stop(primary);
        }
        DirectedMusicSoundInstance instance = new DirectedMusicSoundInstance(sound, volume, looping, fadeInTicks);
        primary = instance;
        soundManager.play(instance);
    }

    private static void fadeOutPrimary(int ticks) {
        if (primary != null && !primary.isFadingOut()) {
            primary.beginFadeOut(Math.max(1, ticks));
        }
    }

    private static void stopPrimaryImmediately() {
        if (primary != null) {
            Minecraft.getInstance().getSoundManager().stop(primary);
            primary = null;
        }
    }

    /** fade envelopeを持つ非定位のtickable楽曲instance。volumeはengineが毎tick再評価する。 */
    static final class DirectedMusicSoundInstance extends net.minecraft.client.resources.sounds.SimpleSoundInstance
            implements TickableSoundInstance {
        private final float baseVolume;
        private final int fadeInTotal;
        private int fadeInRemaining;
        private int fadeOutRemaining = -1;
        private int fadeOutTotal;
        private boolean stopped;

        DirectedMusicSoundInstance(ResourceLocation sound, float volume, boolean looping, int fadeInTicks) {
            super(sound, SoundSource.MUSIC, volume, 1.0F, SoundInstance.createUnseededRandom(),
                    looping, 0, SoundInstance.Attenuation.NONE, 0.0D, 0.0D, 0.0D, true);
            this.baseVolume = volume;
            this.fadeInTotal = Math.max(0, fadeInTicks);
            this.fadeInRemaining = this.fadeInTotal;
            // volume 0で始めるとengineがinstanceを再生しない——fade-inは最初の1stepから始める
            this.volume = this.fadeInTotal > 0 ? volume / (float) this.fadeInTotal : volume;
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
            // MUS-04：duckingは音楽バス（このinstance群）だけへ掛ける。fade envelopeへ乗算で乗せる（docs/80 §13）
            float duckGain = DuckingController.currentGain();
            if (fadeOutRemaining >= 0) {
                if (fadeOutRemaining == 0) {
                    this.volume = 0.0F;
                    stop();
                    return;
                }
                this.volume = baseVolume * Math.max(0.0F, (float) fadeOutRemaining / (float) fadeOutTotal) * duckGain;
                fadeOutRemaining--;
                return;
            }
            if (fadeInRemaining > 0) {
                fadeInRemaining--;
                this.volume = baseVolume * (float) (fadeInTotal - fadeInRemaining) / (float) fadeInTotal * duckGain;
                return;
            }
            // MUS-05：reading overlayが乗っている間、探索episodeは0.35倍へ下げてreadingを前景化する。
            // episode自体は中断せず時間は進む（docs/80 §12.4）
            float overlayScale = primaryScene == Scene.EXPLORATION && ReadingMusicOverlay.isOverlayActive()
                    ? ReadingMusicOverlay.EXPLORATION_DUCK : 1.0F;
            this.volume = baseVolume * duckGain * overlayScale;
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
