package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerChapterStates;
import com.understory.chapter.ChapterProgressData;
import com.understory.music.MusicDirectionService;
import com.understory.music.SilenceZoneRegistry;
import com.understory.network.MusicDirectionSyncPayload;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * VS-62：MUS-06無音区画・blackout復帰・multiplayer/performance総合（docs/80 §15）。
 * silence zone実区画接続・優先順位・探索中断、複数playerの個別状態、heartbeat負荷、
 * blackoutのserver restart後audience再構成、client echo統合の静的配線。
 * restart regressionではfirstがblackout fixtureをworld dataへ書き、restartが永続入力だけからの再構成を読む。
 */
public final class Vs62MusicSilenceMultiplayerVerification {
    private static final String CH01 = ChapterProgressData.CHAPTER01_CANONICAL;
    private static boolean tickStarted;

    private Vs62MusicSilenceMultiplayerVerification() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs62verify", "false")) || tickStarted) {
            return;
        }
        if (event.getServer().getTickCount() < 45) {
            return;
        }
        tickStarted = true;
        run(event.getServer());
    }

    private static void run(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("VS-62", VerificationChecker.Style.STATUS_THEN_LABEL_ERROR);
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        String phase = System.getProperty("understory.restartRegressionPhase", "");
        try {
            if ("restart".equals(phase)) {
                verifyBlackoutReconstructionAfterRestart(check, server, level);
            } else {
                verifySilenceZone(check, server, level);
                verifyMultiplayerIndividualState(check, server, level);
                verifyHeartbeatLoad(check, server, level);
                verifyClientEchoWiring(check);
                writeBlackoutRestartFixture(check, server, level);
            }
        } catch (Exception e) {
            check.expect(false, "検証で例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-62] verification exception", e);
        } finally {
            MusicDirectionService.clearVerificationState();
            SilenceZoneRegistry.clear();
        }
        check.finish("vs62");
    }

    // ===== silence zone実区画（受入1） =====

    private static void verifySilenceZone(VerificationChecker check, MinecraftServer server, ServerLevel level) {
        ServerPlayer player = VerificationPlayers.realPlayer(level, "vs62_silence");
        try {
            MusicDirectionService.clearVerificationState();
            SilenceZoneRegistry.clear();
            player.setPos(100.5D, 65.0D, 100.5D);
            MusicDirectionService.bringForwardExplorationCandidateForVerification(player.getUUID(), 1_000L);

            // provider配線——registryがTheUnderstoryから接続される（空では抑制しない）
            String initSource = readSource("mod/src/main/java/com/understory/TheUnderstory.java");
            check.expect(initSource.contains("registerSilenceZoneProvider") && initSource.contains("SilenceZoneRegistry"),
                    "silence zone providerへ実区画registryが接続される");

            // 区画なし——抑制なし
            MusicDirectionService.tickPlayerForVerification(player, level, 1_000L);
            MusicDirectionSyncPayload baseline = packets(player).lastMusicDirection();
            check.expect(baseline != null
                            && baseline.suppressionOrdinal() == MusicDirectionService.Suppression.NONE.ordinal(),
                    "区画のない状態では抑制されない");

            // 代表区画を登録——区画内でSILENCE_ZONEが付く
            SilenceZoneRegistry.registerZone("vs62_repr", new SilenceZoneRegistry.Zone(
                    UnderstoryLevelStems.THE_UNDERSTORY_LEVEL, 90, 60, 90, 110, 70, 110));
            MusicDirectionService.tickPlayerForVerification(player, level, 1_001L);
            MusicDirectionSyncPayload zoned = packets(player).lastMusicDirection();
            check.expect(zoned != null
                            && zoned.suppressionOrdinal() == MusicDirectionService.Suppression.SILENCE_ZONE.ordinal(),
                    "区画内のplayerへSILENCE_ZONE suppressionが付く");

            // 区画外へ出れば抑制が解ける
            player.setPos(200.5D, 65.0D, 200.5D);
            MusicDirectionService.tickPlayerForVerification(player, level, 1_002L);
            MusicDirectionSyncPayload outside = packets(player).lastMusicDirection();
            check.expect(outside != null
                            && outside.suppressionOrdinal() == MusicDirectionService.Suppression.NONE.ordinal(),
                    "区画外へ出ればsuppressionが解ける");

            // blackout > silence zoneの優先順位——両方成立時はblackoutだけが付く（docs/80 §8.1）
            ChapterProgressData.ChapterRecord record = ChapterProgressData.get(server).chapter(CH01);
            long priorEndsAt = record.blackoutEndsAt;
            int priorTicks = record.blackoutTicksRemaining;
            PlayerChapterStates.update(player, state -> state.updateChapter(CH01,
                    chapter -> chapter.withPersonalRecord("witness", "read_and_deliver")));
            try {
                player.setPos(100.5D, 65.0D, 100.5D);
                record.blackoutEndsAt = 2_000L;
                MusicDirectionService.tickPlayerForVerification(player, level, 1_003L);
                MusicDirectionSyncPayload both = packets(player).lastMusicDirection();
                check.expect(both != null
                                && both.suppressionOrdinal() == MusicDirectionService.Suppression.ENDING_BLACKOUT.ordinal(),
                        "blackoutとsilence zoneが同時に成立するときblackoutが優先する");
            } finally {
                record.blackoutEndsAt = priorEndsAt;
                record.blackoutTicksRemaining = priorTicks;
            }

            // 探索episodeのhard interruption——区画侵入でepisodeが終わり、出ても同じepisodeを再開しない
            SilenceZoneRegistry.clear();
            player.setPos(200.5D, 65.0D, 200.5D);
            MusicDirectionService.bringForwardExplorationCandidateForVerification(player.getUUID(), 1_100L);
            MusicDirectionService.tickPlayerForVerification(player, level, 1_100L);
            MusicDirectionSyncPayload episodeStart = packets(player).lastMusicDirection();
            check.expect(episodeStart != null && episodeStart.trackId().isPresent()
                            && episodeStart.sceneOrdinal() == MusicDirectionService.Scene.EXPLORATION.ordinal(),
                    "区画外では探索episodeが始まる");
            int episodeSerial = episodeStart.episodeSerial();
            check.expect(MusicDirectionService.explorationEpisodeEndsAtForVerification(player.getUUID()) != Long.MIN_VALUE,
                    "探索episodeはruntime上activeになる");

            SilenceZoneRegistry.registerZone("vs62_repr", new SilenceZoneRegistry.Zone(
                    UnderstoryLevelStems.THE_UNDERSTORY_LEVEL, 190, 60, 190, 210, 70, 210));
            MusicDirectionService.tickPlayerForVerification(player, level, 1_101L);
            check.expect(MusicDirectionService.explorationEpisodeEndsAtForVerification(player.getUUID()) == Long.MIN_VALUE,
                    "silence zoneへの侵入は探索episodeをhard interruptionで終了させる");

            // 区画を出て次のepisodeが始まっても、serialは進む——同じ有限episodeを復活させない（docs/80 §8.8）
            SilenceZoneRegistry.clear();
            MusicDirectionService.tickPlayerForVerification(player, level, 1_102L);
            MusicDirectionService.bringForwardExplorationCandidateForVerification(player.getUUID(), 1_120L);
            MusicDirectionService.tickPlayerForVerification(player, level, 1_120L);
            MusicDirectionSyncPayload nextEpisode = packets(player).lastMusicDirection();
            check.expect(nextEpisode != null && nextEpisode.trackId().isPresent()
                            && nextEpisode.episodeSerial() != episodeSerial,
                    "抑制解除後に同じ有限episodeを復活させず新しいserialで始める");
        } finally {
            player.discard();
        }
    }

    // ===== 複数playerの個別状態（受入3） =====

    private static void verifyMultiplayerIndividualState(VerificationChecker check, MinecraftServer server, ServerLevel level) {
        ServerPlayer zoned = VerificationPlayers.realPlayer(level, "vs62_mp_zoned");
        ServerPlayer free = VerificationPlayers.realPlayer(level, "vs62_mp_free");
        try {
            MusicDirectionService.clearVerificationState();
            SilenceZoneRegistry.clear();
            zoned.setPos(100.5D, 65.0D, 100.5D);
            free.setPos(300.5D, 65.0D, 300.5D);
            MusicDirectionService.bringForwardExplorationCandidateForVerification(zoned.getUUID(), 2_000L);
            MusicDirectionService.bringForwardExplorationCandidateForVerification(free.getUUID(), 2_000L);
            SilenceZoneRegistry.registerZone("vs62_mp", new SilenceZoneRegistry.Zone(
                    UnderstoryLevelStems.THE_UNDERSTORY_LEVEL, 90, 60, 90, 110, 70, 110));

            // 同時評価——一方だけが抑制され、他方の状態へ漏れない
            MusicDirectionService.tickPlayerForVerification(zoned, level, 2_000L);
            MusicDirectionService.tickPlayerForVerification(free, level, 2_000L);
            MusicDirectionSyncPayload zonedPayload = packets(zoned).lastMusicDirection();
            MusicDirectionSyncPayload freePayload = packets(free).lastMusicDirection();
            check.expect(zonedPayload != null
                            && zonedPayload.suppressionOrdinal() == MusicDirectionService.Suppression.SILENCE_ZONE.ordinal()
                            && freePayload != null
                            && freePayload.suppressionOrdinal() == MusicDirectionService.Suppression.NONE.ordinal(),
                    "同じ時刻に評価してもsilence zoneは区画内のplayerだけへ付く");

            // 個別状態の独立——zone側は探索episodeを始められず、free側は始められる
            check.expect(MusicDirectionService.explorationEpisodeEndsAtForVerification(zoned.getUUID()) == Long.MIN_VALUE
                            && MusicDirectionService.explorationEpisodeEndsAtForVerification(free.getUUID()) != Long.MIN_VALUE,
                    "複数playerの探索episode状態は個別に成立する——抑制側は始まらず自由側は始まる");
            check.expect(freePayload.trackId().isPresent() && zonedPayload.trackId().isEmpty(),
                    "抑制されたplayerへtrackは提示されず、自由なplayerへは提示される");

            // episode serialはplayer sessionごとの単調系列——互いの進行を巻き込まない
            int freeSerial = freePayload.episodeSerial();
            MusicDirectionService.tickPlayerForVerification(zoned, level, 2_001L);
            MusicDirectionService.tickPlayerForVerification(free, level, 2_101L);
            MusicDirectionSyncPayload freeHeartbeat = packets(free).lastMusicDirection();
            check.expect(freeHeartbeat == null || freeHeartbeat.episodeSerial() >= freeSerial,
                    "他playerの評価が挟まってもfree側のserialは単調を保つ");
        } finally {
            zoned.discard();
            free.discard();
            SilenceZoneRegistry.clear();
        }
    }

    // ===== heartbeat負荷（受入3） =====

    private static void verifyHeartbeatLoad(VerificationChecker check, MinecraftServer server, ServerLevel level) {
        ServerPlayer player = VerificationPlayers.realPlayer(level, "vs62_load");
        try {
            MusicDirectionService.clearVerificationState();
            SilenceZoneRegistry.clear();
            player.setPos(300.5D, 65.0D, 300.5D);
            MusicDirectionService.bringForwardExplorationCandidateForVerification(player.getUUID(), 3_000L);

            // 状態不変ではheartbeat 100tickだけが送られる——250tick分の評価でpayloadは初期+2回まで
            MusicDirectionService.tickPlayerForVerification(player, level, 3_000L);
            int initial = packets(player).musicDirections().size();
            for (int i = 1; i <= 250; i++) {
                MusicDirectionService.tickPlayerForVerification(player, level, 3_000L + i);
            }
            int after = packets(player).musicDirections().size();
            check.expect(after - initial <= 3,
                    "状態不変の250tickでdirection送信はheartbeat分（100tickごと）だけに抑えられる count=" + (after - initial));

            // 評価コスト——複数player同時でもserver tickへ収まる負荷であること
            java.util.List<ServerPlayer> loadPlayers = new java.util.ArrayList<>();
            try {
                for (int i = 0; i < 6; i++) {
                    ServerPlayer extra = VerificationPlayers.realPlayer(level, "vs62_load_" + i);
                    extra.setPos(300.5D + i, 65.0D, 300.5D);
                    MusicDirectionService.bringForwardExplorationCandidateForVerification(extra.getUUID(), 4_000L);
                    loadPlayers.add(extra);
                }
                long started = System.nanoTime();
                for (int tick = 0; tick < 100; tick++) {
                    for (ServerPlayer extra : loadPlayers) {
                        MusicDirectionService.tickPlayerForVerification(extra, level, 4_000L + tick);
                    }
                }
                long elapsedNanos = System.nanoTime() - started;
                double microsPerPlayerTick = elapsedNanos / 1_000.0D / (100.0D * loadPlayers.size());
                check.expect(microsPerPlayerTick < 500.0D,
                        "評価コストはplayerあたりtick 500us未満——実測 " + String.format("%.1f", microsPerPlayerTick) + "us");
                TheUnderstory.LOGGER.info("[VS-62] evaluation cost: {}us/player-tick", String.format("%.2f", microsPerPlayerTick));
            } finally {
                for (ServerPlayer extra : loadPlayers) {
                    extra.discard();
                }
            }
        } finally {
            player.discard();
        }
    }

    // ===== client echo統合（受入4）——静的配線の検証。実client performance測定はユーザー手動 =====

    private static void verifyClientEchoWiring(VerificationChecker check) {
        String clientState = readSource("mod/src/main/java/com/understory/client/MeasurementClientState.java");
        check.expect(clientState.contains("registerSoundListener") && clientState.contains("addListener"),
                "client echoはsound engine受理後のlistener経路を持つ——推測ではなく実受理音だけを返す");
        String clientInit = readSource("mod/src/main/java/com/understory/client/UnderstoryClient.java");
        check.expect(clientInit.contains("registerSoundListener"),
                "client初期化でsound listenerが登録される");
        String director = readSource("mod/src/main/java/com/understory/client/MusicDirector.java");
        check.expect(director.contains(".play("),
                "MusicDirectorのstemはsound manager経由で再生されechoの対象へ乗る");
        String overlay = readSource("mod/src/main/java/com/understory/client/ReadingMusicOverlay.java");
        check.expect(overlay.contains(".play("),
                "reading overlayもsound manager経由で実受理echoの対象になる");
        // measurement contractは広げない——server意味状態のmeasurement行化は別event検討とし今回は行わない（docs/80 §14）
        String measurement = readSource("mod/src/main/java/com/understory/measurement/MeasurementGameplayService.java");
        check.expect(!measurement.contains("music_direction"),
                "direction送信はmeasurement eventへ行化しない——contractを広げない");
    }

    // ===== blackout restart fixture（受入2） =====

    private static void writeBlackoutRestartFixture(VerificationChecker check, MinecraftServer server, ServerLevel level) {
        // restart regression用——blackout窓をworld保存データへ書き込む。audience側のplayer attachmentは
        // 本番ではplayerdataへ永続化される（PlayerChapterStatesはNBT serializerつきattachment）が、
        // 検証のfake playerはplayer listへ載らずplayerdataへ書かれないため、restart相では書き戻しをシミュレートする。
        // 構造上の担保：isBlackoutAudienceはruntime cacheを持たず永続入力だけから毎tick導出される
        ChapterProgressData progress = ChapterProgressData.get(server);
        ChapterProgressData.ChapterRecord record = progress.chapter(CH01);
        long now = level.getGameTime();
        record.blackoutEndsAt = now + 90_000L;
        record.blackoutTicksRemaining = 90_000;
        progress.setDirty();
        check.expect(record.blackoutEndsAt > now,
                "restart fixture——blackout窓を永続world dataへ書く");
    }

    private static void verifyBlackoutReconstructionAfterRestart(VerificationChecker check, MinecraftServer server, ServerLevel level) {
        // restart相——新しいJVMでruntimeは空。永続化されたblackout窓だけが残る
        ChapterProgressData.ChapterRecord record = ChapterProgressData.get(server).chapter(CH01);
        long now = level.getGameTime();
        check.expect(record.blackoutEndsAt > now,
                "restart後もblackout窓がworld保存データから再構成される");

        ServerPlayer audience = VerificationPlayers.realPlayer(level, "vs62_restart_aud");
        ServerPlayer outsider = VerificationPlayers.realPlayer(level, "vs62_restart_out");
        try {
            audience.setPos(0.5D, 65.0D, 0.5D);
            outsider.setPos(0.5D, 65.0D, 0.5D);
            // 本番ではplayerdataからattachmentが読み込まれる——fake playerはplayerdataを持たないので書き戻しで再現する
            PlayerChapterStates.update(audience, state -> state.updateChapter(CH01,
                    chapter -> chapter.withPersonalRecord("witness", "read_and_deliver")));
            MusicDirectionService.clearVerificationState();
            MusicDirectionService.tickPlayerForVerification(audience, level, now + 1);
            MusicDirectionService.tickPlayerForVerification(outsider, level, now + 1);
            MusicDirectionSyncPayload audiencePayload = packets(audience).lastMusicDirection();
            MusicDirectionSyncPayload outsiderPayload = packets(outsider).lastMusicDirection();
            check.expect(audiencePayload != null
                            && audiencePayload.suppressionOrdinal() == MusicDirectionService.Suppression.ENDING_BLACKOUT.ordinal(),
                    "restart後——永続入力だけからaudienceのblackout抑制が再構成される");
            check.expect(outsiderPayload != null
                            && outsiderPayload.suppressionOrdinal() == MusicDirectionService.Suppression.NONE.ordinal(),
                    "restart後——audienceでないplayerは抑制されない");
            // runtime cacheなしの証明——service状態を消しても導出が変わらない
            MusicDirectionService.clearVerificationState();
            MusicDirectionService.tickPlayerForVerification(audience, level, now + 2);
            MusicDirectionSyncPayload afterClear = packets(audience).lastMusicDirection();
            check.expect(afterClear != null
                            && afterClear.suppressionOrdinal() == MusicDirectionService.Suppression.ENDING_BLACKOUT.ordinal(),
                    "blackout抑制はruntime cacheを持たず永続入力だけから導出される");
        } finally {
            audience.discard();
            outsider.discard();
        }

        // player attachmentの永続化根拠——serializerつきattachmentとして登録される（本番playerdata保存の構造証拠）
        String states = readSource("mod/src/main/java/com/understory/attachment/PlayerChapterStates.java");
        check.expect(states.contains("SERIALIZER") && states.contains("NbtAttachmentSerializer"),
                "PlayerChapterStatesはNBT serializerつきで本番playerdataへ永続化される");
    }

    private static VerificationPlayers.CapturingPackets packets(ServerPlayer player) {
        return (VerificationPlayers.CapturingPackets) player.connection;
    }

    private static String readSource(String relative) {
        try {
            Path current = Path.of(System.getProperty("user.dir")).toAbsolutePath();
            for (int i = 0; i < 8 && current != null; i++) {
                Path candidate = current.resolve(relative);
                if (Files.isRegularFile(candidate)) {
                    return Files.readString(candidate, StandardCharsets.UTF_8);
                }
                current = current.getParent();
            }
            return "";
        } catch (Exception e) {
            return "";
        }
    }
}
