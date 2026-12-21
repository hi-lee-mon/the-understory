package com.understory.verify;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.understory.TheUnderstory;
import com.understory.attachment.PlayerChapterStates;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.PlayerMeasurementState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.chapter.ChapterEndingService;
import com.understory.chapter.ChapterProgressData;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.discard.DiscardSiteService;
import com.understory.encounter.MoonWolfData;
import com.understory.encounter.MoonWolfEntity;
import com.understory.encounter.MoonWolfService;
import com.understory.item.UnderstoryItems;
import com.understory.measurement.MeasurementEvents;
import com.understory.measurement.MeasurementGameplayService;
import com.understory.measurement.MeasurementService;
import com.understory.molder.MolderEconomyData;
import com.understory.moonlight.MoonlightCycleData;
import com.understory.network.MeasurementClientHelloPayload;
import com.understory.network.MeasurementControlPayload;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.village.VillageBookService;
import com.understory.village.VillageNpcService;
import com.understory.village.VillageProgressData;
import com.understory.village.VillageReportData;
import com.understory.world.SharedChronicleData;
import com.understory.world.SharedWorldStateData;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.registration.ChannelAttributes;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** HG-0107e/VS-42：ボス・結末・村系計測の実発火fixture。 */
public final class Vs42BossEndingMeasurementVerification {
    private static final UUID PLAYER_A = UUID.fromString("9f037e09-c0cb-3564-9bb9-efaa6e53acce");
    private static final UUID PLAYER_B = UUID.fromString("1447f002-ec41-3987-8f56-c3c664c90fab");
    private static boolean tickStarted;

