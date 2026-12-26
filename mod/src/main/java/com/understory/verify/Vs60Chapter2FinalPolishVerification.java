package com.understory.verify;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.understory.TheUnderstory;
import com.understory.attachment.PlayerChapterStates;
import com.understory.attachment.PlayerMeasurementState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.chapter.ChapterGateService;
import com.understory.chapter.ChapterProgressData;
import com.understory.content.ReefLayoutDefinitions;
import com.understory.content.UnderstoryContentManager;
import com.understory.encounter.MoonWolfData;
import com.understory.encounter.MoonWolfService;
import com.understory.encounter.UnreadShipEncounterData;
import com.understory.encounter.UnreadShipEncounterService;
import com.understory.letter.LetterOpeningService;
import com.understory.letter.SealedLetterEntity;
import com.understory.letter.UnreadHarborFogService;
import com.understory.measurement.MeasurementContent;
import com.understory.measurement.MeasurementEvents;
import com.understory.measurement.MeasurementGameplayService;
import com.understory.measurement.MeasurementService;
import com.understory.network.MeasurementClientEventPayload;
import com.understory.network.MeasurementClientHelloPayload;
import com.understory.network.MeasurementControlPayload;
import com.understory.sound.AmbientAudioService;
import com.understory.sound.UnderstorySoundEvents;
import com.understory.sound.UnreadHarborAmbienceService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.registration.ChannelAttributes;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** VS-60：Chapter 2の音・measurement・マルチ・性能scene・視覚多重化の統合検証。 */
public final class Vs60Chapter2FinalPolishVerification {
    private static final String CH01 = ChapterProgressData.CHAPTER01_CANONICAL;
    private static final String CH02 = UnreadHarborFogService.CHAPTER_ID;
    private static final UUID SORTING_PLAYER = UUID.fromString("60606060-6060-4060-8060-606060606001");
    private static final UUID CARGO_PLAYER = UUID.fromString("60606060-6060-4060-8060-606060606002");
    private static final UUID SHIP_PLAYER = UUID.fromString("60606060-6060-4060-8060-606060606003");
    private static final UUID OUTSIDE_PLAYER = UUID.fromString("60606060-6060-4060-8060-606060606004");
    private static final ResourceLocation REEF = ResourceLocation.fromNamespaceAndPath("understory", "unread_harbor");
    private static final List<String> PAPER_ANCHORS = List.of(
            "fog_gate", "pier_cargo_mountain", "sorting_return_mail_section", "harbor_town_center", "harbor_warehouse_front");

    private static boolean started;
    private static boolean finished;
    private static boolean fatal;
    private static boolean measurementActive;
    private static boolean secondMomentChecked;
    private static boolean bossVisualSmokeChecked;
    private static VerificationChecker check;
    private static ServerPlayer sortingPlayer;
    private static ServerPlayer cargoPlayer;
    private static ServerPlayer shipPlayer;
    private static ServerPlayer outsidePlayer;

