package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerChapterStates;
import com.understory.chapter.ChapterProgressData;
import com.understory.encounter.MoonWolfData;
import com.understory.encounter.MoonWolfService;
import com.understory.music.MusicCatalogSyncService;
import com.understory.music.MusicDirectionService;
import com.understory.music.MusicTrackCatalog;
import com.understory.network.MusicCatalogSyncPayload;
import com.understory.network.MusicDirectionSyncPayload;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * VS-61：MUS-01音楽状態同期基盤（docs/80）の検証。catalog sync・評価cadence・探索scheduler・
 * boss flow・blackout audience・heartbeat冪等・serial単調・se.server_fired非汚染。
 */
public final class Vs61MusicDirectionVerification {
    private static final String CH01 = ChapterProgressData.CHAPTER01_CANONICAL;
    private static final ResourceLocation AMB00 = ResourceLocation.fromNamespaceAndPath("understory", "amb00");
    private static final ResourceLocation THEME01 = ResourceLocation.fromNamespaceAndPath("understory", "theme01");
    private static final ResourceLocation BOSS01 = ResourceLocation.fromNamespaceAndPath("understory", "boss01");
    private static boolean tickStarted;

    private Vs61MusicDirectionVerification() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs61verify", "false")) || tickStarted) {
            return;
        }
        if (event.getServer().getTickCount() < 45) {
            return;
        }
        tickStarted = true;
        run(event.getServer());
    }

    private static void run(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("VS-61", VerificationChecker.Style.STATUS_THEN_LABEL_ERROR);
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        try {
            verifyCatalogAndSync(check, server);
            verifyCadenceAndHeartbeat(check, server, level);
            verifyExplorationScheduler(check, server, level);
            verifyBossFlow(check, server, level);
            verifyOutro(check, server, level);
            verifyBlackout(check, server, level);
            verifyNonPollution(check);
            verifyReadingResolution(check, server, level);
        } catch (Exception e) {
            check.expect(false, "検証で例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-61] verification exception", e);
        } finally {
            MusicDirectionService.clearVerificationState();
        }
        check.finish("vs61");
    }

    // ===== catalog loader・lint・SHARED sync（受入1/2） =====

    private static void verifyCatalogAndSync(VerificationChecker check, MinecraftServer server) {
        check.expect(MusicTrackCatalog.track(AMB00).isPresent()
                        && MusicTrackCatalog.track(THEME01).isPresent()
                        && MusicTrackCatalog.track(BOSS01).isPresent()
                        && MusicTrackCatalog.track(ResourceLocation.fromNamespaceAndPath("understory", "theme02")).isPresent()
                        && MusicTrackCatalog.track(ResourceLocation.fromNamespaceAndPath("understory", "village")).isPresent(),
                "catalog loaderが5本のtrack定義を読む");
        MusicTrackCatalog.Track boss = MusicTrackCatalog.track(BOSS01).orElseThrow();
        check.expect(boss.family() == MusicTrackCatalog.TrackFamily.BOSS
                        && boss.segments().containsKey(MusicTrackCatalog.SegmentKey.LOOP)
                        && boss.segments().get(MusicTrackCatalog.SegmentKey.LOOP).looping(),
                "boss trackはlooping LOOPを必須とするlintを通る");
        check.expect(MusicTrackCatalog.revision() >= 1L,
                "server起動時のreloadでcatalog revisionが1以上になる");

        long before = MusicTrackCatalog.revision();
        long after = MusicTrackCatalog.applyIncrementForVerification();
        check.expect(after == before + 1L, "reloadごとにrevisionが増える");
        MusicCatalogSyncPayload payload = MusicCatalogSyncService.createPayload();
        check.expect(payload.revision() == after, "sync payloadのrevisionがcatalogの現行revisionへ追随する");
        check.expect(payload.entries().size() == 12, "sync payloadが全track（探索4+boss2+reading6）を載せる");
        boolean sorted = true;
        for (int i = 1; i < payload.entries().size(); i++) {
            if (payload.entries().get(i - 1).trackId().compareTo(payload.entries().get(i).trackId()) > 0) {
                sorted = false;
            }
        }
        check.expect(sorted, "sync payloadのentriesはtrack idで安定整列される");
        check.expect(payload.entries().stream().anyMatch(entry -> entry.trackId().equals(BOSS01)
                        && entry.segments().stream().anyMatch(seg -> seg.keyOrdinal() == MusicTrackCatalog.SegmentKey.LOOP.ordinal() && seg.looping())),
                "sync payloadがboss01のloop segment metadataを保持する");

        String networkSource = readSource(server, "mod/src/main/java/com/understory/network/UnderstoryNetwork.java");
        check.expect(networkSource.contains("MusicCatalogSyncPayload.TYPE") && networkSource.contains("MusicDirectionSyncPayload.TYPE"),
                "2つのpayloadがbaseline registrarへ登録される");
        String privacySource = readSource(server, "mod/src/main/java/com/understory/privacy/PayloadPrivacyRegistry.java");
        check.expect(privacySource.contains("MusicCatalogSyncPayload\", PrivacyClass.SHARED")
                        && privacySource.contains("MusicDirectionSyncPayload\", PrivacyClass.PERSONAL"),
                "catalogはSHARED・directionはPERSONALとしてprivacy台帳へ行化される");
    }

    // ===== 評価cadence・heartbeat冪等（受入3/10/11） =====

    private static void verifyCadenceAndHeartbeat(VerificationChecker check, MinecraftServer server, ServerLevel level) {
        ServerPlayer player = VerificationPlayers.realPlayer(level, "vs61_cadence");
        try {
            player.setPos(-78.5D, 66.0D, 8.5D);
            MusicDirectionService.clearVerificationState();

            // 変化は即時に送られる——初回評価でpayloadが出る
            MusicDirectionService.bringForwardExplorationCandidateForVerification(player.getUUID(), 1_000L);
            MusicDirectionService.tickPlayerForVerification(player, level, 1_000L);
            check.expect(packets(player).lastMusicDirection() != null,
                    "初回評価でdirectionが即時に送られる");
            int initialCount = packets(player).musicDirections().size();

            // 状態不変では100tickのheartbeatまで再送されない
            MusicDirectionService.tickPlayerForVerification(player, level, 1_020L);
            MusicDirectionService.tickPlayerForVerification(player, level, 1_060L);
            MusicDirectionService.tickPlayerForVerification(player, level, 1_099L);
            check.expect(packets(player).musicDirections().size() == initialCount,
                    "状態不変なら100tick未満では再送しない");
            MusicDirectionService.tickPlayerForVerification(player, level, 1_100L);
            check.expect(packets(player).musicDirections().size() == initialCount + 1,
                    "100tickのheartbeatで同じ状態を再送する");

            // heartbeat冪等——episode serialは再送で進まず、elapsedだけが進む
            MusicDirectionSyncPayload first = packets(player).musicDirections().get(0);
            MusicDirectionSyncPayload heartbeat = packets(player).lastMusicDirection();
            check.expect(heartbeat.episodeSerial() == first.episodeSerial(),
                    "heartbeat再送でepisode serialが進まない");
            check.expect(heartbeat.episodeElapsedTicks() > first.episodeElapsedTicks(),
                    "有限episodeのelapsedだけがheartbeatで進む");

            // serial厳密単調——sceneを変えてもserialが減らない
            int serialAfterHeartbeat = heartbeat.episodeSerial();
            MusicDirectionService.tickPlayerForVerification(player, level, 1_200L);
            for (MusicDirectionSyncPayload direction : packets(player).musicDirections()) {
                check.expect(direction.episodeSerial() >= 0, "serialは非負");
            }
            int maxSerial = packets(player).musicDirections().stream().mapToInt(MusicDirectionSyncPayload::episodeSerial).max().orElse(-1);
            check.expect(maxSerial >= serialAfterHeartbeat, "serialはsession内で単調にしか進まない");
        } finally {
            player.discard();
            MusicDirectionService.clearVerificationState();
        }
    }

    // ===== 探索scheduler（受入5） =====

    private static void verifyExplorationScheduler(VerificationChecker check, MinecraftServer server, ServerLevel level) {
        ServerPlayer player = VerificationPlayers.realPlayer(level, "vs61_explore");
        try {
            player.setPos(-78.5D, 66.0D, 8.5D);
            MusicDirectionService.clearVerificationState();

            // 初回遅延——candidateAt以前にはepisodeを始めない
            MusicDirectionService.tickPlayerForVerification(player, level, 1_000L);
            long initialCandidate = MusicDirectionService.nextExplorationCandidateAtForVerification(player.getUUID());
            check.expect(initialCandidate >= 1_000L + 160L && initialCandidate <= 1_000L + 400L,
                    "初回遅延は160〜400tickの乱数窓に入る candidate=" + (initialCandidate - 1_000L));
            check.expect(packets(player).lastMusicDirection() == null
                            || packets(player).lastMusicDirection().trackId().isEmpty(),
                    "初回遅延の間はepisodeを始めない");

            // candidate到達で境界tickにepisode開始
            MusicDirectionService.bringForwardExplorationCandidateForVerification(player.getUUID(), 1_200L);
            MusicDirectionService.tickPlayerForVerification(player, level, 1_200L);
            MusicDirectionSyncPayload started = packets(player).lastMusicDirection();
            check.expect(started != null && started.trackId().isPresent() && started.trackId().get().equals(AMB00),
                    "漂着浜では共通環境曲のepisodeが始まる");
            int firstSerial = started.episodeSerial();
            long endsAt = MusicDirectionService.explorationEpisodeEndsAtForVerification(player.getUUID());
            check.expect(endsAt > 1_200L, "episodeは有限の終了時刻を持つ");

            // 境界跨ぎ——月の林へ移ってもepisodeは即時切り替わらず自然終了まで同じtrack
            player.setPos(370.5D, 71.0D, -14.5D);
            MusicDirectionService.tickPlayerForVerification(player, level, 1_240L);
            MusicDirectionSyncPayload afterCross = packets(player).lastMusicDirection();
            check.expect(afterCross == null || afterCross.trackId().isEmpty() || afterCross.trackId().get().equals(AMB00),
                    "境界跨ぎでepisodeは即時切り替わらない");
            check.expect(MusicDirectionService.explorationEpisodeEndsAtForVerification(player.getUUID()) == endsAt,
                    "境界跨ぎでepisodeの終了時刻は変わらない");

            // 自然終了後は無音600tick以上の間隔——月の林のtheme01へは窓の後で切り替わる
            MusicDirectionService.tickPlayerForVerification(player, level, endsAt + 20L);
            long silenceCandidate = MusicDirectionService.nextExplorationCandidateAtForVerification(player.getUUID());
            check.expect(silenceCandidate - endsAt >= 600L && silenceCandidate - endsAt <= 1_800L,
                    "自然終了後の無音間隔は600〜1800tick silence=" + (silenceCandidate - endsAt));
            MusicDirectionService.bringForwardExplorationCandidateForVerification(player.getUUID(), endsAt + 620L);
            MusicDirectionService.tickPlayerForVerification(player, level, endsAt + 620L);
            MusicDirectionSyncPayload forestEpisode = packets(player).lastMusicDirection();
            check.expect(forestEpisode != null && forestEpisode.trackId().isPresent()
                            && forestEpisode.trackId().get().equals(THEME01),
                    "無音窓の後に月の林ではtheme01のepisodeが始まる");
            check.expect(forestEpisode.episodeSerial() > firstSerial,
                    "新しいepisodeのserialは以前より厳密に大きい");

            // 上位領域進入の100tick繰り上げ——episode開始経験のあるplayerの無音待ちだけ短くなる
            MusicDirectionService.tickPlayerForVerification(player, level, endsAt + 640L);
            long episodeTwoEnds = MusicDirectionService.explorationEpisodeEndsAtForVerification(player.getUUID());
            MusicDirectionService.tickPlayerForVerification(player, level, episodeTwoEnds + 20L);
            player.setPos(-78.5D, 66.0D, 8.5D);
            MusicDirectionService.tickPlayerForVerification(player, level, episodeTwoEnds + 40L);
            long beforeAdvance = MusicDirectionService.nextExplorationCandidateAtForVerification(player.getUUID());
            // 無音窓を遠くへ進めてから上位領域（村優先でなく港/林）へ戻る——dimension進入扱いでなく領域priority上昇で繰り上がる
            MusicDirectionService.bringForwardExplorationCandidateForVerification(player.getUUID(), beforeAdvance + 5_000L);
            player.setPos(370.5D, 71.0D, -14.5D);
            MusicDirectionService.tickPlayerForVerification(player, level, episodeTwoEnds + 60L);
            long advanced = MusicDirectionService.nextExplorationCandidateAtForVerification(player.getUUID());
            check.expect(advanced == episodeTwoEnds + 60L + 100L,
                    "上位領域進入で無音待ちが検出+100tickへ繰り上がる");

            // 初回login遅延へは繰り上げを適用しない（docs/80 §8.5）
            ServerPlayer fresh = VerificationPlayers.realPlayer(level, "vs61_fresh");
            try {
                fresh.setPos(-78.5D, 66.0D, 8.5D);
                MusicDirectionService.clearVerificationState();
                MusicDirectionService.tickPlayerForVerification(fresh, level, 2_000L);
                long freshInitial = MusicDirectionService.nextExplorationCandidateAtForVerification(fresh.getUUID());
                fresh.setPos(370.5D, 71.0D, -14.5D);
                MusicDirectionService.tickPlayerForVerification(fresh, level, 2_020L);
                check.expect(MusicDirectionService.nextExplorationCandidateAtForVerification(fresh.getUUID()) == freshInitial,
                        "episode未開始のplayerの初回遅延は上位領域進入で繰り上がらない");
            } finally {
                fresh.discard();
            }
        } finally {
            player.discard();
            MusicDirectionService.clearVerificationState();
        }
    }

    // ===== Chapter 1 boss flow（受入7/11） =====

    private static void verifyBossFlow(VerificationChecker check, MinecraftServer server, ServerLevel level) {
        ServerPlayer player = VerificationPlayers.realPlayer(level, "vs61_boss");
        MoonWolfData wolf = MoonWolfService.data(server);
        MoonWolfData.CombatState priorState = wolf.state();
        try {
            player.setPos(-78.5D, 66.0D, 8.5D);
            MusicDirectionService.clearVerificationState();
            wolf.state(MoonWolfData.CombatState.PATROL);
            wolf.clearParticipants();

            // 開戦のrising edge——epoch観測後2tick以内はentry=START
            MusicDirectionService.tickPlayerForVerification(player, level, 3_000L);
            wolf.state(MoonWolfData.CombatState.ENGAGED);
            wolf.addParticipant(player.getUUID());
            MusicDirectionService.tickPlayerForVerification(player, level, 3_001L);
            MusicDirectionSyncPayload combatStart = packets(player).lastMusicDirection();
            check.expect(combatStart != null
                            && combatStart.sceneOrdinal() == MusicDirectionService.Scene.BOSS_COMBAT.ordinal()
                            && combatStart.trackId().isPresent() && combatStart.trackId().get().equals(BOSS01)
                            && combatStart.entryModeOrdinal() == MusicDirectionService.EntryMode.START.ordinal(),
                    "開戦でboss01 loop episodeがentry=STARTで始まる");
            int combatSerial = combatStart.episodeSerial();

            MusicDirectionService.tickPlayerForVerification(player, level, 3_004L);
            MusicDirectionSyncPayload combatResume = packets(player).lastMusicDirection();
            check.expect(combatResume != null
                            && combatResume.entryModeOrdinal() == MusicDirectionService.EntryMode.RESUME.ordinal()
                            && combatResume.episodeSerial() == combatSerial,
                    "epoch観測から2tickを過ぎるとentry=RESUMEへ変わりserialは変わらない");

            // intermission——witnessはloopを退くがepisode serialは持ち越す。witness圏内へ移してから退く
            net.minecraft.core.BlockPos arena = MoonWolfService.arenaCenter();
            player.setPos(arena.getX() + 0.5D, arena.getY() + 1.0D, arena.getZ() + 0.5D);
            wolf.state(MoonWolfData.CombatState.INTERLUDE);
            MusicDirectionService.tickPlayerForVerification(player, level, 3_010L);
            MusicDirectionSyncPayload intermission = packets(player).lastMusicDirection();
            check.expect(intermission != null
                            && intermission.sceneOrdinal() == MusicDirectionService.Scene.BOSS_INTERMISSION.ordinal()
                            && intermission.trackId().isEmpty()
                            && intermission.episodeSerial() == combatSerial,
                    "INTERLUDEでwitnessはBOSS_INTERMISSIONの無曲状態へ退きserialを持ち越す");

            // 復帰——combatへ戻るとserialはintroなしloopの同じepisodeを引き継ぐ（docs/80 §8.3）
            wolf.state(MoonWolfData.CombatState.ENGAGED);
            MusicDirectionService.tickPlayerForVerification(player, level, 3_020L);
            MusicDirectionSyncPayload resumed = packets(player).lastMusicDirection();
            check.expect(resumed != null
                            && resumed.sceneOrdinal() == MusicDirectionService.Scene.BOSS_COMBAT.ordinal()
                            && resumed.episodeSerial() == combatSerial
                            && resumed.entryModeOrdinal() == MusicDirectionService.EntryMode.RESUME.ordinal(),
                    "intermission復帰では同じserialのloopへintroなしで戻る");

            // witness境界外のparticipantはintermission中に探索へ戻る
            wolf.clearParticipants();
            wolf.state(MoonWolfData.CombatState.INTERLUDE);
            ServerPlayer farParticipant = VerificationPlayers.realPlayer(level, "vs61_far");
            try {
                // arenaから60ブロックより遠い漂着浜——participantだがwitnessではない
                farParticipant.setPos(-78.5D, 66.0D, 8.5D);
                wolf.addParticipant(farParticipant.getUUID());
                MusicDirectionService.tickPlayerForVerification(farParticipant, level, 3_030L);
                MusicDirectionSyncPayload far = packets(farParticipant).lastMusicDirection();
                check.expect(far != null
                                && far.sceneOrdinal() == MusicDirectionService.Scene.EXPLORATION.ordinal(),
                        "witness境界外のparticipantはintermission中に探索状態へ戻る");
            } finally {
                farParticipant.discard();
            }
            wolf.addParticipant(player.getUUID());

            // COMPLETED後——boss再開は新しいserialを引く（serialを再利用しない）
            wolf.state(MoonWolfData.CombatState.COMPLETED);
            MusicDirectionService.tickPlayerForVerification(player, level, 3_040L);
            check.expect(packets(player).lastMusicDirection().sceneOrdinal()
                            == MusicDirectionService.Scene.EXPLORATION.ordinal(),
                    "COMPLETED後は探索状態へ戻る");
            wolf.state(MoonWolfData.CombatState.PATROL);
            MusicDirectionService.tickPlayerForVerification(player, level, 3_050L);
            wolf.state(MoonWolfData.CombatState.ENGAGED);
            MusicDirectionService.tickPlayerForVerification(player, level, 3_060L);
            MusicDirectionSyncPayload secondWar = packets(player).lastMusicDirection();
            check.expect(secondWar != null
                            && secondWar.sceneOrdinal() == MusicDirectionService.Scene.BOSS_COMBAT.ordinal()
                            && secondWar.episodeSerial() > combatSerial,
                    "bossへ再び入るときserialは再利用せず厳密に増える");

            // intermission中の初合流者はcombat復帰で新しいserialを得る——未採番の-1を送らない
            wolf.state(MoonWolfData.CombatState.INTERLUDE);
            MusicDirectionService.tickPlayerForVerification(player, level, 3_070L);
            ServerPlayer lateJoiner = VerificationPlayers.realPlayer(level, "vs61_late");
            try {
                net.minecraft.core.BlockPos arenaPos = MoonWolfService.arenaCenter();
                lateJoiner.setPos(arenaPos.getX() + 0.5D, arenaPos.getY() + 1.0D, arenaPos.getZ() + 0.5D);
                MusicDirectionService.tickPlayerForVerification(lateJoiner, level, 3_071L);
                MusicDirectionSyncPayload lateIntermission = packets(lateJoiner).lastMusicDirection();
                check.expect(lateIntermission != null
                                && lateIntermission.sceneOrdinal() == MusicDirectionService.Scene.BOSS_INTERMISSION.ordinal(),
                        "intermission中の初合流者はwitnessとしてintermission状態を受け取る");
                wolf.state(MoonWolfData.CombatState.ENGAGED);
                MusicDirectionService.tickPlayerForVerification(lateJoiner, level, 3_072L);
                MusicDirectionSyncPayload lateCombat = packets(lateJoiner).lastMusicDirection();
                check.expect(lateCombat != null
                                && lateCombat.sceneOrdinal() == MusicDirectionService.Scene.BOSS_COMBAT.ordinal()
                                && lateCombat.episodeSerial() >= 0,
                        "intermission中の合流者はcombat復帰で採番され-1を送らない");
                check.expect(lateCombat.entryModeOrdinal() == MusicDirectionService.EntryMode.RESUME.ordinal(),
                        "途中合流のboss episodeはintroを鳴らさずRESUMEで入る");
            } finally {
                lateJoiner.discard();
            }

            // 敗北の巻き戻し（完了していないPATROL復帰）でもepochは終わる——再戦はintro付きSTARTで始まる（docs/80 §8.3）
            wolf.state(MoonWolfData.CombatState.PATROL);
            MusicDirectionService.tickPlayerForVerification(player, level, 3_080L);
            wolf.state(MoonWolfData.CombatState.ENGAGED);
            MusicDirectionService.tickPlayerForVerification(player, level, 3_081L);
            MusicDirectionSyncPayload rematch = packets(player).lastMusicDirection();
            check.expect(rematch != null
                            && rematch.sceneOrdinal() == MusicDirectionService.Scene.BOSS_COMBAT.ordinal()
                            && rematch.entryModeOrdinal() == MusicDirectionService.EntryMode.START.ordinal(),
                    "敗北で巻き戻った再戦は新しいepochのentry=STARTで始まる");

            // restart mid-engagement——epochが未初期化へ落ちた後は、intermission跨ぎのcombat復帰でも
            // introが鳴り直らない（docs/80 §8.3の安全側収束。everCompleted抑止がないとrising edgeでSTARTへ化ける）
            MusicDirectionService.uninitializeEpochForVerification("moonwolf");
            wolf.state(MoonWolfData.CombatState.ENGAGED);
            MusicDirectionService.tickPlayerForVerification(player, level, 3_090L);
            MusicDirectionSyncPayload afterRestart = packets(player).lastMusicDirection();
            check.expect(afterRestart != null
                            && afterRestart.sceneOrdinal() == MusicDirectionService.Scene.BOSS_COMBAT.ordinal()
                            && afterRestart.entryModeOrdinal() == MusicDirectionService.EntryMode.RESUME.ordinal(),
                    "restart後の戦闘中初回観測はentry=RESUME（introは鳴らない）");
            wolf.state(MoonWolfData.CombatState.INTERLUDE);
            MusicDirectionService.tickPlayerForVerification(player, level, 3_100L);
            wolf.state(MoonWolfData.CombatState.ENGAGED);
            MusicDirectionService.tickPlayerForVerification(player, level, 3_120L);
            MusicDirectionSyncPayload afterIntermission = packets(player).lastMusicDirection();
            check.expect(afterIntermission != null
                            && afterIntermission.sceneOrdinal() == MusicDirectionService.Scene.BOSS_COMBAT.ordinal()
                            && afterIntermission.entryModeOrdinal() == MusicDirectionService.EntryMode.RESUME.ordinal(),
                    "restart後のintermission跨ぎcombat復帰でもentry=RESUME——introが鳴り直らない");

            // serial単調性——送信series全体で後退しない
            int previous = -1;
            boolean monotonic = true;
            for (MusicDirectionSyncPayload direction : packets(player).musicDirections()) {
                if (direction.episodeSerial() < previous) {
                    monotonic = false;
                }
                previous = Math.max(previous, direction.episodeSerial());
            }
            check.expect(monotonic, "direction seriesでepisode serialが後退しない");
        } finally {
            wolf.state(priorState);
            wolf.clearParticipants();
            player.discard();
            MusicDirectionService.clearVerificationState();
        }
    }

    // ===== blackout audience（受入9） =====

    // ===== outro runtime（MUS-02受入3/4）——RETURNING_LIGHT遷移・維持・serial・suppression中断 =====
    // 単調な単一timelineで進め、乱数無音窓はbringForwardでpinして決定的に検証する

    private static void verifyOutro(VerificationChecker check, MinecraftServer server, ServerLevel level) {
        ServerPlayer player = VerificationPlayers.realPlayer(level, "vs61_outro");
        MoonWolfData wolf = MoonWolfService.data(server);
        MoonWolfData.CombatState priorState = wolf.state();
        ChapterProgressData.ChapterRecord record = ChapterProgressData.get(server).chapter(CH01);
        long priorEndsAt = record.blackoutEndsAt;
        int priorTicks = record.blackoutTicksRemaining;
        try {
            net.minecraft.core.BlockPos arena = MoonWolfService.arenaCenter();
            player.setPos(arena.getX() + 0.5D, arena.getY() + 1.0D, arena.getZ() + 0.5D);
            MusicDirectionService.clearVerificationState();
            wolf.state(MoonWolfData.CombatState.PATROL);
            wolf.clearParticipants();
            // 乱数の初回遅延・無音窓をpin——candidateを未来へ固定し決定的な比較を可能にする
            MusicDirectionService.bringForwardExplorationCandidateForVerification(player.getUUID(), 6_300L);

            // catalog——boss01がintro/loop/outroのstem構造を持つ
            com.understory.music.MusicTrackCatalog.Track boss01Track = com.understory.music.MusicTrackCatalog.track(BOSS01).orElse(null);
            check.expect(boss01Track != null
                            && boss01Track.segment(com.understory.music.MusicTrackCatalog.SegmentKey.INTRO).isPresent()
                            && boss01Track.segment(com.understory.music.MusicTrackCatalog.SegmentKey.LOOP).isPresent()
                            && boss01Track.segment(com.understory.music.MusicTrackCatalog.SegmentKey.OUTRO).isPresent(),
                    "catalogのboss01はintro/loop/outroのstem構造を持つ");
            check.expect(boss01Track != null
                            && boss01Track.segment(com.understory.music.MusicTrackCatalog.SegmentKey.INTRO)
                                    .map(s -> s.durationTicks() == 80 && !s.looping()).orElse(false)
                            && boss01Track.segment(com.understory.music.MusicTrackCatalog.SegmentKey.OUTRO)
                                    .map(s -> s.durationTicks() == 180 && !s.looping()).orElse(false),
                    "intro/outroは有限segmentでcatalogの長さと一致する");

            // 開戦——combat episodeを作る
            MusicDirectionService.tickPlayerForVerification(player, level, 5_000L);
            wolf.state(MoonWolfData.CombatState.ENGAGED);
            wolf.addParticipant(player.getUUID());
            MusicDirectionService.tickPlayerForVerification(player, level, 5_001L);
            int combatSerial = packets(player).lastMusicDirection().episodeSerial();

            // RETURNING_LIGHTへの遷移でoutro開始——新しいserial・track=boss01・小さいelapsed
            wolf.state(MoonWolfData.CombatState.RETURNING_LIGHT);
            MusicDirectionService.tickPlayerForVerification(player, level, 5_020L);
            MusicDirectionSyncPayload outroStart = packets(player).lastMusicDirection();
            check.expect(outroStart != null
                            && outroStart.sceneOrdinal() == MusicDirectionService.Scene.BOSS_OUTRO.ordinal()
                            && outroStart.trackId().isPresent() && outroStart.trackId().get().equals(BOSS01)
                            && outroStart.episodeSerial() > combatSerial,
                    "boss終了でoutro有限episodeへ新しいserialで移行する");
            int outroSerial = outroStart.episodeSerial();
            check.expect(outroStart.episodeElapsedTicks() <= 20,
                    "outro開始直後のelapsedは開始猶予内に収まる");
            check.expect(MusicDirectionService.outroStartedAtForVerification("moonwolf") == 5_020L
                            && MusicDirectionService.outroEndsAtForVerification("moonwolf") == 5_020L + 180L,
                    "outro runtimeはcatalogのoutro長さでserverへ作られる");

            // COMPLETEDへ進んでもoutro長さまではruntimeを維持——heartbeat送信でelapsedの進行とserial稳定を確認
            wolf.state(MoonWolfData.CombatState.COMPLETED);
            MusicDirectionService.tickPlayerForVerification(player, level, 5_120L);
            MusicDirectionSyncPayload outroMid = packets(player).lastMusicDirection();
            check.expect(outroMid != null
                            && outroMid.sceneOrdinal() == MusicDirectionService.Scene.BOSS_OUTRO.ordinal()
                            && outroMid.episodeSerial() == outroSerial,
                    "COMPLETEDへ進んでもoutro長さまではruntimeを維持し同じserialを保つ");
            check.expect(outroMid.episodeElapsedTicks() == 100,
                    "outroのelapsedはserver時刻で進む");

            // 途中参加——outro途中でarenaへ入ったplayerへ正しいelapsedで届く（clientはelapsed>10で鳴らさない）
            ServerPlayer lateOutro = VerificationPlayers.realPlayer(level, "vs61_outro_late");
            try {
                lateOutro.setPos(arena.getX() + 0.5D, arena.getY() + 1.0D, arena.getZ() + 0.5D);
                MusicDirectionService.bringForwardExplorationCandidateForVerification(lateOutro.getUUID(), 5_250L);
                MusicDirectionService.tickPlayerForVerification(lateOutro, level, 5_125L);
                MusicDirectionSyncPayload latePayload = packets(lateOutro).lastMusicDirection();
                check.expect(latePayload != null
                                && latePayload.sceneOrdinal() == MusicDirectionService.Scene.BOSS_OUTRO.ordinal()
                                && latePayload.episodeElapsedTicks() == 105,
                        "outro途中の合流者はserver時刻のelapsedを受け取りclientの開始猶予で裁かれる");

                // 抑制されなかったaudienceはoutro終了で探索へ戻り、次の探索開始は200tick以上先へ遅れる
                MusicDirectionService.tickPlayerForVerification(lateOutro, level, 5_210L);
                MusicDirectionSyncPayload afterOutro = packets(lateOutro).lastMusicDirection();
                check.expect(afterOutro != null
                                && afterOutro.sceneOrdinal() == MusicDirectionService.Scene.EXPLORATION.ordinal()
                                && afterOutro.trackId().isEmpty(),
                        "outro終了後は探索状態へ戻るが即座には次のepisodeを始めない");
                check.expect(MusicDirectionService.nextExplorationCandidateAtForVerification(lateOutro.getUUID())
                                == Math.max(5_250L, 5_210L + 200L),
                        "outro終了直後の探索開始は200tick以上先へ遅らせる");
            } finally {
                lateOutro.discard();
            }

            // suppressionで中断されたoutroはserver側でも終了扱い——解除後に提示しない（docs/80 §8.8）
            PlayerChapterStates.update(player, state -> state.updateChapter(CH01,
                    chapter -> chapter.withPersonalRecord("witness", "read_and_deliver")));
            record.blackoutEndsAt = 5_140L;
            MusicDirectionService.tickPlayerForVerification(player, level, 5_130L);
            MusicDirectionSyncPayload suppressedOutro = packets(player).lastMusicDirection();
            check.expect(suppressedOutro != null
                            && suppressedOutro.sceneOrdinal() == MusicDirectionService.Scene.BOSS_OUTRO.ordinal()
                            && suppressedOutro.suppressionOrdinal() == MusicDirectionService.Suppression.ENDING_BLACKOUT.ordinal(),
                    "blackout中もunderlying sceneはBOSS_OUTROを保持する");
            record.blackoutEndsAt = -1L;
            record.blackoutTicksRemaining = 0;
            MusicDirectionService.tickPlayerForVerification(player, level, 5_135L);
            MusicDirectionSyncPayload liftedOutro = packets(player).lastMusicDirection();
            check.expect(liftedOutro != null
                            && liftedOutro.sceneOrdinal() != MusicDirectionService.Scene.BOSS_OUTRO.ordinal(),
                    "抑制で中断されたoutroは解除後にserverから提示されない");

            // 未読の座礁船——MUS-03でcatalogがoutroを持つようになり、COMPLETED遷移でruntimeを作る
            // （詳細な遷移検証はVS-60。ここではguardの配線がcatalog経由で開いたことを確認する）
            com.understory.encounter.UnreadShipEncounterData ship = com.understory.encounter.UnreadShipEncounterService.data(server);
            com.understory.encounter.UnreadShipEncounterData.EncounterState priorShip = ship.state();
            try {
                ship.state(com.understory.encounter.UnreadShipEncounterData.EncounterState.ENGAGED);
                MusicDirectionService.tickPlayerForVerification(player, level, 5_300L);
                ship.state(com.understory.encounter.UnreadShipEncounterData.EncounterState.COMPLETED);
                MusicDirectionService.tickPlayerForVerification(player, level, 5_301L);
                check.expect(MusicDirectionService.outroStartedAtForVerification("unread_ship") != Long.MIN_VALUE,
                        "catalogにoutroを持つbossはCOMPLETED遷移でoutro runtimeを作る");
            } finally {
                ship.state(priorShip);
            }

            // MUS-04：duckingのstatic検査——config・rules・listener接続・音楽バス適用（docs/80 §13）
            String duckingController = readSource(null, "mod/src/main/java/com/understory/client/DuckingController.java");
            check.expect(duckingController.contains("addListener")
                            && duckingController.contains("shouldDuck")
                            && duckingController.contains("System.nanoTime"),
                    "duckingはsound engine受理listenerで開始する——パケット到着やPlaySoundEventの推測ではない");
            String directorStatic = readSource(null, "mod/src/main/java/com/understory/client/MusicDirector.java");
            check.expect(directorStatic.contains("DuckingController.currentGain"),
                    "音楽instanceはfade envelopeへducking gainを乗算で掛ける（音楽バス限定）");
            String configSource = readSource(null, "mod/src/main/java/com/understory/config/UnderstoryConfig.java");
            check.expect(configSource.contains("ducking_amount_db")
                            && configSource.contains("ducking_release_ms")
                            && configSource.contains("-8.0")
                            && configSource.contains("1500"),
                    "ducking configはdocs/63暫定値（-8dB/1500ms）を初期値として実装される");
            String clientInit = readSource(null, "mod/src/main/java/com/understory/client/UnderstoryClient.java");
            check.expect(clientInit.contains("DuckingController.registerSoundListener")
                            && clientInit.contains("DuckingController.invalidate"),
                    "client setupでlistener登録しresource reloadでrulesを読み直す");
            String duckingRules = readSource(null, "mod/src/main/resources/assets/understory/audio/ducking_rules.json");
            check.expect(duckingRules.contains("event.wave.cue_open")
                            && duckingRules.contains("event.moon.cue_pose")
                            && duckingRules.contains("event.curtain.fall")
                            && duckingRules.contains("ui.page.bind")
                            && !duckingRules.contains("music."),
                    "ducking rulesの初期対象はdocs/80 §14の列——cue・幕切れ・頁綴じで音楽は含まない");

            // client側のstatic検査——outro接続とintro縫合が設計どおり実装されている
            String director = readSource(null, "mod/src/main/java/com/understory/client/MusicDirector.java");
            check.expect(director.contains("tickBossOutro")
                            && director.contains("SegmentKey.OUTRO")
                            && director.contains("BOSS_OUTRO_LOOP_FADE_OUT")
                            && director.contains("ELAPSED_START_GRACE_TICKS"),
                    "clientはloopをfadeしつつoutroを有限episodeとして開始猶予つきで鳴らす");
            check.expect(director.contains("SegmentKey.INTRO")
                            && director.contains("EntryMode.START")
                            && director.contains("introFollowupSerial"),
                    "clientはSTARTでintroを立ち上げ終了でloopへ接続する");

            // MUS-05：reading BGMのstatic検査——codec・payload登録・検出経路・client overlay（docs/80 §12）
            String loreCodec = readSource(null, "mod/src/main/java/com/understory/content/ContentDefinitions.java");
            check.expect(loreCodec.contains("reading_form") && loreCodec.contains("readingForm"),
                    "LorePageDefinitionへreading_form optional項目がadditive追加される");
            String readingService = readSource(null, "mod/src/main/java/com/understory/music/ReadingMusicService.java");
            check.expect(readingService.contains("noteWrittenBookOpened") && readingService.contains("REPLY_LETTER")
                            && readingService.contains("JOURNAL_COPY") && readingService.contains("onContainerOpen"),
                    "server統一検出がitem/component・讲台・返信・手記写しの各経路を持つ");
            check.expect(readingService.contains("TRACK_BY_FORM") && readingService.contains("reading_ehon")
                            && readingService.contains("reading_sekkei"),
                    "形式6種からlogical trackへの対応表がある");
            String networkSrc = readSource(null, "mod/src/main/java/com/understory/network/UnderstoryNetwork.java");
            check.expect(networkSrc.contains("ReadingMusicContextPayload.TYPE"),
                    "ReadingMusicContextPayloadがbaseline registrarへ登録される");
            String privacySrc = readSource(null, "mod/src/main/java/com/understory/privacy/PayloadPrivacyRegistry.java");
            check.expect(privacySrc.contains("ReadingMusicContextPayload\", PrivacyClass.PERSONAL"),
                    "reading contextはPERSONALとしてprivacy台帳へ行化される");
            String overlay = readSource(null, "mod/src/main/java/com/understory/client/ReadingMusicOverlay.java");
            check.expect(overlay.contains("CONTEXT_HOLD_TICKS = 20") && overlay.contains("pendingTrack = null")
                            && overlay.contains("EXPLORATION_DUCK") && overlay.contains("BOSS_OVERLAY_SCALE"),
                    "client overlayが20tick保持・close時のcontext破棄・mixing定数を持つ");
            check.expect(overlay.contains("setDrivenVolume") && !overlay.contains("implements TickableSoundInstance"),
                    "overlayのenvelopeはclient tick駆動——pause中にinstance tickが呼ばれず音量が凍る構造を避ける");
            String directorSrc = readSource(null, "mod/src/main/java/com/understory/client/MusicDirector.java");
            check.expect(directorSrc.contains("ReadingMusicOverlay.isOverlayActive()")
                            && director.contains("ReadingMusicOverlay.EXPLORATION_DUCK"),
                    "探索episodeがreading overlayの間0.35倍へ下がる接続がある");
            check.expect(MusicTrackCatalog.track(ResourceLocation.fromNamespaceAndPath("understory", "reading_ehon")).isPresent()
                            && MusicTrackCatalog.track(ResourceLocation.fromNamespaceAndPath("understory", "reading_sekkei")).isPresent(),
                    "reading track 6件がcatalog loaderへ読まれる");
            MusicTrackCatalog.Track ehon = MusicTrackCatalog.track(ResourceLocation.fromNamespaceAndPath("understory", "reading_ehon")).orElseThrow();
            check.expect(ehon.family() == MusicTrackCatalog.TrackFamily.READING
                            && ehon.segments().get(MusicTrackCatalog.SegmentKey.LOOP).looping(),
                    "reading trackはREADING familyのlooping LOOPを持つ");
        } finally {
            wolf.state(priorState);
            wolf.clearParticipants();
            record.blackoutEndsAt = priorEndsAt;
            record.blackoutTicksRemaining = priorTicks;
            player.discard();
            MusicDirectionService.clearVerificationState();
        }
    }

    private static void verifyBlackout(VerificationChecker check, MinecraftServer server, ServerLevel level) {
        ServerPlayer binder = VerificationPlayers.realPlayer(level, "vs61_binder");
        ServerPlayer outsider = VerificationPlayers.realPlayer(level, "vs61_outsider");
        ChapterProgressData progress = ChapterProgressData.get(server);
        ChapterProgressData.ChapterRecord record = progress.chapter(CH01);
        long priorEndsAt = record.blackoutEndsAt;
        int priorTicks = record.blackoutTicksRemaining;
        try {
            binder.setPos(-78.5D, 66.0D, 8.5D);
            outsider.setPos(-70.5D, 66.0D, 8.5D);
            MusicDirectionService.clearVerificationState();

            // binderはch1でrecordを書いたaudience——blackout窓で抑制される
            PlayerChapterStates.update(binder, state -> state.updateChapter(CH01,
                    chapter -> chapter.withPersonalRecord("witness", "read_and_deliver")));
            // 先に探索episodeを開始させてからblackout窓を開く——中断される有限episodeを作る
            MusicDirectionService.bringForwardExplorationCandidateForVerification(binder.getUUID(), 4_000L);
            MusicDirectionService.tickPlayerForVerification(binder, level, 4_000L);
            MusicDirectionSyncPayload beforeBlackout = packets(binder).lastMusicDirection();
            check.expect(beforeBlackout != null && beforeBlackout.trackId().isPresent(),
                    "blackout前に探索episodeが始まっている");
            record.blackoutEndsAt = 4_100L;
            MusicDirectionService.tickPlayerForVerification(binder, level, 4_010L);
            MusicDirectionSyncPayload suppressed = packets(binder).lastMusicDirection();
            check.expect(suppressed != null
                            && suppressed.suppressionOrdinal() == MusicDirectionService.Suppression.ENDING_BLACKOUT.ordinal(),
                    "blackout窓のbinderはENDING_BLACKOUTで抑制される");

            MusicDirectionService.tickPlayerForVerification(outsider, level, 4_000L);
            MusicDirectionSyncPayload outside = packets(outsider).lastMusicDirection();
            check.expect(outside != null
                            && outside.suppressionOrdinal() == MusicDirectionService.Suppression.NONE.ordinal(),
                    "recordを書いていないplayerは同じblackout窓でも抑制されない");

            // 抑制中に終わった有限探索episodeは解除後に復帰しない
            // 中断は4_010で起きた——無音窓は中断+600以降。窓を閉じてもepisodeは復帰しない
            long interruptionAt = 4_010L;
            record.blackoutEndsAt = -1L;
            record.blackoutTicksRemaining = 0;
            MusicDirectionService.tickPlayerForVerification(binder, level, 4_120L);
            MusicDirectionSyncPayload lifted = packets(binder).lastMusicDirection();
            check.expect(lifted != null
                            && lifted.suppressionOrdinal() == MusicDirectionService.Suppression.NONE.ordinal(),
                    "blackout窓が閉じると抑制が解ける");
            long afterLiftCandidate = MusicDirectionService.nextExplorationCandidateAtForVerification(binder.getUUID());
            check.expect(afterLiftCandidate >= interruptionAt + 600L,
                    "抑制で中断されたepisodeは無音窓へ入り復帰で鳴り直さない");

            // boss loopは抑制解除で同じepisodeへ復帰する
            MoonWolfData wolf = MoonWolfService.data(server);
            MoonWolfData.CombatState priorState = wolf.state();
            try {
                wolf.state(MoonWolfData.CombatState.PATROL);
                wolf.clearParticipants();
                MusicDirectionService.tickPlayerForVerification(binder, level, 4_100L);
                wolf.state(MoonWolfData.CombatState.ENGAGED);
                wolf.addParticipant(binder.getUUID());
                MusicDirectionService.tickPlayerForVerification(binder, level, 4_101L);
                int bossSerial = packets(binder).lastMusicDirection().episodeSerial();
                record.blackoutEndsAt = 4_200L;
                MusicDirectionService.tickPlayerForVerification(binder, level, 4_110L);
                check.expect(packets(binder).lastMusicDirection().suppressionOrdinal()
                                == MusicDirectionService.Suppression.ENDING_BLACKOUT.ordinal(),
                        "combat中のblackoutでも抑制が優先される");
                record.blackoutEndsAt = -1L;
                MusicDirectionService.tickPlayerForVerification(binder, level, 4_120L);
                MusicDirectionSyncPayload bossLifted = packets(binder).lastMusicDirection();
                check.expect(bossLifted != null
                                && bossLifted.sceneOrdinal() == MusicDirectionService.Scene.BOSS_COMBAT.ordinal()
                                && bossLifted.episodeSerial() == bossSerial,
                        "boss loopは抑制解除で同じepisode serialへ復帰する");
            } finally {
                wolf.state(priorState);
                wolf.clearParticipants();
            }
        } finally {
            record.blackoutEndsAt = priorEndsAt;
            record.blackoutTicksRemaining = priorTicks;
            binder.discard();
            outsider.discard();
            MusicDirectionService.clearVerificationState();
        }
    }

    // ===== se.server_fired非汚染（受入12） =====

    private static void verifyNonPollution(VerificationChecker check) {
        String serviceSource = readSource(null, "mod/src/main/java/com/understory/music/MusicDirectionService.java")
                + readSource(null, "mod/src/main/java/com/understory/music/MusicCatalogSyncService.java");
        check.expect(!serviceSource.contains("recordServerSoundForPlayer")
                        && !serviceSource.contains("ClientboundSound")
                        && !serviceSource.contains("playSeServerFired"),
                "direction送信はmeasurementのse.server_firedを汚染しない");
        String ambientSource = readSource(null, "mod/src/main/java/com/understory/sound/AmbientAudioService.java");
        check.expect(!ambientSource.contains("MUSIC_THEME") && !ambientSource.contains("MUSIC_AMB")
                        && !ambientSource.contains("MUSIC_BOSS") && !ambientSource.contains("MUSIC_VILLAGE"),
                "旧AmbientAudioServiceの音楽直送経路は削除される");
    }

    // ===== MUS-05：reading形式解決のruntime検査（受入1/3） =====

    private static void verifyReadingResolution(VerificationChecker check, MinecraftServer server, ServerLevel level) {
        // prologue明示値——章formへ倒せないownerでもlint必須の明示値で解決する
        check.expect(com.understory.music.ReadingMusicService.resolveForm(
                        ResourceLocation.parse("understory:prologue_f01_moon_picture")).orElse("").equals("picture_book"),
                "prologue断片は明示reading_formで解決する（絵本）");
        check.expect(com.understory.music.ReadingMusicService.resolveForm(
                        ResourceLocation.parse("understory:prologue_invitation")).orElse("").equals("letter"),
                "招待状loreはletter形式へ解決する");
        // 章ownerのfallback——reading_form未指定のloreは章のnarrative_formへ倒す
        check.expect(com.understory.music.ReadingMusicService.resolveForm(
                        ResourceLocation.parse("understory:chapter01_end01")).orElse("").equals("picture_book"),
                "章ownerのloreは未指定時に章のnarrative formへ倒す（chapter01＝picture_book）");
        check.expect(com.understory.music.ReadingMusicService.resolveForm(
                        ResourceLocation.parse("understory:chapter02_f11")).orElse("").equals("letter"),
                "chapter02のloreはletterへ倒す");
        check.expect(com.understory.music.ReadingMusicService.resolveForm(
                        ResourceLocation.parse("understory:no_such_lore")).isEmpty(),
                "未知loreは形式を解決しない——contextを送らない");
        check.expect(com.understory.music.ReadingMusicService.trackForForm("play")
                        .map(id -> id.getPath().equals("reading_gikyoku")).orElse(false),
                "play形式はreading_gikyoku trackへ対応する");

        // arbitrary written bookでは鳴らない（受入3）——componentのない本はcontextを送らない
        ServerPlayer player = VerificationPlayers.realPlayer(level, "vs61_reading");
        level.addNewPlayer(player);
        if (!(player.connection instanceof VerificationPlayers.CapturingPackets packets)) {
            check.expect(false, "reading検証のpacket captureがinstallされる");
            player.discard();
            return;
        }
        packets.clearPackets();
        net.minecraft.world.item.ItemStack plainBook = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WRITTEN_BOOK);
        com.understory.music.ReadingMusicService.noteWrittenBookOpened(player, plainBook);
        check.expect(packets.readingContexts().isEmpty(),
                "componentを持たないarbitrary written bookではreading contextを送らない");
        // 掲示板・guidebook・名付け台は検出経路へ接続しない——OpenBookPayload自体へformを載せない設計の確認
        String openBookPayload = readSource(null, "mod/src/main/java/com/understory/network/OpenBookPayload.java");
        check.expect(!openBookPayload.contains("reading_form") && !openBookPayload.contains("readingForm"),
                "OpenBookPayloadへreading formを載せない設計が保たれる（掲示板・名付け台を音楽化しない）");
        player.discard();
    }

    private static VerificationPlayers.CapturingPackets packets(ServerPlayer player) {
        return (VerificationPlayers.CapturingPackets) player.connection;
    }

    private static String readSource(MinecraftServer server, String relative) {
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