    private Vs42BossEndingMeasurementVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs42verify", "false"))) {
            return;
        }
        ServerLevel level = event.getServer().getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level != null) {
            setArenaChunksForced(level, true);
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs42verify", "false")) || tickStarted) {
            return;
        }
        if (event.getServer().getTickCount() < 60) {
            return;
        }
        tickStarted = true;
        runVerification(event.getServer());
    }

    private static void runVerification(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("VS42", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
        MeasurementService service = MeasurementService.of(server);
        if (!service.isActive()) {
            check.expect(server.getCommands().getDispatcher().getRoot().getChild("understory_measure") == null,
                    "measurement inactive時はboss/ending fixtureを起動しない");
            check.finish("vs42");
            return;
        }

        MoonWolfData wolfData = MoonWolfService.data(server);
        MoonlightCycleData cycle = MoonWolfService.cycleData(server);
        ChapterProgressData chapter = ChapterProgressData.get(server);
        SharedWorldStateData shared = DiscardSiteService.sharedData(server);
        VillageProgressData village = VillageProgressData.get(server);
        SharedChronicleData chronicle = SharedChronicleData.get(server);
        MolderEconomyData molder = MolderEconomyData.get(server);
        VillageReportData villageReports = VillageReportData.get(server);
        CompoundTag wolfSnapshot = wolfData.save(new CompoundTag(), server.registryAccess());
        CompoundTag cycleSnapshot = cycle.save(new CompoundTag(), server.registryAccess());
        CompoundTag chapterSnapshot = chapter.save(new CompoundTag(), server.registryAccess());
        CompoundTag sharedSnapshot = shared.save(new CompoundTag(), server.registryAccess());
        CompoundTag villageSnapshot = village.save(new CompoundTag(), server.registryAccess());
        CompoundTag villageReportsSnapshot = villageReports.save(new CompoundTag(), server.registryAccess());
        CompoundTag chronicleSnapshot = chronicle.save(new CompoundTag(), server.registryAccess());
        CompoundTag molderSnapshot = molder.save(new CompoundTag(), server.registryAccess());
        long gameTimeSnapshot = server.getWorldData().overworldData().getGameTime();

        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        Map<BlockPos, BlockState> blockSnapshot = new HashMap<>();
        List<ServerPlayer> players = new ArrayList<>();
        CompoundTag wolfEntitySnapshot = null;
        CompoundTag elderEntitySnapshot = null;
        List<CompoundTag> endingDisplaySnapshots = List.of();
        PlayerMeasurementState measurementA = null;
        PlayerMeasurementState measurementB = null;
        PlayerChapterStates chapterA = null;
        PlayerChapterStates chapterB = null;
        PlayerDiscards discardsA = null;
        PlayerDiscards discardsB = null;
        ServerPlayer binder = null;
        ServerPlayer witness = null;
        try {
            if (country == null) {
                throw new IllegalStateException("country dimension missing");
            }
            setArenaChunksForced(country, true);
            wolfEntitySnapshot = captureWolf(country);
            elderEntitySnapshot = captureElder(country);
            endingDisplaySnapshots = captureEndingDisplays(country);
            snapshotEndingBlocks(country, blockSnapshot);
            wolfData.resetForTest();
            cycle.resetForTest();
            // 汚れた開発worldで前回の結末が残っていても、fixtureの入力は未綴じ状態へ揃える。
            // 終了時は上で撮ったsnapshotへ戻す。
            chapter.restoreFrom(new CompoundTag(), server.registryAccess());
            villageReports.restoreFrom(new CompoundTag(), server.registryAccess());

            BlockPos center = MoonWolfService.arenaCenter();
            binder = VerificationPlayers.realPlayer(country, PLAYER_A, "MeasureA");
            witness = VerificationPlayers.realPlayer(country, PLAYER_B, "MeasureB");
            players.add(binder);
            players.add(witness);
            country.addNewPlayer(binder);
            country.addNewPlayer(witness);
            registerInPlayerList(server, binder);
            registerInPlayerList(server, witness);
            measurementA = binder.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get());
            measurementB = witness.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get());
            chapterA = PlayerChapterStates.get(binder);
            chapterB = PlayerChapterStates.get(witness);
            discardsA = binder.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
            discardsB = witness.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
            for (ServerPlayer player : List.of(binder, witness)) {
                ChannelAttributes.getOrCreateAdHocChannels(player.connection.getConnection()).add(MeasurementControlPayload.TYPE.id());
                service.handlePlayerLogin(player);
                service.handleClientHello(player, new MeasurementClientHelloPayload("unknown", "", 8, false, "not_implemented", false));
                player.getInventory().add(new ItemStack(UnderstoryItems.PICKING_BASKET.get()));
                player.setPos(center.getX() + 0.5D, center.getY() + 1.0D, center.getZ() + 0.5D);
            }

            MoonWolfService.tickEncounter(server);
            MoonWolfService.tickEncounter(server);
            check.expect(wolfData.state() == MoonWolfData.CombatState.ENGAGED,
                    "ボス戦がPATROLからENGAGEDへ実遷移する");
            MoonWolfEntity wolf = findWolf(country);
            check.expect(wolf != null, "月欠狼が実体化する");
            if (wolf == null) {
                throw new IllegalStateException("moon wolf missing");
            }
            verifyTelegraph(check, binder, wolf, center);

            binder.moveTo(center.getX() + 48.5D, center.getY() + 1.0D, center.getZ() + 0.5D, binder.getYRot(), binder.getXRot());
            witness.moveTo(center.getX() + 48.5D, center.getY() + 1.0D, center.getZ() + 2.5D, witness.getYRot(), witness.getXRot());
            wolfData.emptySinceGameTime(country.getGameTime());
            advance(server, 41);
            check.expect(wolfData.state() == MoonWolfData.CombatState.INTERLUDE,
                    "全員離脱でENGAGEDからINTERLUDEへ実遷移する state=" + wolfData.state()
                            + " empty=" + wolfData.emptySinceGameTime() + " time=" + country.getGameTime()
                            + " inside=" + MoonWolfService.participantsInArena(country).size()
                            + " binder=" + binder.blockPosition() + " witness=" + witness.blockPosition());

            binder.moveTo(center.getX() + 0.5D, center.getY() + 1.0D, center.getZ() + 0.5D, binder.getYRot(), binder.getXRot());
            witness.moveTo(center.getX() + 2.5D, center.getY() + 1.0D, center.getZ() + 0.5D, witness.getYRot(), witness.getXRot());
            MoonWolfService.tickEncounter(server);
            check.expect(wolfData.state() == MoonWolfData.CombatState.ENGAGED,
                    "再進入でINTERLUDEからENGAGEDへ実遷移する");
            advance(server, 80);
            MoonWolfService.rewindForPlayerDeath(binder);
            check.expect(wolfData.state() == MoonWolfData.CombatState.PATROL,
                    "参加者死亡でwipe巻戻しへ入る");

            MoonWolfService.tickEncounter(server);
            check.expect(wolfData.state() == MoonWolfData.CombatState.ENGAGED,
                    "wipe後に同じ戦闘を再開できる");
            verifyVictoryPath(check, server, country, wolfData, cycle, binder, wolf);

            ChapterEndingService.ensureFinalPage(binder, ChapterProgressData.CHAPTER01_CANONICAL);
            ChapterEndingService.ensureFinalPage(witness, ChapterProgressData.CHAPTER01_CANONICAL);
            ChapterEndingService.openEndingScreen(binder, ChapterProgressData.CHAPTER01_CANONICAL);
            Thread.sleep(5L);
            selectEnding(binder, "full_moon");
            selectEnding(witness, "new_moon");
            check.expect(witness.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get()).uiBindOpenedWallMs() == 0L,
                    "read_only再閲覧はwitnessのdeliberation開始時刻へ使われない");
            check.expect(ChapterProgressData.ENDING_FULL_MOON.equals(chapter.chapter(ChapterProgressData.CHAPTER01_CANONICAL).ending),
                    "先着binderの結末Aが確定する");

            advanceEnding(server, blackoutTicks() - 2);
            check.expect(service.awaitQuiescence(5000), "幕切れ途中のwriter quiescent");
            List<JsonObject> binderDuringBlackout = readRows(service.outputDirectory().resolve(service.sessionFileName(binder)));
            check.expect(countData(binderDuringBlackout, MeasurementEvents.SEQUENCE_STEP, "step_id", "curtain") == 0,
                    "curtainは暗転完了前に出ない");
            advanceEnding(server, 4);
            check.expect(chapter.chapter(ChapterProgressData.CHAPTER01_CANONICAL).worldEffectsApplied,
                    "幕切れ後に世界差分が適用される");

            BlockPos villageCenter = anchor("drift_beach", "village_center");
            if (villageCenter != null) {
                moveFacing(binder, country, villageCenter.getX() + 0.5D, villageCenter.getY() + 1.0D,
                        villageCenter.getZ() + 0.5D, Vec3.atCenterOf(villageCenter));
            }
            // epilogue visualの再生が終わるまで予告交付は遅延される（Issue #591）。
            // previewのsequence stepを検証するため、visualTicks＋余韻分だけ時間を進めてから評価する。
            net.minecraft.world.level.storage.ServerLevelData levelData = server.getWorldData().overworldData();
            long blackoutEndsAt = chapter.chapter(ChapterProgressData.CHAPTER01_CANONICAL).blackoutEndsAt;
            if (blackoutEndsAt >= 0L && levelData.getGameTime() < blackoutEndsAt + blackoutTicks() + 40L) {
                levelData.setGameTime(blackoutEndsAt + blackoutTicks() + 40L + 20L);
            }
            ChapterEndingService.evaluatePlayer(binder);

            PlayerDiscards withRegistered = binder.getData(UnderstoryAttachments.PLAYER_DISCARDS.get())
                    .withRegisteredSalvage("understory:chapter01/moon_forest/calendar");
            binder.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), withRegistered);
            VillageBookService.openGuidebook(binder);

            BlockPos site = DiscardSiteService.assignSite(server, PLAYER_A);
            binder.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(),
                    binder.getData(UnderstoryAttachments.PLAYER_DISCARDS.get())
                            .withDiscardSiteGenerated(true).withExpansionStage(2));
            moveFacing(binder, country, site.getX() + 4.5D, site.getY() + 1.0D, site.getZ() + 0.5D, Vec3.atCenterOf(site));
            MeasurementGameplayService.evaluateDiscardSiteGrowthSeen(binder);

            check.expect(service.awaitQuiescence(5000), "VS42 writer quiescent");
            verifyRows(check, service, binder, witness);
        } catch (Exception e) {
            check.expect(false, "VS42 fixtureで例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-42] fixture exception", e);
        } finally {
            try {
                if (binder != null) {
                    if (measurementA != null) {
                        binder.setData(UnderstoryAttachments.PLAYER_MEASUREMENT.get(), measurementA);
                    }
                    if (chapterA != null) {
                        binder.setData(UnderstoryAttachments.PLAYER_CHAPTER_STATES.get(), chapterA);
                    }
                    if (discardsA != null) {
                        binder.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), discardsA);
                    }
                }
                if (witness != null) {
                    if (measurementB != null) {
                        witness.setData(UnderstoryAttachments.PLAYER_MEASUREMENT.get(), measurementB);
                    }
                    if (chapterB != null) {
                        witness.setData(UnderstoryAttachments.PLAYER_CHAPTER_STATES.get(), chapterB);
                    }
                    if (discardsB != null) {
                        witness.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), discardsB);
                    }
                }
                restoreWolf(country, wolfEntitySnapshot);
                restoreElder(country, elderEntitySnapshot);
                restoreEndingDisplays(country, endingDisplaySnapshots);
                restoreBlocks(country, blockSnapshot);
                wolfData.restoreFrom(wolfSnapshot, server.registryAccess());
                cycle.restoreFrom(cycleSnapshot, server.registryAccess());
                chapter.restoreFrom(chapterSnapshot, server.registryAccess());
                shared.restoreFrom(sharedSnapshot, server.registryAccess());
                village.restoreFrom(villageSnapshot, server.registryAccess());
                villageReports.restoreFrom(villageReportsSnapshot, server.registryAccess());
                chronicle.restoreFrom(chronicleSnapshot, server.registryAccess());
                molder.restoreFrom(molderSnapshot, server.registryAccess());
                server.getWorldData().overworldData().setGameTime(gameTimeSnapshot);
                for (ServerPlayer player : players) {
                    unregisterInPlayerList(server, player);
                    player.discard();
                }
                if (country != null) {
                    setArenaChunksForced(country, false);
                }
            } catch (Exception e) {
                check.expect(false, "VS42状態を復元できる");
                TheUnderstory.LOGGER.error("[VS-42] restore exception", e);
            }
        }
        check.finish("vs42");
    }

    private static void verifyTelegraph(VerificationChecker check, ServerPlayer binder, MoonWolfEntity wolf, BlockPos center) {
        resetAttackFields(wolf, 0);
        wolf.setPos(center.getX() + 8.5D, center.getY() + 1.0D, center.getZ() + 0.5D);
        binder.setPos(center.getX() + 0.5D, center.getY() + 1.0D, center.getZ() + 0.5D);
        wolf.tick();
        check.expect(wolf.attackKind() != 0 && wolf.attackTicks() > 0,
                "攻撃予備動作が実state machineから始まる");
        resetAttackFields(wolf, 0);
    }

    private static void verifyVictoryPath(VerificationChecker check, MinecraftServer server, ServerLevel country,
                                          MoonWolfData data, MoonlightCycleData cycle, ServerPlayer binder,
                                          MoonWolfEntity wolf) {
        for (int stage = 1; stage <= 3; stage++) {
            advanceToNextFullWindow(server, cycle);
            check.expect(cycle.phase() == MoonlightCycleData.Phase.FULL_MOON_WINDOW,
                    stage + "窓目が満月窓へ実遷移する");
            VerificationWorld.clearInvulnerability(wolf);
            boolean hit = wolf.hurt(country.damageSources().playerAttack(binder), 4.0F);
            check.expect(hit && data.chargeStage() >= stage,
                    stage + "窓目の着弾で充填が進む stage=" + data.chargeStage());
        }
        check.expect(data.state() == MoonWolfData.CombatState.RETURNING_LIGHT,
                "3窓目の着弾で光帰還へ入る");
        advance(server, 45);
        check.expect(data.state() == MoonWolfData.CombatState.COMPLETED,
                "光帰還40tickの後にCOMPLETEDへ進む");
    }

    private static void verifyRows(VerificationChecker check, MeasurementService service, ServerPlayer binder, ServerPlayer witness) {
        Path binderPath = service.outputDirectory().resolve(service.sessionFileName(binder));
        Path witnessPath = service.outputDirectory().resolve(service.sessionFileName(witness));
        List<JsonObject> binderRows = readRows(binderPath);
        List<JsonObject> witnessRows = readRows(witnessPath);
        check.expect(!binderRows.isEmpty() && !witnessRows.isEmpty(), "binder/witness両方のsession JSONLがある");

        check.expect(count(binderRows, MeasurementEvents.BOSS_FIGHT_START) == 3,
                "初回・幕間再開・wipe後再開の3試行startが出る count=" + count(binderRows, MeasurementEvents.BOSS_FIGHT_START));
        check.expect(countData(binderRows, MeasurementEvents.BOSS_FIGHT_START, "resumed_from_interlude", true) == 1,
                "幕間再開だけresumed_from_interlude=trueになる");
        check.expect(countData(binderRows, MeasurementEvents.BOSS_FIGHT_END, "result", "flee") == 1
                        && countData(binderRows, MeasurementEvents.BOSS_FIGHT_END, "end_state", "interlude") == 1,
                "幕間中断はresult=flee+end_state=interludeで出る");
        check.expect(countData(binderRows, MeasurementEvents.BOSS_FIGHT_END, "result", "wipe") == 1,
                "死亡巻戻しはresult=wipeで出る");
        check.expect(countData(binderRows, MeasurementEvents.BOSS_FIGHT_END, "result", "victory") == 1,
                "撃破確定はresult=victoryで出る");
        check.expect(count(binderRows, MeasurementEvents.BOSS_FIGHT_END) == 3
                        && positiveField(binderRows, MeasurementEvents.BOSS_FIGHT_END, "duration_ms"),
                "boss.fight.endは3件だけでduration_msを持つ");
        check.expect(fightEndDurationMs(binderRows, "flee") >= 1900L && fightEndDurationMs(binderRows, "flee") <= 2100L,
                "幕間中断のduration_msはその試行だけを数える duration=" + fightEndDurationMs(binderRows, "flee"));
        check.expect(fightEndDurationMs(binderRows, "wipe") >= 3900L && fightEndDurationMs(binderRows, "wipe") <= 4100L,
                "wipeのduration_msは再開後の試行だけを数え幕間休止を含めない duration=" + fightEndDurationMs(binderRows, "wipe"));
        check.expect(fightEndDurationMs(binderRows, "victory") >= 120000L && fightEndDurationMs(binderRows, "victory") <= 132500L,
                "victoryのduration_msは3窓攻略の戦闘区間だけで光帰還40tickを含めない duration=" + fightEndDurationMs(binderRows, "victory"));
        check.expect(count(binderRows, MeasurementEvents.BOSS_TELEGRAPH_SHOWN) >= 1,
                "telegraphが攻撃予備動作から出る");
        check.expect(count(binderRows, MeasurementEvents.BOSS_WINDOW_OPEN) >= 3
                        && count(binderRows, MeasurementEvents.BOSS_WINDOW_CLOSE) >= 3,
                "満月窓open/closeが実遷移から出る open=" + count(binderRows, MeasurementEvents.BOSS_WINDOW_OPEN)
                        + " close=" + count(binderRows, MeasurementEvents.BOSS_WINDOW_CLOSE));
        check.expect(count(binderRows, MeasurementEvents.ATTACK_IN_WINDOW) == 3,
                "窓内hit確定が3回出る");
        check.expect(momentIndex(binderRows, "M-01-9") >= 0
                        && momentIndex(binderRows, "M-01-9") < nthEventIndex(binderRows, MeasurementEvents.BOSS_WINDOW_OPEN, 3),
                "M-01-9は翁が歩き始める時点で出て、3窓目開始後へ遅れない");

        for (String moment : List.of("M-01-7", "M-01-8", "M-01-9", "M-01-10")) {
            check.expect(countMoment(binderRows, moment) == 1 && countMoment(witnessRows, moment) == 1,
                    moment + "がbinder/witnessへ1回ずつ出る");
        }
        check.expect(countData(binderRows, MeasurementEvents.UI_BIND_OPEN, "read_only", false) >= 1,
                "選択可能な綴じ画面openが出る");
        check.expect(countData(witnessRows, MeasurementEvents.UI_BIND_OPEN, "read_only", true) >= 1,
                "witnessのread_only openが出る");
        check.expect(count(binderRows, MeasurementEvents.CHOICE_ENDING) == 1
                        && hasData(binderRows, MeasurementEvents.CHOICE_ENDING, "choice", "A")
                        && hasData(binderRows, MeasurementEvents.CHOICE_ENDING, "internal_choice", "full_moon")
                        && nonNegativeField(binderRows, MeasurementEvents.CHOICE_ENDING, "deliberation_ms"),
                "choice=A/internal enum/deliberation_msが入る");
        check.expect(count(witnessRows, MeasurementEvents.CHOICE_ENDING) == 0,
                "read_only witnessへchoice.endingは出ない");
        check.expect(countData(binderRows, MeasurementEvents.CHAPTER_CLEAR, "role", "binder") == 1
                        && countData(witnessRows, MeasurementEvents.CHAPTER_CLEAR, "role", "witness") == 1,
                "chapter.clearがbinder/witnessの個別recordへ分かれる");
        check.expect(count(binderRows, MeasurementEvents.ENDING_FIRST_BIND) == 1
                        && count(witnessRows, MeasurementEvents.ENDING_FIRST_BIND) == 1,
                "ending.first_bindが先着確定の対象両方へ出る");
        for (String step : List.of("bind", "curtain", "rescue", "color_return", "preview")) {
            check.expect(countData(binderRows, MeasurementEvents.SEQUENCE_STEP, "step_id", step) == 1,
                    "sequence.step " + step + "が出る");
        }
        check.expect(stepIndex(binderRows, "bind") < stepIndex(binderRows, "curtain")
                        && stepIndex(binderRows, "curtain") < stepIndex(binderRows, "rescue")
                        && stepIndex(binderRows, "rescue") < stepIndex(binderRows, "color_return"),
                "sequence.stepはbind→暗転完了→rescue→color_returnの順で出る");
        check.expect(countData(witnessRows, MeasurementEvents.SEQUENCE_STEP, "step_id", "preview") == 0,
                "未交付のwitnessへpreviewを無差別複写しない");
        for (String moment : List.of("M-01-11", "M-01-12", "M-01-13", "M-V-1", "M-V-2", "M-V-3")) {
            check.expect(countMoment(binderRows, moment) == 1,
                    moment + "が実発火点から出る");
        }
    }

    private static void advanceToNextFullWindow(MinecraftServer server, MoonlightCycleData cycle) {
        boolean leftWindow = cycle.phase() != MoonlightCycleData.Phase.FULL_MOON_WINDOW;
        for (int i = 0; i < 1000; i++) {
            advance(server, 1);
            if (cycle.phase() != MoonlightCycleData.Phase.FULL_MOON_WINDOW) {
                leftWindow = true;
            }
            if (leftWindow && cycle.phase() == MoonlightCycleData.Phase.FULL_MOON_WINDOW) {
                return;
            }
        }
    }

    private static void advance(MinecraftServer server, int ticks) {
        for (int i = 0; i < ticks; i++) {
            var overworldData = server.getWorldData().overworldData();
            overworldData.setGameTime(overworldData.getGameTime() + 1L);
            MoonWolfService.tickEncounter(server);
        }
    }

    private static void advanceEnding(MinecraftServer server, int ticks) {
        for (int i = 0; i < ticks; i++) {
            var overworldData = server.getWorldData().overworldData();
            overworldData.setGameTime(overworldData.getGameTime() + 1L);
            ChapterEndingService.tick(server);
        }
    }

    private static MoonWolfEntity findWolf(ServerLevel level) {
        return level.getEntitiesOfClass(MoonWolfEntity.class,
                        new AABB(MoonWolfService.arenaCenter()).inflate(52.0D, 14.0D, 52.0D),
                        entity -> !entity.isRemoved())
                .stream().findFirst().orElse(null);
    }

    private static Villager findElder(ServerLevel level) {
        return level.getEntitiesOfClass(Villager.class,
                        new AABB(-130, 40, -80, 430, 120, 130),
                        villager -> "moon_viewing_elder".equals(VillageNpcService.roleOf(villager)) && !villager.isRemoved())
                .stream().findFirst().orElse(null);
    }

    private static void resetAttackFields(MoonWolfEntity wolf, int attackCounter) {
        try {
            setIntField(wolf, "attackKind", 0);
            setIntField(wolf, "attackTicks", 0);
            setIntField(wolf, "attackCooldownTicks", 0);
            setIntField(wolf, "attackCounter", attackCounter);
            setIntField(wolf, "pendingClawHits", 0);
            setIntField(wolf, "clawHitDelayTicks", 0);
            setIntField(wolf, "chargeDashTicks", 0);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("attack state reset failed", e);
        }
        wolf.setDeltaMovement(0.0D, 0.0D, 0.0D);
        wolf.getNavigation().stop();
    }

    private static void setIntField(Object target, String name, int value) throws ReflectiveOperationException {
        java.lang.reflect.Field field = MoonWolfEntity.class.getDeclaredField(name);
        field.setAccessible(true);
        field.setInt(target, value);
    }

    private static void snapshotEndingBlocks(ServerLevel level, Map<BlockPos, BlockState> snapshot) {
        snapshotBox(level, anchor("drift_beach", "village_farm_expansion_plot"), 18, 14, snapshot);
        snapshotBox(level, anchor("moon_forest", "unwritten_orchard"), 14, 16, snapshot);
        snapshotBox(level, anchor("moon_forest", "moon_view_hut"), 10, 10, snapshot);
    }

    private static void snapshotBox(ServerLevel level, BlockPos center, int horizontalRadius, int height,
                                    Map<BlockPos, BlockState> snapshot) {
        if (center == null) {
            return;
        }
        for (int dx = -horizontalRadius; dx <= horizontalRadius; dx++) {
            for (int dz = -horizontalRadius; dz <= horizontalRadius; dz++) {
                for (int dy = -2; dy <= height; dy++) {
                    BlockPos pos = center.offset(dx, dy, dz).immutable();
                    snapshot.putIfAbsent(pos, level.getBlockState(pos));
                }
            }
        }
    }

    private static void restoreBlocks(ServerLevel level, Map<BlockPos, BlockState> snapshot) {
        if (level == null) {
            return;
        }
        for (Map.Entry<BlockPos, BlockState> entry : snapshot.entrySet()) {
            level.setBlock(entry.getKey(), entry.getValue(), 3);
        }
    }

    private static CompoundTag captureWolf(ServerLevel level) {
        MoonWolfEntity wolf = findWolf(level);
        if (wolf == null) {
            return null;
        }
        CompoundTag tag = new CompoundTag();
        wolf.saveWithoutId(tag);
        tag.putUUID("UUID", wolf.getUUID());
        return tag;
    }

    private static void restoreWolf(ServerLevel level, CompoundTag snapshot) {
        if (level == null) {
            return;
        }
        for (MoonWolfEntity wolf : level.getEntitiesOfClass(MoonWolfEntity.class,
                new AABB(MoonWolfService.arenaCenter()).inflate(64.0D, 20.0D, 64.0D))) {
            wolf.discard();
        }
        if (snapshot != null) {
            MoonWolfEntity restored = new MoonWolfEntity(com.understory.foreign.UnderstoryEntities.MOON_WOLF.get(), level);
            restored.load(snapshot);
            level.addFreshEntity(restored);
        }
    }

    private static CompoundTag captureElder(ServerLevel level) {
        Villager elder = findElder(level);
        if (elder == null) {
            return null;
        }
        CompoundTag tag = new CompoundTag();
        elder.saveWithoutId(tag);
        tag.putUUID("UUID", elder.getUUID());
        return tag;
    }

    private static void restoreElder(ServerLevel level, CompoundTag snapshot) {
        if (level == null) {
            return;
        }
        for (Villager elder : level.getEntitiesOfClass(Villager.class,
                new AABB(-130, 40, -80, 430, 120, 130),
                villager -> "moon_viewing_elder".equals(VillageNpcService.roleOf(villager)))) {
            elder.discard();
        }
        if (snapshot != null) {
            Villager restored = new Villager(EntityType.VILLAGER, level);
            restored.load(snapshot);
            level.addFreshEntity(restored);
        }
    }


    private static List<CompoundTag> captureEndingDisplays(ServerLevel level) {
        List<CompoundTag> snapshots = new ArrayList<>();
        for (SalvageObjectEntity object : endingDisplays(level)) {
            CompoundTag tag = new CompoundTag();
            object.saveWithoutId(tag);
            tag.putUUID("UUID", object.getUUID());
            snapshots.add(tag);
        }
        return snapshots;
    }

    private static void restoreEndingDisplays(ServerLevel level, List<CompoundTag> snapshots) {
        if (level == null) {
            return;
        }
        for (SalvageObjectEntity object : endingDisplays(level)) {
            object.discard();
        }
        for (CompoundTag snapshot : snapshots) {
            SalvageObjectEntity restored = new SalvageObjectEntity(
                    com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), level);
            restored.load(snapshot);
            level.addFreshEntity(restored);
        }
    }

    private static List<SalvageObjectEntity> endingDisplays(ServerLevel level) {
        return level.getEntitiesOfClass(SalvageObjectEntity.class,
                new AABB(-130, 40, -80, 430, 120, 130),
                entity -> ("chapter01_full_moon_harvest".equals(entity.placementId())
                        || "decor:chapter01_elder_letter_bundle".equals(entity.placementId()))
                        && !entity.isRemoved());
    }

    private static void setArenaChunksForced(ServerLevel level, boolean forced) {
        BlockPos center = MoonWolfService.arenaCenter();
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                level.setChunkForced((center.getX() >> 4) + dx, (center.getZ() >> 4) + dz, forced);
            }
        }
        level.setChunkForced(314 >> 4, 16 >> 4, forced);
    }

    private static BlockPos anchor(String reefId, String name) {
        ReefLayoutDefinition reef = UnderstoryContentManager.reefLayout(
                ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, reefId));
        if (reef == null) {
            return null;
        }
        LayoutAnchor anchor = reef.anchor(name);
        return anchor == null ? null : new BlockPos(anchor.position().x(), anchor.position().y(), anchor.position().z());
    }

    private static void moveFacing(ServerPlayer player, ServerLevel level, double x, double y, double z, Vec3 target) {
        player.moveTo(x, y, z, player.getYRot(), player.getXRot());
        face(player, target);
    }

    private static void face(ServerPlayer player, Vec3 target) {
        Vec3 direction = target.subtract(player.getEyePosition());
        double horizontal = Math.sqrt(direction.x * direction.x + direction.z * direction.z);
        float yaw = (float) (Math.toDegrees(Math.atan2(direction.z, direction.x)) - 90.0D);
        float pitch = (float) -Math.toDegrees(Math.atan2(direction.y, horizontal));
        player.setYRot(yaw);
        player.setYHeadRot(yaw);
        player.setXRot(pitch);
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
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("VS42 playerlist fixture", e);
        }
    }

    private static void unregisterInPlayerList(MinecraftServer server, ServerPlayer player) {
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
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("VS42 playerlist restore", e);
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
        } catch (IOException e) {
            throw new IllegalStateException("measurement rows read", e);
        }
    }

    private static long count(List<JsonObject> rows, String event) {
        return rows.stream().filter(row -> event.equals(row.get("event").getAsString())).count();
    }

    private static int momentIndex(List<JsonObject> rows, String momentId) {
        for (int i = 0; i < rows.size(); i++) {
            JsonObject row = rows.get(i);
            if (MeasurementEvents.MOMENT_FIRED.equals(row.get("event").getAsString())
                    && row.getAsJsonObject("data").has("moment_id")
                    && momentId.equals(row.getAsJsonObject("data").get("moment_id").getAsString())) {
                return i;
            }
        }
        return -1;
    }

    private static int stepIndex(List<JsonObject> rows, String stepId) {
        for (int i = 0; i < rows.size(); i++) {
            JsonObject row = rows.get(i);
            if (MeasurementEvents.SEQUENCE_STEP.equals(row.get("event").getAsString())
                    && row.getAsJsonObject("data").has("step_id")
                    && stepId.equals(row.getAsJsonObject("data").get("step_id").getAsString())) {
                return i;
            }
        }
        return -1;
    }

    private static int nthEventIndex(List<JsonObject> rows, String event, int nth) {
        int seen = 0;
        for (int i = 0; i < rows.size(); i++) {
            if (event.equals(rows.get(i).get("event").getAsString()) && ++seen == nth) {
                return i;
            }
        }
        return Integer.MAX_VALUE;
    }

    private static long countMoment(List<JsonObject> rows, String momentId) {
        return rows.stream().filter(row -> MeasurementEvents.MOMENT_FIRED.equals(row.get("event").getAsString())
                && row.getAsJsonObject("data").has("moment_id")
                && momentId.equals(row.getAsJsonObject("data").get("moment_id").getAsString())).count();
    }

    private static long countData(List<JsonObject> rows, String event, String key, String value) {
        return rows.stream().filter(row -> event.equals(row.get("event").getAsString())
                && row.getAsJsonObject("data").has(key)
                && value.equals(row.getAsJsonObject("data").get(key).getAsString())).count();
    }

    private static long countData(List<JsonObject> rows, String event, String key, boolean value) {
        return rows.stream().filter(row -> event.equals(row.get("event").getAsString())
                && row.getAsJsonObject("data").has(key)
                && row.getAsJsonObject("data").get(key).getAsBoolean() == value).count();
    }

    private static boolean hasData(List<JsonObject> rows, String event, String key, String value) {
        return countData(rows, event, key, value) > 0;
    }

    private static long fightEndDurationMs(List<JsonObject> rows, String result) {
        return rows.stream().filter(row -> MeasurementEvents.BOSS_FIGHT_END.equals(row.get("event").getAsString()))
                .filter(row -> result.equals(row.getAsJsonObject("data").get("result").getAsString()))
                .mapToLong(row -> row.getAsJsonObject("data").get("duration_ms").getAsLong())
                .findFirst().orElse(-1L);
    }

    private static boolean positiveField(List<JsonObject> rows, String event, String key) {
        return rows.stream().filter(row -> event.equals(row.get("event").getAsString()))
                .allMatch(row -> row.getAsJsonObject("data").has(key)
                        && row.getAsJsonObject("data").get(key).getAsLong() > 0L);
    }

    private static boolean nonNegativeField(List<JsonObject> rows, String event, String key) {
        return rows.stream().filter(row -> event.equals(row.get("event").getAsString()))
                .allMatch(row -> row.getAsJsonObject("data").has(key)
                        && row.getAsJsonObject("data").get(key).getAsLong() >= 0L);
    }

    private static int blackoutTicks() {
        var chapter = UnderstoryContentManager.chapter(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, ChapterProgressData.CHAPTER01_CANONICAL));
        return chapter == null ? 200 : chapter.ending().map(e -> e.blackout().durationTicks()).orElse(200);
    }

    private static int fragmentTotal() {
        var chapter = UnderstoryContentManager.chapter(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, ChapterProgressData.CHAPTER01_CANONICAL));
        return chapter == null ? 0 : chapter.ending().map(e -> e.fragmentCount()).orElse(0);
    }

    /** clientの正規flowどおり、開かれた画面のgenerationを読んで選択を送るtest helper。 */
    private static void selectEnding(ServerPlayer player, String choice) {
        long generation = ChapterProgressData.get(player.server).chapter(ChapterProgressData.CHAPTER01_CANONICAL).screenGeneration;
        ChapterEndingService.handleSelect(player, ChapterProgressData.CHAPTER01_CANONICAL, choice, generation);
    }
}