    private Vs60Chapter2FinalPolishVerification() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs60verify", "false")) || finished) {
            return;
        }
        MinecraftServer server = event.getServer();
        int tick = server.getTickCount();
        if (!started && tick >= 20) {
            started = true;
            start(server);
        }
        if (!started || finished) {
            return;
        }
        if (fatal && tick >= 21) {
            finish(server);
            return;
        }
        if (measurementActive && tick == 105) {
            verifySecondMomentAndSceneFallback(server);
            verifyDeferredBossVisualSmoke(server);
        }
        if ((!measurementActive && tick >= 45) || (measurementActive && tick >= 125)) {
            finish(server);
        }
    }

    private static void start(MinecraftServer server) {
        check = new VerificationChecker("VS-60", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
        measurementActive = MeasurementService.of(server).isActive();
        try {
            if ("first".equals(System.getProperty("understory.restartRegressionPhase", ""))) {
                writeRestartFixture(server);
                fatal = true;
                return;
            }
            if ("restart".equals(System.getProperty("understory.restartRegressionPhase", ""))) {
                verifyRestartPersistence(server);
                fatal = true;
                return;
            }
            ServerLevel level = country(server);
            verifyStaticDefinitions();
            setupPlayers(server, level);
            verifyAmbientBedsAndMusic(server, level);
            verifyWhistle(server, level);
            verifyPaperDrift(level);
            verifyMixedClearGate(server);
            verifyHarborScenes(server, level);
            if (!measurementActive) {
                verifyBossVisualSmoke(server, level);
                bossVisualSmokeChecked = true;
            }
            if (measurementActive) {
                evaluateMoment(sortingPlayer);
                check.expect(firedMoments(sortingPlayer).contains("M-02-18"),
                        "M-02-18がsorting_return_mail_section滞留で個別に一度だけ発火する");
                evaluateMoment(sortingPlayer);
                check.expect(firedMoments(sortingPlayer).contains("M-02-18"),
                        "M-02-18の再評価はpersistent dedupで二重化しない");
            }
        } catch (Exception exception) {
            fatal = true;
            check.expect(false, "VS-60 fixture/検証で例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-60] setup exception", exception);
        }
    }

    private static void setupPlayers(MinecraftServer server, ServerLevel level) {
        sortingPlayer = addPlayer(server, level, SORTING_PLAYER, "vs60_sorting", anchor("sorting_return_mail_section"));
        cargoPlayer = addPlayer(server, level, CARGO_PLAYER, "vs60_cargo", anchor("pier_cargo_mountain"));
        shipPlayer = addPlayer(server, level, SHIP_PLAYER, "vs60_ship", anchor("ship_deck_core"));
        outsidePlayer = addPlayer(server, level, OUTSIDE_PLAYER, "vs60_outside", new BlockPos(-78, 65, 8));
        MeasurementService service = MeasurementService.of(server);
        if (service.isActive()) {
            for (ServerPlayer player : List.of(sortingPlayer, cargoPlayer, shipPlayer, outsidePlayer)) {
                ChannelAttributes.getOrCreateAdHocChannels(player.connection.getConnection()).add(MeasurementControlPayload.TYPE.id());
                ChannelAttributes.getOrCreateAdHocChannels(player.connection.getConnection()).add(MeasurementClientEventPayload.TYPE.id());
                service.handlePlayerLogin(player);
                service.handleClientHello(player, new MeasurementClientHelloPayload("off", "", 8, true, "none", false));
            }
        }
        UnreadHarborAmbienceService.clearVerificationState();
        UnreadHarborAmbienceService.tickPlayerForVerification(sortingPlayer, level, 50L);
    }

    private static ServerPlayer addPlayer(MinecraftServer server, ServerLevel level, UUID uuid, String name, BlockPos pos) {
        ServerPlayer player = VerificationPlayers.realPlayer(level, uuid, name);
        player.setPos(pos.getX() + 0.5D, pos.getY() + 1.0D, pos.getZ() + 0.5D);
        level.addNewPlayer(player);
        registerInPlayerList(server, player);
        return player;
    }

    private static void verifyStaticDefinitions() {
        for (String path : List.of(
                "ambient.wave_harbor.bed", "world.whistle.far", "world.paper.drift", "music.theme.02",
                "event.letter.peel", "mob.letters.swarm", "mob.ship.sail", "mob.letter.storm", "mob.mailbag.throw", "event.letter.final")) {
            check.expect(BuiltInRegistries.SOUND_EVENT.containsKey(ResourceLocation.fromNamespaceAndPath("understory", path)),
                    "Chapter2音がSoundEvent registryへある: " + path);
        }
        JsonObject sounds = resourceJson("/assets/understory/sounds.json");
        JsonObject ja = resourceJson("/assets/understory/lang/ja_jp.json");
        check.expect(sounds != null && ja != null, "sounds.jsonとja_jp.jsonを検証classpathから読める");
        if (sounds != null && ja != null) {
            check.expect(soundEntry(sounds, "ambient.wave_harbor.bed", "ambient", false, "subtitles.understory.wave_harbor_bed")
                            && soundEntry(sounds, "world.whistle.far", "ambient", false, "subtitles.understory.whistle_far")
                            && soundEntry(sounds, "world.paper.drift", "block", false, "subtitles.understory.paper_drift")
                            && soundEntry(sounds, "music.theme.02", "music", true, null)
                            && soundEntry(sounds, "event.letter.peel", "hostile", false, "subtitles.understory.letter_peel")
                            && soundEntry(sounds, "event.letter.final", "block", false, "subtitles.understory.letter_final"),
                    "Chapter2音のcategory/stream/subtitle定義が正典形になっている");
            check.expect("波：砕ける".equals(ja.get("subtitles.understory.wave_harbor_bed").getAsString())
                            && "汽笛：遠くで鳴る".equals(ja.get("subtitles.understory.whistle_far").getAsString())
                            && "手紙：擦れる".equals(ja.get("subtitles.understory.paper_drift").getAsString())
                            && "紙：舞う".equals(ja.get("subtitles.understory.letter_storm").getAsString())
                            && "郵袋：飛ぶ".equals(ja.get("subtitles.understory.mailbag_throw").getAsString()),
                    "重要音の日本語字幕名がdocs/19正典と一致する");
        }
        for (String resource : List.of(
                "/assets/understory/sounds/ambient/wave_harbor_bed.ogg",
                "/assets/understory/sounds/world/whistle_far.ogg",
                "/assets/understory/sounds/world/paper_drift.ogg",
                "/assets/understory/sounds/music/theme_02.ogg")) {
            check.expect(Vs60Chapter2FinalPolishVerification.class.getResource(resource) != null,
                    "音ファイルがmod resourceへ入っている: " + resource);
        }
        MeasurementContent.MomentTrigger trigger = MeasurementContent.trigger("M-02-18").orElse(null);
        VerificationChecker.expectMeasurementCatalogState(check,
                trigger != null
                        && "anchor_proximity".equals(trigger.type())
                        && "sorting_return_mail_section".equals(trigger.anchor())
                        && trigger.radius() == 8.0D
                        && trigger.dwellTicks() == 20
                        && "individual".equals(trigger.layer())
                        && "c209".equals(trigger.owner())
                        && MeasurementContent.implementedTriggers().contains(trigger),
                trigger != null,
                "M-02-18がc209 ownerのindividual anchor triggerとしてruntimeへ接続される",
                "measurement登録境界外ではM-02-18 trigger catalogを読み込まない");
        Map<String, String> owners = Map.ofEntries(
                Map.entry("M-02-1", "c204"), Map.entry("M-02-2", "c204"), Map.entry("M-02-3", "c204"),
                Map.entry("M-02-4", "c205"), Map.entry("M-02-5", "c205"), Map.entry("M-02-6", "c205"),
                Map.entry("M-02-7", "c205"), Map.entry("M-02-8", "c205"), Map.entry("M-02-9", "c205"), Map.entry("M-02-10", "c205"),
                Map.entry("M-02-11", "c206"), Map.entry("M-02-12", "c206"), Map.entry("M-02-13", "c206"), Map.entry("M-02-14", "c206"),
                Map.entry("M-02-15", "c207"), Map.entry("M-02-16", "c207"), Map.entry("M-02-17", "c208"), Map.entry("M-02-18", "c209"));
        boolean chain = true;
        boolean anyChainTrigger = false;
        for (Map.Entry<String, String> row : owners.entrySet()) {
            MeasurementContent.MomentTrigger moment = MeasurementContent.trigger(row.getKey()).orElse(null);
            anyChainTrigger |= moment != null;
            chain &= moment != null && row.getValue().equals(moment.owner()) && MeasurementContent.implementedTriggers().contains(moment);
        }
        VerificationChecker.expectMeasurementCatalogState(check,
                chain,
                anyChainTrigger,
                "measurement trigger catalogが到着→開封→boss→結末→返信→羅針盤→集配所までowner一致で揃う",
                "measurement登録境界外ではChapter2 measurement trigger catalogを読み込まない");
    }

    private static boolean soundEntry(JsonObject sounds, String id, String category, boolean stream, String subtitle) {
        if (!sounds.has(id)) {
            return false;
        }
        JsonObject entry = sounds.getAsJsonObject(id);
        if (!category.equals(entry.get("category").getAsString())) {
            return false;
        }
        boolean actualStream = entry.getAsJsonArray("sounds").get(0).getAsJsonObject().get("stream").getAsBoolean();
        if (actualStream != stream) {
            return false;
        }
        if (subtitle == null) {
            return !entry.has("subtitle");
        }
        return entry.has("subtitle") && subtitle.equals(entry.get("subtitle").getAsString());
    }

    private static void verifyAmbientBedsAndMusic(MinecraftServer server, ServerLevel level) {
        ResourceLocation harborBed = soundId(UnderstorySoundEvents.AMBIENT_WAVE_HARBOR_BED.get());
        ResourceLocation waveBed = soundId(UnderstorySoundEvents.AMBIENT_WAVE_RASPY_BED.get());
        ResourceLocation forestBed = soundId(UnderstorySoundEvents.AMBIENT_FOREST_MOON_BED.get());
        ResourceLocation theme02 = soundId(UnderstorySoundEvents.MUSIC_THEME_02.get());
        ResourceLocation boss01 = soundId(UnderstorySoundEvents.MUSIC_BOSS_01_LOOP.get());

        int harborBefore = soundCount(sortingPlayer, harborBed);
        AmbientAudioService.clearVerificationReservations();
        AmbientAudioService.tickPlayerForVerification(sortingPlayer, level, 1_000L);
        check.expect(soundCount(sortingPlayer, harborBed) == harborBefore + 1,
                "港reef IDのplayerへwave_harbor.bedが出る");

        ServerPlayer beach = VerificationPlayers.realPlayer(level, UUID.randomUUID(), "vs60_beach");
        beach.setPos(-78.5D, 66.0D, 8.5D);
        AmbientAudioService.clearVerificationReservations();
        AmbientAudioService.tickPlayerForVerification(beach, level, 1_000L);
        check.expect(soundCount(beach, waveBed) == 1, "漂着浜では従来の波床が退行しない");

        ServerPlayer forest = VerificationPlayers.realPlayer(level, UUID.randomUUID(), "vs60_forest");
        forest.setPos(370.5D, 71.0D, -14.5D);
        AmbientAudioService.clearVerificationReservations();
        AmbientAudioService.tickPlayerForVerification(forest, level, 1_000L);
        check.expect(soundCount(forest, forestBed) == 1, "月の林では従来の林床が退行しない");

        ResourceLocation theme02Track = ResourceLocation.fromNamespaceAndPath("understory", "theme02");
        com.understory.music.MusicDirectionService.clearVerificationState();
        com.understory.music.MusicDirectionService.bringForwardExplorationCandidateForVerification(sortingPlayer.getUUID(), 1_000L);
        com.understory.music.MusicDirectionService.tickPlayerForVerification(sortingPlayer, level, 1_000L);
        com.understory.network.MusicDirectionSyncPayload themeDirection = packets(sortingPlayer).lastMusicDirection();
        check.expect(themeDirection != null && themeDirection.trackId().isPresent()
                        && themeDirection.trackId().get().equals(theme02Track)
                        && themeDirection.sceneOrdinal() == com.understory.music.MusicDirectionService.Scene.EXPLORATION.ordinal(),
                "港内でmusic.theme.02がdirection payloadの探索episodeとして選ばれる");
        int harborBedAtThemeStart = soundCount(sortingPlayer, harborBed);
        AmbientAudioService.clearVerificationReservations();
        AmbientAudioService.tickPlayerForVerification(sortingPlayer, level, 1_600L);
        AmbientAudioService.tickPlayerForVerification(sortingPlayer, level, 2_000L);
        check.expect(soundCount(sortingPlayer, harborBed) == harborBedAtThemeStart,
                "music.theme.02のepisode占有中は港の床を重ねない");
        // episodeの自然終了（catalogのtheme02 BODY duration経過）で床へ戻る
        long episodeEndsAt = com.understory.music.MusicDirectionService.explorationEpisodeEndsAtForVerification(sortingPlayer.getUUID());
        check.expect(episodeEndsAt > 1_000L, "theme02 episodeに有限の終了時刻がある");
        com.understory.music.MusicDirectionService.tickPlayerForVerification(sortingPlayer, level, episodeEndsAt + 20L);
        check.expect(!com.understory.music.MusicDirectionService.theme02EpisodeOccupied(sortingPlayer.getUUID()),
                "theme02 episodeは自然終了で占有を解く");
        AmbientAudioService.tickPlayerForVerification(sortingPlayer, level, episodeEndsAt + 220L);
        check.expect(soundCount(sortingPlayer, harborBed) == harborBedAtThemeStart + 1,
                "music.theme.02終了後は港の床へ戻る");

        ChapterProgressData.ChapterRecord chapter1 = ChapterProgressData.get(server).chapter(CH01);
        String priorEnding = chapter1.ending;
        boolean priorEffects = chapter1.worldEffectsApplied;
        chapter1.worldEffectsApplied = true;
        beach.setPos(-78.5D, 66.0D, 8.5D);
        com.understory.music.MusicDirectionService.clearVerificationState();
        com.understory.music.MusicDirectionService.bringForwardExplorationCandidateForVerification(beach.getUUID(), 4_000L);
        com.understory.music.MusicDirectionService.tickPlayerForVerification(beach, level, 4_000L);
        com.understory.network.MusicDirectionSyncPayload villageDirection = packets(beach).lastMusicDirection();
        check.expect(villageDirection != null && villageDirection.trackId().isPresent()
                        && villageDirection.trackId().get().equals(ResourceLocation.fromNamespaceAndPath("understory", "village")),
                "救出後村では村楽曲の優先順位が退行しない");
        chapter1.ending = priorEnding;
        chapter1.worldEffectsApplied = priorEffects;

        MoonWolfData wolf = MoonWolfService.data(server);
        wolf.state(MoonWolfData.CombatState.ENGAGED);
        wolf.addParticipant(SHIP_PLAYER);
        com.understory.music.MusicDirectionService.clearVerificationState();
        // epochの立ち上がりを観測させてから開戦直後を評価する——rising edgeでentry=STARTになる
        com.understory.music.MusicDirectionService.tickPlayerForVerification(shipPlayer, level, 5_000L);
        com.understory.network.MusicDirectionSyncPayload bossDirection = packets(shipPlayer).lastMusicDirection();
        check.expect(bossDirection != null
                        && bossDirection.sceneOrdinal() == com.understory.music.MusicDirectionService.Scene.BOSS_COMBAT.ordinal()
                        && bossDirection.trackId().isPresent()
                        && bossDirection.trackId().get().equals(ResourceLocation.fromNamespaceAndPath("understory", "boss01")),
                "Chapter1 boss参加者ではboss楽曲が港主題へ優先する");
        wolf.state(MoonWolfData.CombatState.PATROL);
        wolf.clearParticipants();

        UnreadShipEncounterData data = UnreadShipEncounterService.data(server);
        data.state(UnreadShipEncounterData.EncounterState.P1);
        data.addParticipant(SHIP_PLAYER);
        com.understory.music.MusicDirectionService.clearVerificationState();
        ResourceLocation boss02Track = ResourceLocation.fromNamespaceAndPath("understory", "boss02");
        // restart相当——戦闘中に初めて観測したepochは過去完了扱いでentry=STARTへ戻さない（docs/80 §8.3）
        com.understory.music.MusicDirectionService.tickPlayerForVerification(shipPlayer, level, 2_100L);
        com.understory.network.MusicDirectionSyncPayload restartDirection = packets(shipPlayer).lastMusicDirection();
        check.expect(restartDirection != null
                        && restartDirection.sceneOrdinal() == com.understory.music.MusicDirectionService.Scene.BOSS_COMBAT.ordinal()
                        && restartDirection.trackId().isPresent()
                        && restartDirection.trackId().get().equals(boss02Track)
                        && restartDirection.entryModeOrdinal() == com.understory.music.MusicDirectionService.EntryMode.RESUME.ordinal(),
                "座礁船combat中の初回観測はboss02のBOSS_COMBATでentry=RESUME（restartでintroが鳴り直らない）");
        // 巻き戻し（IDLE）でepochは終わり、再開戦はintro付きSTARTで始まる
        data.state(UnreadShipEncounterData.EncounterState.IDLE);
        com.understory.music.MusicDirectionService.tickPlayerForVerification(shipPlayer, level, 2_120L);
        data.state(UnreadShipEncounterData.EncounterState.P1);
        com.understory.music.MusicDirectionService.tickPlayerForVerification(shipPlayer, level, 2_140L);
        com.understory.network.MusicDirectionSyncPayload ch2Direction = packets(shipPlayer).lastMusicDirection();
        check.expect(ch2Direction != null
                        && ch2Direction.sceneOrdinal() == com.understory.music.MusicDirectionService.Scene.BOSS_COMBAT.ordinal()
                        && ch2Direction.trackId().isPresent()
                        && ch2Direction.trackId().get().equals(boss02Track)
                        && ch2Direction.entryModeOrdinal() == com.understory.music.MusicDirectionService.EntryMode.START.ordinal(),
                "座礁船の開戦はboss02のBOSS_COMBATでentry=START——空track移行形は削除された");
        int combatSerial = ch2Direction.episodeSerial();
        // P2→P3_OPENで状態は変わらない（docs/80 §10.3）
        data.state(UnreadShipEncounterData.EncounterState.P2);
        com.understory.music.MusicDirectionService.tickPlayerForVerification(shipPlayer, level, 2_160L);
        data.state(UnreadShipEncounterData.EncounterState.P3_OPEN);
        com.understory.music.MusicDirectionService.tickPlayerForVerification(shipPlayer, level, 2_180L);
        com.understory.network.MusicDirectionSyncPayload p3Direction = packets(shipPlayer).lastMusicDirection();
        check.expect(p3Direction != null
                        && p3Direction.sceneOrdinal() == com.understory.music.MusicDirectionService.Scene.BOSS_COMBAT.ordinal()
                        && p3Direction.trackId().isPresent()
                        && p3Direction.trackId().get().equals(boss02Track)
                        && p3Direction.episodeSerial() == combatSerial,
                "P2からP3_OPENへ進んでもboss02のcombat状態とepisode serialは変わらない");
        // intermissionは同じengagementの一部——復帰後もserial不変（docs/80 §8.3）
        data.state(UnreadShipEncounterData.EncounterState.INTERMISSION);
        com.understory.music.MusicDirectionService.tickPlayerForVerification(shipPlayer, level, 2_200L);
        com.understory.network.MusicDirectionSyncPayload intermissionDirection = packets(shipPlayer).lastMusicDirection();
        check.expect(intermissionDirection != null
                        && intermissionDirection.sceneOrdinal() == com.understory.music.MusicDirectionService.Scene.BOSS_INTERMISSION.ordinal()
                        && intermissionDirection.trackId().isEmpty(),
                "座礁船intermissionは空trackのBOSS_INTERMISSION");
        data.state(UnreadShipEncounterData.EncounterState.P2);
        com.understory.music.MusicDirectionService.tickPlayerForVerification(shipPlayer, level, 2_220L);
        com.understory.network.MusicDirectionSyncPayload resumeDirection = packets(shipPlayer).lastMusicDirection();
        check.expect(resumeDirection != null
                        && resumeDirection.sceneOrdinal() == com.understory.music.MusicDirectionService.Scene.BOSS_COMBAT.ordinal()
                        && resumeDirection.episodeSerial() == combatSerial
                        && resumeDirection.entryModeOrdinal() == com.understory.music.MusicDirectionService.EntryMode.RESUME.ordinal(),
                "intermission跨ぎのcombat復帰は同じepisode（serial不変）でentry=RESUME");
        // 途中合流——combat中にarenaへ入ったwitnessはboss02をentry=RESUMEで受け取る
        ServerPlayer lateJoiner = addPlayer(server, level, UUID.randomUUID(), "vs60_ship_late", anchor("ship_deck_core"));
        com.understory.music.MusicDirectionService.tickPlayerForVerification(lateJoiner, level, 2_220L);
        com.understory.network.MusicDirectionSyncPayload lateDirection = packets(lateJoiner).lastMusicDirection();
        check.expect(lateDirection != null
                        && lateDirection.sceneOrdinal() == com.understory.music.MusicDirectionService.Scene.BOSS_COMBAT.ordinal()
                        && lateDirection.trackId().isPresent()
                        && lateDirection.trackId().get().equals(boss02Track)
                        && lateDirection.entryModeOrdinal() == com.understory.music.MusicDirectionService.EntryMode.RESUME.ordinal(),
                "途中合流者はboss02をentry=RESUMEで受け取る（introは鳴らない）");
        // COMPLETEDでoutroへ移行——すぐ探索へは戻らない（docs/80 §8.4）
        data.state(UnreadShipEncounterData.EncounterState.COMPLETED);
        com.understory.music.MusicDirectionService.tickPlayerForVerification(shipPlayer, level, 2_240L);
        com.understory.network.MusicDirectionSyncPayload outroDirection = packets(shipPlayer).lastMusicDirection();
        check.expect(outroDirection != null
                        && outroDirection.sceneOrdinal() == com.understory.music.MusicDirectionService.Scene.BOSS_OUTRO.ordinal()
                        && outroDirection.trackId().isPresent()
                        && outroDirection.trackId().get().equals(boss02Track)
                        && outroDirection.episodeSerial() != combatSerial,
                "座礁船COMPLETEDでboss02のoutro episodeへ移行する");
        long outroStartedAt = com.understory.music.MusicDirectionService.outroStartedAtForVerification("unread_ship");
        long outroEndsAt = com.understory.music.MusicDirectionService.outroEndsAtForVerification("unread_ship");
        check.expect(outroStartedAt == 2_240L && outroEndsAt == 2_240L + 200L,
                "座礁船outro runtimeはCOMPLETED遷移時刻からcatalog長さ（200tick）");
        int outroSerial = outroDirection.episodeSerial();
        com.understory.music.MusicDirectionService.tickPlayerForVerification(shipPlayer, level, 2_300L);
        com.understory.network.MusicDirectionSyncPayload midOutro = packets(shipPlayer).lastMusicDirection();
        check.expect(midOutro != null
                        && midOutro.sceneOrdinal() == com.understory.music.MusicDirectionService.Scene.BOSS_OUTRO.ordinal()
                        && midOutro.episodeSerial() == outroSerial
                        && midOutro.episodeElapsedTicks() == 60,
                "outro中はserial不変でelapsedが進む");
        // outro終了後は探索へ戻る
        com.understory.music.MusicDirectionService.bringForwardExplorationCandidateForVerification(shipPlayer.getUUID(), 6_000L);
        com.understory.music.MusicDirectionService.tickPlayerForVerification(shipPlayer, level, outroEndsAt + 20L);
        com.understory.network.MusicDirectionSyncPayload completedDirection = packets(shipPlayer).lastMusicDirection();
        check.expect(completedDirection != null
                        && completedDirection.sceneOrdinal() == com.understory.music.MusicDirectionService.Scene.EXPLORATION.ordinal(),
                "座礁船outro終了後は探索状態へ戻る");
        data.state(UnreadShipEncounterData.EncounterState.IDLE);
        com.understory.music.MusicDirectionService.tickPlayerForVerification(shipPlayer, level, outroEndsAt + 40L);
    }

    private static void verifyWhistle(MinecraftServer server, ServerLevel level) {
        ResourceLocation whistle = soundId(UnderstorySoundEvents.WORLD_WHISTLE_FAR.get());
        UnreadHarborAmbienceService.clearVerificationState();
        UnreadHarborAmbienceService.tickPlayerForVerification(sortingPlayer, level, 1_000L);
        int sortingBefore = soundCount(sortingPlayer, whistle);
        int cargoBefore = soundCount(cargoPlayer, whistle);
        int outsideBefore = soundCount(outsidePlayer, whistle);
        UnreadHarborAmbienceService.setWhistleNextAtForVerification(1_300L);
        UnreadHarborAmbienceService.tickPlayerForVerification(sortingPlayer, level, 1_300L);
        check.expect(soundCount(sortingPlayer, whistle) == sortingBefore + 1
                        && soundCount(cargoPlayer, whistle) == cargoBefore + 1
                        && soundCount(outsidePlayer, whistle) == outsideBefore,
                "港内2人へ同じ発火機会の汽笛が届き港外playerへは出ない");
        float farVolume = packets(cargoPlayer).lastSoundVolume(whistle);
        float farPitch = packets(cargoPlayer).lastSoundPitch(whistle);

        ChapterProgressData.get(server).chapter(CH02).worldEffectsApplied = true;
        UnreadHarborAmbienceService.setWhistleNextAtForVerification(1_400L);
        UnreadHarborAmbienceService.tickPlayerForVerification(sortingPlayer, level, 1_400L);
        float rescuedVolume = packets(cargoPlayer).lastSoundVolume(whistle);
        float rescuedPitch = packets(cargoPlayer).lastSoundPitch(whistle);
        check.expect(rescuedVolume > farVolume && rescuedPitch > farPitch,
                "救出後の汽笛が同じSEで音量とpitchの近さへ変わる far=" + farVolume + "/" + farPitch
                        + " rescued=" + rescuedVolume + "/" + rescuedPitch);
    }

    private static void verifyPaperDrift(ServerLevel level) {
        ResourceLocation paper = soundId(UnderstorySoundEvents.WORLD_PAPER_DRIFT.get());
        long now = 2_000L;
        for (String anchorName : PAPER_ANCHORS) {
            BlockPos pos = anchor(anchorName);
            sortingPlayer.setPos(pos.getX() + 0.5D, pos.getY() + 1.0D, pos.getZ() + 0.5D);
            UnreadHarborAmbienceService.setPaperCooldownForVerification(anchorName, Long.MIN_VALUE);
            int before = soundCount(sortingPlayer, paper);
            UnreadHarborAmbienceService.tickPlayerForVerification(sortingPlayer, level, now);
            check.expect(soundCount(sortingPlayer, paper) == before + 1
                            && packets(sortingPlayer).lastSoundPacket() != null,
                    "紙擦れ音源で定位paper.driftが出る: " + anchorName);
            UnreadHarborAmbienceService.tickPlayerForVerification(sortingPlayer, level, now + 1L);
            check.expect(soundCount(sortingPlayer, paper) == before + 1,
                    "paper.driftが音源cooldown中に連発しない: " + anchorName);
            now += 10L;
        }
        sortingPlayer.setPos(anchor("sorting_return_mail_section").getX() + 0.5D,
                anchor("sorting_return_mail_section").getY() + 1.0D,
                anchor("sorting_return_mail_section").getZ() + 0.5D);
    }

    private static void verifyMixedClearGate(MinecraftServer server) {
        ReefLayoutDefinitions.Position sorting = position("sorting_return_mail_section");
        PlayerChapterStates.update(sortingPlayer, state -> state.updateChapter(CH02,
                chapter -> chapter.withPersonalRecord("witness", "read_and_deliver")));
        boolean suppressedBefore = ChapterGateService.isContentSuppressed(server, CH02, sorting);
        bindChapter(server, CH01);
        boolean suppressedAfter = ChapterGateService.isContentSuppressed(server, CH02, sorting);
        check.expect(suppressedBefore && !suppressedAfter
                        && PlayerChapterStates.get(sortingPlayer).chapter(CH02).recordWritten()
                        && !PlayerChapterStates.get(cargoPlayer).chapter(CH02).recordWritten(),
                "個人recordの有無が混在してもgate/コンテンツ抑制は共有recordだけで切り替わる");
        // 共有recordの切替だけを同tick内で確かめたら、measurement最初の100tick窓まではlockedへ戻す。
        // 戻さないとship scene計測前に実server tickがbossを自動起動し、explicit "boss"がchapter02_shipを隠す。
        ChapterProgressData.ChapterRecord shared = ChapterProgressData.get(server).chapter(CH01);
        shared.ending = "";
        shared.worldEffectsApplied = false;
    }

    private static void verifyHarborScenes(MinecraftServer server, ServerLevel level) {
        MeasurementService service = MeasurementService.of(server);
        if (!service.isActive()) {
            check.expect(service.activeSceneTag(sortingPlayer) == null,
                    "measurement inactive時は港performance sceneを残さない");
            return;
        }
        UnreadHarborAmbienceService.tickPlayerForVerification(sortingPlayer, level, 3_000L);
        check.expect("chapter02_fog_max".equals(service.activeSceneTag(sortingPlayer)),
                "sorting officeのdensity3未clearへchapter02_fog_maxが出る actual=" + service.activeSceneTag(sortingPlayer));
        check.expect("chapter02_cargo_mountain".equals(service.activeSceneTag(cargoPlayer)),
                "貨物山へchapter02_cargo_mountainが出る actual=" + service.activeSceneTag(cargoPlayer));
        check.expect("chapter02_ship".equals(service.activeSceneTag(shipPlayer)),
                "座礁船arenaへchapter02_shipが出る actual=" + service.activeSceneTag(shipPlayer));

        service.noteScene(cargoPlayer, "boss", 10_000L);
        UnreadHarborAmbienceService.tickPlayerForVerification(cargoPlayer, level, 3_010L);
        check.expect("boss".equals(service.activeSceneTag(cargoPlayer)),
                "bossのexplicit sceneを港sceneが上書きしない");
        service.clearScene(cargoPlayer, "boss");
        UnreadHarborAmbienceService.tickPlayerForVerification(cargoPlayer, level, 3_020L);
        check.expect("chapter02_cargo_mountain".equals(service.activeSceneTag(cargoPlayer)),
                "explicit scene解除後は港sceneへ戻る");
        service.noteScene(cargoPlayer, "ending", 10_000L);
        UnreadHarborAmbienceService.tickPlayerForVerification(cargoPlayer, level, 3_021L);
        check.expect("ending".equals(service.activeSceneTag(cargoPlayer)),
                "endingのexplicit sceneを港sceneが上書きしない");
        service.clearScene(cargoPlayer, "ending");
        UnreadHarborAmbienceService.tickPlayerForVerification(cargoPlayer, level, 3_022L);

        BlockPos cargoAnchor = anchor("pier_cargo_mountain");
        cargoPlayer.setPos(410.5D, cargoAnchor.getY() + 1.0D, -99.5D);
        UnreadHarborAmbienceService.tickPlayerForVerification(cargoPlayer, level, 3_025L);
        check.expect("chapter02_cargo_mountain".equals(service.activeSceneTag(cargoPlayer)),
                "貨物地区の歩行高さではchapter02_cargo_mountainが出る");
        cargoPlayer.setPos(410.5D, cargoAnchor.getY() + 101.0D, -99.5D);
        UnreadHarborAmbienceService.tickPlayerForVerification(cargoPlayer, level, 3_026L);
        check.expect(service.activeSceneTag(cargoPlayer) == null,
                "貨物地区の垂直範囲を外れるとchapter02_cargo_mountainが残らない");
        cargoPlayer.setPos(cargoAnchor.getX() + 0.5D, cargoAnchor.getY() + 1.0D, cargoAnchor.getZ() + 0.5D);
        UnreadHarborAmbienceService.tickPlayerForVerification(cargoPlayer, level, 3_027L);

        ServerPlayer departed = addPlayer(server, level, UUID.randomUUID(), "vs60_departed", anchor("sorting_return_mail_section"));
        UnreadHarborAmbienceService.tickPlayerForVerification(sortingPlayer, level, 3_030L);
        check.expect(UnreadHarborAmbienceService.hasWhistleEligibilityForVerification(departed.getUUID()),
                "港滞在中のplayerへwhistle eligibilityができる");
        level.removePlayerImmediately(departed, net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
        UnreadHarborAmbienceService.tickPlayerForVerification(sortingPlayer, level, 3_040L);
        check.expect(!UnreadHarborAmbienceService.hasWhistleEligibilityForVerification(departed.getUUID())
                        && !UnreadHarborAmbienceService.hasHarborSceneForVerification(departed.getUUID()),
                "国次元を離れたplayerのambient/performance runtimeが残らない");
        unregisterFromPlayerList(server, departed);
    }

    private static void verifyBossVisualSmoke(MinecraftServer server, ServerLevel level) {
        bindChapter(server, CH01);
        resetEncounter(server);
        loadArenaChunks(level);
        int particlesBefore = packets(shipPlayer).particlePacketCount();
        advance(server, 1);
        UnreadShipEncounterData data = UnreadShipEncounterService.data(server);
        int particlesAtStart = packets(shipPlayer).particlePacketCount();
        check.expect(data.state() == UnreadShipEncounterData.EncounterState.ENGAGED
                        && particlesAtStart > particlesBefore,
                "帆telegraph開始で音だけでなく粒子panelが出る");
        advance(server, 5);
        check.expect(packets(shipPlayer).particlePacketCount() > particlesAtStart,
                "帆telegraphの粒子が予備tick中も出る");
        advance(server, 25);
        int initialArmor = armorCount(level);
        check.expect(data.state() == UnreadShipEncounterData.EncounterState.P1
                        && initialArmor == 12
                        && cargoBlockadeCount(level) > 0,
                "boss開始で12枚の装甲visualと物理貨物封鎖ができる armor=" + initialArmor
                        + " cargo=" + cargoBlockadeCount(level));

        completeBossLetters(level, 10);
        advance(server, 2);
        int afterP1Armor = armorCount(level);
        check.expect(data.state() == UnreadShipEncounterData.EncounterState.P2
                        && afterP1Armor < initialArmor,
                "装甲visualが進行で減る initial=" + initialArmor + " after=" + afterP1Armor);

        int particlesBeforeP3 = packets(shipPlayer).particlePacketCount();
        completeBossLetters(level, 15);
        advance(server, 2);
        check.expect(data.state() == UnreadShipEncounterData.EncounterState.P3_OPEN
                        && cargoBlockadeCount(level) == 0
                        && packets(shipPlayer).particlePacketCount() > particlesBeforeP3,
                "P3開放で物理封鎖が開き粒子が出る cargo=" + cargoBlockadeCount(level));
    }

    private static void completeBossLetters(ServerLevel level, int count) {
        for (int i = 0; i < count; i++) {
            SealedLetterEntity letter = new SealedLetterEntity(com.understory.foreign.UnderstoryEntities.SEALED_LETTER.get(), level);
            letter.configureBossSupply(1);
            letter.setPos(shipPlayer.getX(), shipPlayer.getY(), shipPlayer.getZ());
            level.addFreshEntity(letter);
            LetterOpeningService.completeForVerification(shipPlayer, letter);
        }
    }

    private static void verifySecondMomentAndSceneFallback(MinecraftServer server) {
        if (secondMomentChecked || !measurementActive) {
            return;
        }
        secondMomentChecked = true;
        try {
            MeasurementService service = MeasurementService.of(server);
            BlockPos outside = new BlockPos(-78, 65, 8);
            cargoPlayer.setPos(outside.getX() + 0.5D, outside.getY() + 1.0D, outside.getZ() + 0.5D);
            UnreadHarborAmbienceService.tickPlayerForVerification(cargoPlayer, country(server), 4_000L);
            check.expect(service.activeSceneTag(cargoPlayer) == null,
                    "港scene条件を外れた後はexplicit sceneを消してzone fallbackへ戻る actual=" + service.activeSceneTag(cargoPlayer));
            BlockPos sorting = anchor("sorting_return_mail_section");
            cargoPlayer.setPos(sorting.getX() + 0.5D, sorting.getY() + 1.0D, sorting.getZ() + 0.5D);
            evaluateMoment(cargoPlayer);
            check.expect(firedMoments(cargoPlayer).contains("M-02-18"),
                    "M-02-18が別playerにも個別発火できる");
        } catch (Exception exception) {
            check.expect(false, "VS-60 measurement後半検証で例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-60] measurement tail exception", exception);
        }
    }

    private static void verifyDeferredBossVisualSmoke(MinecraftServer server) {
        if (bossVisualSmokeChecked) {
            return;
        }
        bossVisualSmokeChecked = true;
        try {
            verifyBossVisualSmoke(server, country(server));
        } catch (Exception exception) {
            check.expect(false, "VS-60 boss visual smokeで例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-60] deferred boss visual exception", exception);
        }
    }

    private static void finish(MinecraftServer server) {
        if (finished) {
            return;
        }
        finished = true;
        if (check == null) {
            check = new VerificationChecker("VS-60", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
        }
        try {
            if (!fatal) {
                check.expect(packets(sortingPlayer).lastFogCellSync() != null,
                        "霧cell状態がvanilla fog用のclient stateへ同期される");
                if (measurementActive) {
                    verifyMeasurementRows(server);
                }
            }
        } catch (Exception exception) {
            check.expect(false, "VS-60 final verificationで例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-60] final exception", exception);
        }
        check.finish("vs60");
    }

    private static void verifyMeasurementRows(MinecraftServer server) {
        MeasurementService service = MeasurementService.of(server);
        check.expect(service.awaitQuiescence(5000), "VS-60 measurement writer quiescent");
        List<JsonObject> sortingRows = readRows(service.outputDirectory().resolve(service.sessionFileName(sortingPlayer)));
        List<JsonObject> cargoRows = readRows(service.outputDirectory().resolve(service.sessionFileName(cargoPlayer)));
        List<JsonObject> shipRows = readRows(service.outputDirectory().resolve(service.sessionFileName(shipPlayer)));
        check.expect(hasSound(sortingRows, "understory:ambient.wave_harbor.bed")
                        && hasSound(sortingRows, "understory:world.whistle.far")
                        && hasSound(sortingRows, "understory:world.paper.drift")
                        && hasSound(sortingRows, "understory:music.theme.02"),
                "bed/汽笛/theme/paperのserver発火がmeasurementのse.server_firedへ残る");
        check.expect(hasMoment(sortingRows, "M-02-18") && hasMoment(cargoRows, "M-02-18"),
                "M-02-18が2人のindividual measurement rowへ残る");
        check.expect(hasScene(sortingRows, "chapter02_fog_max")
                        && hasScene(cargoRows, "chapter02_cargo_mountain")
                        && hasScene(shipRows, "chapter02_ship"),
                "3つの港scene tagがperf.msptへ出る");
    }

    private static boolean hasSound(List<JsonObject> rows, String soundId) {
        return rows.stream().anyMatch(row -> MeasurementEvents.SE_SERVER_FIRED.equals(row.get("event").getAsString())
                && soundId.equals(row.getAsJsonObject("data").get("sound_id").getAsString()));
    }

    private static boolean hasMoment(List<JsonObject> rows, String momentId) {
        return rows.stream().anyMatch(row -> MeasurementEvents.MOMENT_FIRED.equals(row.get("event").getAsString())
                && momentId.equals(row.getAsJsonObject("data").get("moment_id").getAsString()));
    }

    private static boolean hasScene(List<JsonObject> rows, String scene) {
        return rows.stream().anyMatch(row -> MeasurementEvents.PERF_MSPT.equals(row.get("event").getAsString())
                && scene.equals(row.getAsJsonObject("data").get("scene_tag").getAsString()));
    }

    private static void writeRestartFixture(MinecraftServer server) {
        ChapterProgressData.ChapterRecord chapter1 = ChapterProgressData.get(server).chapter(CH01);
        chapter1.ending = "moon_reading";
        chapter1.worldEffectsApplied = true;
        ChapterProgressData.ChapterRecord chapter2 = ChapterProgressData.get(server).chapter(CH02);
        chapter2.ending = "read_and_deliver";
        chapter2.worldEffectsApplied = true;
        check.expect(ChapterProgressData.get(server).chapter(CH02).worldEffectsApplied
                        && ChapterGateService.isUnlocked(server, CH02),
                "restart fixtureへ共有record/gate状態を書く");
    }

    private static void verifyRestartPersistence(MinecraftServer server) {
        ChapterProgressData.ChapterRecord chapter2 = ChapterProgressData.get(server).chapter(CH02);
        check.expect("read_and_deliver".equals(chapter2.ending)
                        && chapter2.worldEffectsApplied
                        && ChapterGateService.isUnlocked(server, CH02),
                "restart後も共有record/gate状態が維持される");
        ServerLevel level = country(server);
        BlockPos sorting = anchor("sorting_return_mail_section");
        ServerPlayer player = VerificationPlayers.realPlayer(level, SORTING_PLAYER, "vs60_restart");
        player.setPos(sorting.getX() + 0.5D, sorting.getY() + 1.0D, sorting.getZ() + 0.5D);
        level.addNewPlayer(player);
        check.expect(!UnreadHarborAmbienceService.hasWhistleEligibilityForVerification(SORTING_PLAYER)
                        && !UnreadHarborAmbienceService.hasHarborSceneForVerification(SORTING_PLAYER),
                "restart直後に古いplayerのambient/performance runtimeが残らない");
        UnreadHarborAmbienceService.tickPlayerForVerification(player, level, 100L);
        check.expect(UnreadHarborAmbienceService.hasWhistleEligibilityForVerification(SORTING_PLAYER),
                "restart後のambient runtimeが現在playerから再構成される");
    }

    private static void evaluateMoment(ServerPlayer player) {
        for (int i = 0; i < 4; i++) {
            MeasurementGameplayService.evaluateMomentAnchors(player, 5);
        }
    }

    private static java.util.Set<String> firedMoments(ServerPlayer player) {
        PlayerMeasurementState state = player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get());
        return state.firedMoments();
    }

    private static void bindChapter(MinecraftServer server, String chapterId) {
        ChapterProgressData.ChapterRecord record = ChapterProgressData.get(server).chapter(chapterId);
        record.ending = "verification_bound";
        record.worldEffectsApplied = true;
    }

    private static void resetEncounter(MinecraftServer server) {
        UnreadShipEncounterData empty = UnreadShipEncounterData.create();
        CompoundTag tag = empty.save(new CompoundTag(), server.registryAccess());
        UnreadShipEncounterService.data(server).restoreFrom(tag, server.registryAccess());
    }

    private static void advance(MinecraftServer server, int ticks) {
        for (int i = 0; i < ticks; i++) {
            var overworldData = server.getWorldData().overworldData();
            overworldData.setGameTime(overworldData.getGameTime() + 1L);
            UnreadShipEncounterService.tickEncounter(server);
        }
    }

    private static void loadArenaChunks(ServerLevel level) {
        ReefLayoutDefinitions.ReefLayoutDefinition layout = layout();
        for (ReefLayoutDefinitions.LayoutRegion region : layout.regions()) {
            if (!"boss_arena".equals(region.regionType())) {
                continue;
            }
            int minX = region.origin().x() >> 4;
            int minZ = region.origin().z() >> 4;
            int maxX = (region.origin().x() + region.size().x() - 1) >> 4;
            int maxZ = (region.origin().z() + region.size().z() - 1) >> 4;
            for (int chunkX = minX; chunkX <= maxX; chunkX++) {
                for (int chunkZ = minZ; chunkZ <= maxZ; chunkZ++) {
                    level.getChunk(chunkX, chunkZ);
                    level.entityManager.updateChunkStatus(new ChunkPos(chunkX, chunkZ), net.minecraft.server.level.FullChunkStatus.ENTITY_TICKING);
                }
            }
        }
    }

    private static int armorCount(ServerLevel level) {
        BlockPos core = anchor("ship_deck_core");
        return level.getEntitiesOfClass(com.understory.encounter.ShipArmorLetterEntity.class,
                new AABB(core).inflate(48.0D, 24.0D, 48.0D)).size();
    }

    private static int cargoBlockadeCount(ServerLevel level) {
        int count = 0;
        for (ReefLayoutDefinitions.LayoutRegion region : layout().regions()) {
            if (!"boss_cargo_blockade".equals(region.regionType())) {
                continue;
            }
            BlockPos min = pos(region.origin());
            BlockPos max = min.offset(region.size().x() - 1, region.size().y() - 1, region.size().z() - 1);
            for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
                if (level.getBlockState(pos).is(com.understory.block.UnderstoryBlocks.SEALED_MAIL_CARGO.get())) {
                    count++;
                }
            }
        }
        return count;
    }

    private static ReefLayoutDefinitions.ReefLayoutDefinition layout() {
        return UnderstoryContentManager.reefLayout(REEF);
    }

    private static ReefLayoutDefinitions.Position position(String anchorName) {
        return layout().anchor(anchorName).position();
    }

    private static BlockPos anchor(String anchorName) {
        return pos(position(anchorName));
    }

    private static BlockPos pos(ReefLayoutDefinitions.Position position) {
        return new BlockPos(position.x(), position.y(), position.z());
    }

    private static ServerLevel country(MinecraftServer server) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            throw new IllegalStateException("country dimension missing");
        }
        return level;
    }

    private static ResourceLocation soundId(net.minecraft.sounds.SoundEvent event) {
        return BuiltInRegistries.SOUND_EVENT.getKey(event);
    }

    private static int soundCount(ServerPlayer player, ResourceLocation soundId) {
        return packets(player).soundPacketCount(soundId);
    }

    private static VerificationPlayers.CapturingPackets packets(ServerPlayer player) {
        return (VerificationPlayers.CapturingPackets) player.connection;
    }

    private static JsonObject resourceJson(String path) {
        try (InputStream input = Vs60Chapter2FinalPolishVerification.class.getResourceAsStream(path)) {
            if (input == null) {
                return null;
            }
            return JsonParser.parseString(new String(input.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException exception) {
            return null;
        }
    }

    private static List<JsonObject> readRows(Path path) {
        try {
            if (!Files.exists(path)) {
                return List.of();
            }
            List<JsonObject> rows = new ArrayList<>();
            for (String line : Files.readAllLines(path, StandardCharsets.UTF_8)) {
                if (!line.isBlank()) {
                    rows.add(JsonParser.parseString(line).getAsJsonObject());
                }
            }
            return rows;
        } catch (IOException exception) {
            throw new IllegalStateException("measurement rows read", exception);
        }
    }

    private static void unregisterFromPlayerList(MinecraftServer server, ServerPlayer player) {
        try {
            java.lang.reflect.Field playersField = net.minecraft.server.players.PlayerList.class.getDeclaredField("players");
            playersField.setAccessible(true);
            java.lang.reflect.Field playersByUuidField = net.minecraft.server.players.PlayerList.class.getDeclaredField("playersByUUID");
            playersByUuidField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<ServerPlayer> players = (List<ServerPlayer>) playersField.get(server.getPlayerList());
            @SuppressWarnings("unchecked")
            Map<UUID, ServerPlayer> playersByUuid = (Map<UUID, ServerPlayer>) playersByUuidField.get(server.getPlayerList());
            players.remove(player);
            playersByUuid.remove(player.getUUID(), player);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("VS-60 playerlist cleanup", exception);
        }
    }

    private static void registerInPlayerList(MinecraftServer server, ServerPlayer player) {
        try {
            java.lang.reflect.Field playersField = net.minecraft.server.players.PlayerList.class.getDeclaredField("players");
            playersField.setAccessible(true);
            java.lang.reflect.Field playersByUuidField = net.minecraft.server.players.PlayerList.class.getDeclaredField("playersByUUID");
            playersByUuidField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<ServerPlayer> players = (List<ServerPlayer>) playersField.get(server.getPlayerList());
            @SuppressWarnings("unchecked")
            Map<UUID, ServerPlayer> playersByUuid = (Map<UUID, ServerPlayer>) playersByUuidField.get(server.getPlayerList());
            if (!players.contains(player)) {
                players.add(player);
            }
            playersByUuid.putIfAbsent(player.getUUID(), player);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("VS-60 playerlist fixture", exception);
        }
    }
}
