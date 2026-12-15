package com.understory.verify;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.understory.TheUnderstory;
import com.understory.attachment.PlayerChapterStates;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.chapter.ChapterEndingService;
import com.understory.chapter.ChapterProgressData;
import com.understory.chapter.GameplayAdapters;
import com.understory.chapter.TestChapter02Adapter;
import com.understory.content.ContentDefinitions;
import com.understory.content.UnderstoryContentManager;
import com.understory.item.UnderstoryItems;
import com.understory.measurement.MeasurementService;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * VS-47 自動検証——HG-0108g 第2章testデータ端到端証明。実行：-Dunderstory.vs47verify=true
 *
 * 証明するのは「第2章で通った」ではなく「章名に中立な基盤で通った」こと：
 * `chapter01`という文字列やMoonWolf固有条件なしに、test playable `chapter02_unread_harbor` が
 * boss完了→最終頁→選択肢表示→選択→binder/witness→暗転→effect reconcile→村報/結末記録→予告頁まで完走する。
 * fixture終了後はSavedData・entity・村報・attachment・adapter登録をすべて元へ戻し、test汚染を残さない。
 */
public final class Vs47TestChapterEndToEndVerification {
    private static final String CH02 = "chapter02_unread_harbor";
    private static final ResourceLocation CH02_ID = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, CH02);
    private static boolean tickStarted = false;

    private Vs47TestChapterEndToEndVerification() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs47verify", "false")) || tickStarted) {
            return;
        }
        if (event.getServer().getTickCount() < 60) {
            return;
        }
        tickStarted = true;
        runVerification(event.getServer());
    }

    private static void runVerification(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("VS-47", VerificationChecker.Style.STATUS_THEN_LABEL_ERROR);
        ServerLevel level = server.getLevel(com.understory.worldgen.UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            check.expect(false, "国次元が存在する");
            check.finish("vs47");
            return;
        }
        ChapterProgressData progress = ChapterProgressData.get(server);
        com.understory.village.VillageReportData villageReports = com.understory.village.VillageReportData.get(server);
        com.understory.village.VillageProgressData villageProgress = com.understory.village.VillageProgressData.get(server);
        com.understory.world.SharedChronicleData chronicle = com.understory.world.SharedChronicleData.get(server);
        CompoundTag progressBefore = progress.save(new CompoundTag(), server.overworld().registryAccess());
        CompoundTag villageReportsBefore = villageReports.save(new CompoundTag(), server.overworld().registryAccess());
        CompoundTag villageBefore = villageProgress.save(new CompoundTag(), server.overworld().registryAccess());
        CompoundTag chronicleBefore = chronicle.save(new CompoundTag(), server.overworld().registryAccess());
        List<ServerPlayer> players = new ArrayList<>();
        GameplayAdapters.registerForTest(new TestChapter02Adapter());
        TestChapter02Adapter.resetForTest();
        try {
            verifyTestChapterSchemaLoaded(check);
            verifyNoChapter01Dependency(check, server);

            // measurement session対応のため固定UUIDを使う（run-vs47のtester configと対応）。
            ServerPlayer binder = VerificationPlayers.realPlayer(level,
                    UUID.fromString("7a47c001-0000-3000-8000-000000000047"), "vs47_binder");
            ServerPlayer witness = VerificationPlayers.realPlayer(level,
                    UUID.fromString("7a47c002-0000-3000-8000-000000000047"), "vs47_witness");
            players.add(binder);
            players.add(witness);
            level.addNewPlayer(binder);
            level.addNewPlayer(witness);
            VerificationPlayers.CapturingPackets binderPackets = VerificationPlayers.CapturingPackets.install(server, binder);
            VerificationPlayers.CapturingPackets witnessPackets = VerificationPlayers.CapturingPackets.install(server, witness);
            // アリーナは港reef center。witness判定はparticipant注入で通し、距離条件へ寄らない。
            BlockPos arena = new TestChapter02Adapter().arenaCenter(server).orElse(new BlockPos(480, 64, -170));
            binder.moveTo(arena.getX() + 0.5, arena.getY() + 1, arena.getZ() + 0.5, 0.0F, 0.0F);
            witness.moveTo(arena.getX() + 2.5, arena.getY() + 1, arena.getZ() + 2.5, 0.0F, 0.0F);            // measurement sessionをfixture playerへ開く（VS-42と同じ手順）。
            com.understory.measurement.MeasurementService measurementService = com.understory.measurement.MeasurementService.of(server);
            if (measurementService.isActive()) {
                for (ServerPlayer player : List.of(binder, witness)) {
                    net.neoforged.neoforge.network.registration.ChannelAttributes.getOrCreateAdHocChannels(player.connection.getConnection())
                            .add(com.understory.network.MeasurementControlPayload.TYPE.id());
                    measurementService.handlePlayerLogin(player);
                    measurementService.handleClientHello(player,
                            new com.understory.network.MeasurementClientHelloPayload("unknown", "", 8, false, "not_implemented", false));
                }
            }

            Map<BlockPos, VerificationWorld.BlockSnapshot> arenaBlocks = VerificationWorld.snapshotArea(level, arena, 8, -2, 6);
            try {
                verifyEndToEnd(check, server, level, progress, binder, witness, binderPackets, witnessPackets, arena);
                verifyRestartPersistence(check, server, level, progress, binder, arena);
                verifyMeasurementNeutrality(check, server, binder);
            } finally {
                VerificationWorld.restoreBlocks(level, arenaBlocks);
            }
        } catch (Exception e) {
            check.expect(false, "検証で例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-47] verification exception", e);
        } finally {
            try {
                for (ServerPlayer player : players) {
                    player.discard();
                }
                progress.restoreFrom(progressBefore, server.overworld().registryAccess());
                villageReports.restoreFrom(villageReportsBefore, server.overworld().registryAccess());
                villageProgress.restoreFrom(villageBefore, server.overworld().registryAccess());
                chronicle.restoreFrom(chronicleBefore, server.overworld().registryAccess());
                TestChapter02Adapter.resetForTest();
                GameplayAdapters.unregisterForTest(TestChapter02Adapter.ID);
            } catch (Exception e) {
                check.expect(false, "検証状態を復元できる");
                TheUnderstory.LOGGER.error("[VS-47] restore exception", e);
            }
        }
        verifyNoPollutionRemains(check, server, progress, villageReports);
        check.finish("vs47");
    }

    /** test overrideがplanned本番章をplayable化し、選択肢・effect・村報がtest schema由来であること。 */
    private static void verifyTestChapterSchemaLoaded(VerificationChecker check) {
        ContentDefinitions.ChapterDefinition chapter = UnderstoryContentManager.chapter(CH02_ID);
        check.expect(chapter != null, "test overrideのchapter02が読める");
        if (chapter == null) {
            return;
        }
        check.expect("playable".equals(chapter.implementationStatus()),
                "VERIFY時だけtest overrideがplanned章をplayable化する");
        check.expect(chapter.boss().isPresent() && TestChapter02Adapter.ID.equals(chapter.boss().orElseThrow().adapter()),
                "boss adapterがtest scopeのchapter02_testである");
        check.expect(chapter.endingChoices().equals(List.of("test_lantern", "test_dark")),
                "選択肢がtest schema由来のtest_lantern/test_darkである");
        check.expect(!chapter.endingChoices().contains("full_moon") && !chapter.endingChoices().contains("new_moon"),
                "第1章の選択肢が混入していない");
        boolean hasTestClear = chapter.effects().stream().anyMatch(e -> "test_chapter_clear".equals(e.type()));
        boolean hasTestDifference = chapter.effects().stream().anyMatch(e -> "test_world_difference".equals(e.type()));
        check.expect(hasTestClear && hasTestDifference, "test scopeのeffect typeがschemaへ乗っている");
        check.expect(chapter.ending().isPresent() && chapter.ending().orElseThrow().fragmentCount() == 2,
                "test schemaのfragment数は2");
    }

    /** activeChaptersがtest adapterを解決し、MoonWolf adapterへ寄らないこと。 */
    private static void verifyNoChapter01Dependency(VerificationChecker check, MinecraftServer server) {
        var context = GameplayAdapters.chapterContext(server, CH02);
        check.expect(context.isPresent(), "chapter02のgameplay contextが解決できる");
        context.ifPresent(c -> {
            check.expect(TestChapter02Adapter.ID.equals(c.adapter().id()),
                    "解決されたadapterはtest scopeのchapter02_testである");
            check.expect(!(c.adapter() instanceof com.understory.chapter.MoonForestChapterAdapter)
                            && !"moon_wolf_chapter01".equals(c.adapter().id()),
                    "MoonWolf/第1章adapterへ寄らない");
        });
        check.expect(GameplayAdapters.activeChapters(server).stream()
                        .anyMatch(c -> CH02.equals(c.chapter().canonicalId())),
                "activeChaptersへtest playable chapter02が並ぶ");
    }

    /** boss完了→最終頁→選択肢payload→選択→binder/witness→暗転→effect→村報/結末記録→予告までの端到端。 */
    private static void verifyEndToEnd(VerificationChecker check, MinecraftServer server, ServerLevel level,
                                       ChapterProgressData progress, ServerPlayer binder, ServerPlayer witness,
                                       VerificationPlayers.CapturingPackets binderPackets,
                                       VerificationPlayers.CapturingPackets witnessPackets, BlockPos arena) {
        // 断片を2件集めた状態を作る。fragment lore idはtest/vs47 schema由来。
        PlayerDiscards discards = binder.getData(UnderstoryAttachments.PLAYER_DISCARDS.get())
                .withAcquiredLore("understory:test/vs47/harbor_fragment_a")
                .withAcquiredLore("understory:test/vs47/harbor_fragment_b");
        binder.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), discards);
        check.expect(ChapterEndingService.endingFragmentCount(binder, CH02) == 2,
                "test断片の収集数2/2を読める");

        // boss未完了では結末を綴げない。
        ChapterProgressData.ChapterRecord record = progress.chapter(CH02);
        ChapterEndingService.handleSelect(binder, CH02, "test_lantern", record.screenGeneration);
        check.expect(!record.isBound(), "boss完了前にはtest章を綴げない");

        // boss完了と参加者をtest adapterへ注入する——実ボスやMoonWolfの撃破フラグへ寄らない。
        TestChapter02Adapter.addParticipantForTest(binder.getUUID());
        TestChapter02Adapter.addParticipantForTest(witness.getUUID());
        TestChapter02Adapter.completeBossForTest();

        // tickを回して最終頁交付と画面自動オープンを待つ（20tick間隔gateを吸収）。
        boolean delivered = false;
        for (int i = 0; i < 25 && !delivered; i++) {
            ChapterEndingService.tick(server);
            delivered = ChapterEndingService.countFinalPages(binder, CH02) > 0;
        }
        check.expect(delivered, "boss完了後にtest章の白紙の最終頁が届く");
        check.expect(CH02.equals(ChapterEndingService.chapterIdOfPage(findFinalPage(binder))),
                "届いた最終頁はchapter02の章印を持つ");
        com.understory.network.OpenEndingScreenPayload opened = binderPackets.lastOpenEndingScreen();
        check.expect(opened != null && CH02.equals(opened.chapterId()),
                "選択肢表示payloadがtest章IDで届く");
        if (opened != null) {
            check.expect(opened.choices().size() == 2
                            && opened.choices().stream().anyMatch(c -> c.id().equals("test_lantern") && c.label().equals("試験の結末・灯をともす"))
                            && opened.choices().stream().anyMatch(c -> c.id().equals("test_dark") && c.label().equals("試験の結末・灯を消す")),
                    "payloadの選択肢id/labelがtest schema由来である");
            check.expect(opened.fragmentTotal() == 2, "payloadのfragment総数がtest schemaの2である");
        }

        // 不正な選択肢（第1章のid）は受理されない。
        ChapterEndingService.handleSelect(binder, CH02, "full_moon", record.screenGeneration);
        check.expect(!record.isBound(), "第1章の選択肢idではtest章を綴げない");

        // 正規選択——binder/witness・暗転payload・個人記録。
        ChapterEndingService.handleSelect(binder, CH02, "test_lantern", record.screenGeneration);
        check.expect("test_lantern".equals(record.ending) && record.isBound(),
                "test選択肢で先着綴じが共有層へ記録される");
        check.expect("vs47_binder".equals(record.binderName),
                "綴じた者が共有記録へ残る");
        check.expect(binderPackets.lastEndingBlackout() != null
                        && CH02.equals(binderPackets.lastEndingBlackout().chapterId())
                        && binderPackets.lastEndingBlackout().durationTicks() == 60,
                "暗転payloadがtest schemaの60tickで届く");
        check.expect("witness".equals(PlayerChapterStates.get(witness).chapter(CH02).endingRole())
                        && record.witnessNames.contains("vs47_witness"),
                "見届けた者がwitness記録へ分かれる");

        // 暗転tickを回してreconcileへ到達させる。
        for (int i = 0; i < 90 && !record.worldEffectsApplied; i++) {
            ChapterEndingService.tick(server);
        }
        check.expect(record.worldEffectsApplied, "暗転後にtest effectがreconcileされて完了する");

        // test_chapter_clear：アリーナへsea lanternの目印。test_world_difference：選択肢Aなのでglowstone・coal_blockなし。
        BlockPos marker = com.understory.chapter.effect.handlers.TestChapterClearEffectHandler.arenaPos(dummyContext(server));
        check.expect(level.getBlockState(marker).is(Blocks.SEA_LANTERN),
                "test_chapter_clearの目印がアリーナへ出る");
        boolean glowstone = false;
        boolean coal = false;
        for (int dx = 1; dx <= 5; dx++) {
            if (level.getBlockState(marker.east(dx)).is(Blocks.GLOWSTONE)) {
                glowstone = true;
            }
            if (level.getBlockState(marker.east(dx)).is(Blocks.COAL_BLOCK)) {
                coal = true;
            }
        }
        check.expect(glowstone && !coal,
                "選択肢Aのtest世界差分だけが出て未選択側は出ない（visual色・差分がtest schema由来）");

        // epilogue visual payload——paletteはtest schemaのchoice visual由来。
        com.understory.network.EndingVisualPayload visual = binderPackets.lastEndingVisual();
        check.expect(visual != null && CH02.equals(visual.chapterId())
                        && "test_lantern".equals(visual.endingChoice())
                        && "test_palette_lit".equals(visual.palette()),
                "幕開けpayloadのpaletteがtest schema由来である");

        // 村報——test schemaの見出しで発行される。
        boolean reportIssued = com.understory.village.VillageReportData.get(server).entries().stream()
                .anyMatch(e -> CH02.equals(e.chapterId())
                        && "検証用の見出し——港の灯がともりました".equals(e.headline()));
        check.expect(reportIssued, "村報がtest schemaの見出しで発行される");
        check.expect(record.effectFlag("test_report", "issued"), "村報effectがflagを残す");

        // 結末記録——binderの個人記録が残り、forecastがchapter02以外へ進む。
        check.expect("binder".equals(PlayerChapterStates.get(binder).chapter(CH02).endingRole()),
                "binderの個人記録が残る");
        ChapterEndingService.evaluatePlayer(binder);
        String forecast = PlayerChapterStates.get(binder).chapter(CH02).forecastTarget();
        check.expect(forecast != null && !forecast.isEmpty() && !CH02.equals(forecast),
                "予告対象が綴じた章以外へ進む（forecast導線が章中立に動く） forecast=" + forecast);
    }

    private static net.minecraft.world.item.ItemStack findFinalPage(ServerPlayer player) {
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            net.minecraft.world.item.ItemStack stack = player.getInventory().getItem(slot);
            if (!stack.isEmpty() && stack.is(UnderstoryItems.BLANK_FINAL_PAGE.get())) {
                return stack;
            }
        }
        return net.minecraft.world.item.ItemStack.EMPTY;
    }

    /** effect handlerのarenaPos/differencePos計算だけを借りるための軽量context。世界は触らない。 */
    private static com.understory.chapter.effect.EndingEffectHandler.Context dummyContext(MinecraftServer server) {
        ContentDefinitions.ChapterDefinition chapter = UnderstoryContentManager.chapter(CH02_ID);
        ChapterProgressData.ChapterRecord record = ChapterProgressData.get(server).chapter(CH02);
        ContentDefinitions.EffectDefinition effect = chapter.effects().stream()
                .filter(e -> "test_clear".equals(e.id())).findFirst().orElseThrow();
        return new com.understory.chapter.effect.EndingEffectHandler.Context(
                server, server.getLevel(com.understory.worldgen.UnderstoryLevelStems.THE_UNDERSTORY_LEVEL),
                chapter, record, effect);
    }

    /** 再起動相当の保存/復元後もeffectが二重化せず、最終頁・選択・村報・予告が保持されること。 */
    private static void verifyRestartPersistence(VerificationChecker check, MinecraftServer server, ServerLevel level,
                                                 ChapterProgressData progress, ServerPlayer binder, BlockPos arena) {
        ChapterProgressData.ChapterRecord record = progress.chapter(CH02);
        CompoundTag saved = progress.save(new CompoundTag(), server.overworld().registryAccess());
        ChapterProgressData reloaded = ChapterProgressData.load(saved, server.overworld().registryAccess());
        ChapterProgressData.ChapterRecord reloadedRecord = reloaded.chapter(CH02);
        check.expect("test_lantern".equals(reloadedRecord.ending) && reloadedRecord.isBound()
                        && "vs47_binder".equals(reloadedRecord.binderName)
                        && reloadedRecord.worldEffectsApplied,
                "再起動後も選択・binder・effect完了が保持される");
        int reportCount = (int) com.understory.village.VillageReportData.get(server).entries().stream()
                .filter(e -> CH02.equals(e.chapterId())).count();
        // 完了済みなのでreconcileし直しても村報は増えない（VillageReportData.issueの冪等）。
        for (int i = 0; i < 45; i++) {
            ChapterEndingService.tick(server);
        }
        int reportCountAfter = (int) com.understory.village.VillageReportData.get(server).entries().stream()
                .filter(e -> CH02.equals(e.chapterId())).count();
        check.expect(reportCount == 1 && reportCountAfter == 1,
                "再起動相当の再reconcileでも村報が二重発行されない");
        int lanternCount = 0;
        BlockPos marker = com.understory.chapter.effect.handlers.TestChapterClearEffectHandler.arenaPos(dummyContext(server));
        for (int dx = -8; dx <= 8; dx++) {
            for (int dy = -2; dy <= 6; dy++) {
                for (int dz = -8; dz <= 8; dz++) {
                    if (level.getBlockState(arena.offset(dx, dy, dz)).is(Blocks.SEA_LANTERN)) {
                        lanternCount++;
                    }
                }
            }
        }
        check.expect(lanternCount == 1 && level.getBlockState(marker).is(Blocks.SEA_LANTERN),
                "再起動後もeffectの世界差分が二重化しない");
        check.expect(PlayerChapterStates.get(binder).chapter(CH02).finalPageReceived()
                        || ChapterEndingService.countFinalPages(binder, CH02) > 0,
                "再起動後も最終頁の受領記録が保持される");
    }

    /** measurement eventがtest章のIDで出て、MoonWolf/第1章adapterの文字列を含まないこと。 */
    private static void verifyMeasurementNeutrality(VerificationChecker check, MinecraftServer server, ServerPlayer binder) {
        MeasurementService service = MeasurementService.of(server);
        if (!service.isActive()) {
            check.expect(true, "measurement無効buildでは行検査をskipする");
            return;
        }
        check.expect(service.awaitQuiescence(5000), "measurement writer quiescent");
        Path path = service.outputDirectory().resolve(service.sessionFileName(binder));
        List<JsonObject> rows = readRows(path);
        boolean hasChapter02Event = rows.stream().anyMatch(row -> row.toString().contains(CH02));
        boolean hasMoonWolfLeak = rows.stream().anyMatch(row -> row.toString().contains("moon_wolf_chapter01"));
        check.expect(hasChapter02Event, "measurement eventがtest章IDを含む");
        check.expect(!hasMoonWolfLeak, "test章の計測へMoonWolf adapter IDが混入しない");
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

    /** fixture汚染が残らないこと——adapter解除・test章の進行・村報・断片が元へ戻る。 */
    private static void verifyNoPollutionRemains(VerificationChecker check, MinecraftServer server,
                                                 ChapterProgressData progress,
                                                 com.understory.village.VillageReportData villageReports) {
        check.expect(GameplayAdapters.chapterContext(server, CH02).isEmpty(),
                "fixture終了後にtest adapterがregistryへ残らない");
        check.expect(!progress.chapter(CH02).isBound(),
                "fixture終了後にtest章の結末記録が残らない");
        boolean reportRemains = villageReports.entries().stream().anyMatch(e -> CH02.equals(e.chapterId()));
        check.expect(!reportRemains, "fixture終了後にtest村報が残らない");
    }
}
